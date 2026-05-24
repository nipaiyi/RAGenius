/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.nageoffer.ai.ragent.rag.aop;

import cn.dev33.satoken.stp.StpUtil;
import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.StrUtil;
import com.nageoffer.ai.ragent.rag.config.MemoryProperties;
import com.nageoffer.ai.ragent.rag.config.RAGRateLimitProperties;
import com.nageoffer.ai.ragent.rag.dto.CompletionPayload;
import com.nageoffer.ai.ragent.rag.dto.MessageDelta;
import com.nageoffer.ai.ragent.rag.dto.MetaPayload;
import com.nageoffer.ai.ragent.rag.enums.SSEEventType;
import com.nageoffer.ai.ragent.framework.convention.ChatMessage;
import com.nageoffer.ai.ragent.framework.context.UserContext;
import com.nageoffer.ai.ragent.framework.web.SseEmitterSender;
import com.nageoffer.ai.ragent.rag.core.memory.ConversationMemoryService;
import com.nageoffer.ai.ragent.rag.service.ConversationGroupService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RAtomicLong;
import org.redisson.api.RPermitExpirableSemaphore;
import org.redisson.api.RScript;
import org.redisson.api.RedissonClient;
import org.redisson.api.RScoredSortedSet;
import org.redisson.api.RTopic;
import org.redisson.client.codec.StringCodec;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.io.ClassPathResource;
import org.springframework.util.StreamUtils;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import jakarta.annotation.PreDestroy;
import jakarta.annotation.PostConstruct;

import java.util.Objects;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.IntSupplier;

/**
 * SSE 全局并发限流与排队处理
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ChatQueueLimiter {

    private static final String REJECT_MESSAGE = "系统繁忙，请稍后再试";
    private static final String RESPONSE_TYPE = "response";
    private static final String SEMAPHORE_NAME = "rag:global:chat";
    private static final String QUEUE_KEY = "rag:global:chat:queue";
    private static final String QUEUE_SEQ_KEY = "rag:global:chat:queue:seq";
    private static final String NOTIFY_TOPIC = "rag:global:chat:queue:notify";
    private static final String CLAIM_LUA_PATH = "lua/queue_claim_atomic.lua";

    private final RedissonClient redissonClient;
    private final RAGRateLimitProperties rateLimitProperties;
    private final ConversationMemoryService memoryService;
    private final ConversationGroupService conversationGroupService;
    private final MemoryProperties memoryProperties;
    @Qualifier("chatEntryExecutor")
    private final Executor chatEntryExecutor;
    private final String claimLua = loadLuaScript();
    private final ScheduledExecutorService scheduler = new ScheduledThreadPoolExecutor(
            1,
            r -> {
                Thread thread = new Thread(r);
                thread.setName("chat_queue_scheduler");
                thread.setDaemon(true);
                return thread;
            }
    );
    private volatile int notifyListenerId = -1;
    private volatile PollNotifier pollNotifier;  //这是一个本地的轮询通知器，负责在收到 Redis 通知时触发排队请求的轮询检查

    @PostConstruct
    public void subscribeQueueNotify() {
        pollNotifier = new PollNotifier(this::availablePermits);
        pollNotifier.startCleanup();
        RTopic topic = redissonClient.getTopic(NOTIFY_TOPIC);
        notifyListenerId = topic.addListener(String.class, (channel, msg) -> {
            if (pollNotifier != null) {
                pollNotifier.fire();
            }
        });
    }

    public void enqueue(String question, String conversationId, SseEmitter emitter, Runnable onAcquire) {
        // ① 检查是否启用限流（可动态开关）
        if (!Boolean.TRUE.equals(rateLimitProperties.getGlobalEnabled())) {
            chatEntryExecutor.execute(onAcquire); // 直接执行，不限流
            return;
        }
        // ② 生成唯一请求 ID
        String userId = resolveUserId();
        AtomicBoolean cancelled = new AtomicBoolean(false); //提供线程安全的布尔值操作  表示这个排队请求是否已经被取消/结束。
        AtomicReference<String> permitRef = new AtomicReference<>(); //原子性地更新对象引用 用来保存当前请求拿到的信号量许可 ID。
        String requestId = IdUtil.getSnowflakeNextIdStr();
        // ③ 加入 Redis 有序集合队列（ZSET）
        RScoredSortedSet<String> queue = redissonClient.getScoredSortedSet(QUEUE_KEY, StringCodec.INSTANCE); //Redisson（Redis 的 Java 客户端）创建一个带分数的有序集合 用于实现优先级队列或延迟队列。
        long seq = nextQueueSeq(); // 自增序列号（保证 FIFO）
        queue.add(seq, requestId); // score=seq, member=requestId

        // ④ 注册清理回调（防止资源泄漏）
        Runnable releaseOnce = () -> {
            cancelled.set(true);
            queue.remove(requestId);  // 从队列移除
            String permitId = permitRef.getAndSet(null); // 原子获取并清空 permitId
            if (permitId != null) {
                redissonClient.getPermitExpirableSemaphore(SEMAPHORE_NAME)
                        .release(permitId);  // 释放信号量许可
                publishQueueNotify();        // 通知其他等待者
            }
        };

        emitter.onCompletion(releaseOnce);  // SSE 完成时清理
        emitter.onTimeout(releaseOnce);    // SSE 超时时清理
        emitter.onError(e -> releaseOnce.run()); // SSE 错误时清理

        // ⑤ 尝试立即获取许可（如果当前有空闲）
        if (tryAcquireIfReady(queue, requestId, permitRef, cancelled, onAcquire)) {
            return; // 成功则直接返回
        }
        // ⑥ 否则启动定时轮询，等待许可释放
        scheduleQueuePoll(queue, requestId, permitRef, cancelled, question, conversationId, userId, emitter, onAcquire);
    }

    private void scheduleQueuePoll(RScoredSortedSet<String> queue,
                                   String requestId,
                                   AtomicReference<String> permitRef,
                                   AtomicBoolean cancelled,
                                   String question,
                                   String conversationId,
                                   String userId,
                                   SseEmitter emitter,
                                   Runnable onAcquire) {
        //最晚等待时间，避免请求无限等待  当前时间 + 全局最大等待秒数（转换为毫秒）
        long deadline = System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(rateLimitProperties.getGlobalMaxWaitSeconds());
        //轮询间隔，默认 200ms，最小 50ms，避免过于频繁的轮询导致 Redis 压力过大
        int intervalMs = Math.max(50, Objects.requireNonNullElse(rateLimitProperties.getGlobalPollIntervalMs(), 200));
        //本地变量引用，避免 lambda 捕获外部可变变量导致的并发问题  存储的是等待中的请求及其轮询任务
        //一旦 Redis 收到广播，代码会走到 PollNotifier 的 fire 方法里，进而触发这个 poller 重新执行 tryAcquireIfReady 来检查是否可以获取许可
        PollNotifier notifier = pollNotifier;
        ScheduledFuture<?>[] futureRef = new ScheduledFuture<?>[1];

        //定义一个轮询任务，定时检查是否可以获取许可
        Runnable poller = () -> {
            if (cancelled.get()) {
                if (notifier != null) {
                    notifier.unregister(requestId);
                }
                cancelFuture(futureRef[0]);
                return;
            }
            if (System.currentTimeMillis() > deadline) {
                queue.remove(requestId);
                publishQueueNotify();
                if (notifier != null) {
                    notifier.unregister(requestId);
                }
                cancelFuture(futureRef[0]);
                if (!cancelled.get()) {
                    RejectedContext rejectedContext = recordRejectedConversation(question, conversationId, userId);
                    sendRejectEvents(emitter, rejectedContext);
                }
                return;
            }
            if (tryAcquireIfReady(queue, requestId, permitRef, cancelled, onAcquire)) {
                //这里不为空为啥删除 因为在 tryAcquireIfReady 里成功获取许可的分支里 已经把 requestId 从 queue 里删除了
                if (notifier != null) {
                    notifier.unregister(requestId);
                }
                // 成功获取许可，停止轮询
                cancelFuture(futureRef[0]);
            }
        };

        // 启动定时轮询 立即执行一次轮询，快速响应可能的许可释放，避免不必要的等待
        futureRef[0] = scheduler.scheduleAtFixedRate(poller, intervalMs, intervalMs, TimeUnit.MILLISECONDS);
        if (notifier != null) {
            //把当前这个请求的 poller 记录到 PollNotifier 里，方便以后收到广播时能找到它并重新执行。
            notifier.register(requestId, poller);
        }
    }

    /**
     * 尝试立即获取许可（如果当前有空闲）
     * permitRef    用于存储获取到的许可 ID（原子引用）
     */
    private boolean tryAcquireIfReady(RScoredSortedSet<String> queue,
                                      String requestId,
                                      AtomicReference<String> permitRef,
                                      AtomicBoolean cancelled,
                                      Runnable onAcquire) {
        if (cancelled.get()) { // 取消请求
            return false;
        }
        //检查可用许可数
        int availablePermits = availablePermits();
        if (availablePermits <= 0) {
            return false;  // 没有空闲许可，直接返回
        }
        //尝试在队头窗口内获取许可（原子 Lua 脚本） 这个 Lua 脚本会检查当前请求是否在队头窗口内（即前面有多少个请求数不超过可用许可数），
        // 如果在窗口内则返回成功并且返回原始的 seq（分数）信息；如果不在窗口内则返回失败
        ClaimResult claimResult = claimIfReady(queue, requestId, availablePermits);
        if (!claimResult.claimed) {
            return false; // 不在队头窗口内，继续等待 防止插队
        }
        long originalSeq = (long) claimResult.score;
        //到这里才是真正的去拿permitId
        String permitId = tryAcquirePermit();
        if (permitId == null) {
            queue.add(originalSeq, requestId); // 保留原始序号，重新进入队列
            publishQueueNotify();  // 通知其他等待者 通过 Redis Pub/Sub 发出统一通知 再唤醒所有排队中的 poller 重新尝试获取许可
            return false;
        }
        permitRef.set(permitId); //保存许可 ID
        if (cancelled.get()) {
            releasePermit(permitId, permitRef);
            return false;
        }
        //在成功获取 permit 的分支里  先发送广播 再提交 Runnable 执行
        publishQueueNotify();
        try {
            chatEntryExecutor.execute(() -> runOnAcquire(onAcquire));
        } catch (RuntimeException ex) {
            releasePermit(permitId, permitRef);
            if (!cancelled.get()) {
                queue.add(originalSeq, requestId); // 保留原始序号，避免丢失 FIFO 位次
                publishQueueNotify();
            }
            log.warn("排队后提交任务失败，已释放 permit 并重新入队", ex);
            return false;
        }
        return true;
    }

    private String tryAcquirePermit() {
        RPermitExpirableSemaphore semaphore = redissonClient.getPermitExpirableSemaphore(
                SEMAPHORE_NAME
        );
        semaphore.trySetPermits(rateLimitProperties.getGlobalMaxConcurrent());
        try {
            // 尝试获取一个许可，0=不等待，30=租约秒数
            return semaphore.tryAcquire(0, rateLimitProperties.getGlobalLeaseSeconds(), TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    /**
     * 定义一个私有方法，返回当前“还剩多少并发许可”（int）
     */
    private int availablePermits() {
        //通过 Redisson 拿到一个分布式可过期信号量对象
        RPermitExpirableSemaphore semaphore = redissonClient.getPermitExpirableSemaphore(
                SEMAPHORE_NAME
        );//SEMAPHORE_NAME 是 Redis 里的共享键名，所有实例拿到的是同一个逻辑信号量
        semaphore.trySetPermits(rateLimitProperties.getGlobalMaxConcurrent()); // 确保初始化为 50 这个方法不会重置可用数量 通过这个设置信号量数量 但是只设置一次
        return semaphore.availablePermits(); // 查询当前可用数量
    }

    /**
     * 定义一个私有方法，尝试在队头窗口内获取许可（原子 Lua 脚本）
     * @param queue 队列对象
     * @param requestId 当前请求 ID
     * @param availablePermits 当前可用许可数（窗口大小）
     * @return ClaimResult 包含是否成功获取许可和原始分数（seq）信息
     */
    private ClaimResult claimIfReady(RScoredSortedSet<String> queue, String requestId, int availablePermits) {
        RScript script = redissonClient.getScript(StringCodec.INSTANCE);
        // 执行 Lua 脚本
        List<Object> result = script.eval(
                RScript.Mode.READ_WRITE,
                claimLua,  // Lua 脚本内容
                RScript.ReturnType.LIST,
                List.of(queue.getName()),
                requestId,
                String.valueOf(availablePermits)
        );
        // 解析返回结果
        if (result == null || result.isEmpty()) {
            return ClaimResult.notClaimed();
        }
        Object ok = result.get(0); // // 第一个返回值：0=失败, 1=成功
        long okValue = parseLong(ok); //其实就是转成long类型
        if (okValue != 1L || result.size() < 2) {
            return ClaimResult.notClaimed();
        }
        Object scoreObj = result.get(1); // 第二个返回值：原始 seq（序列）
        double score = scoreObj == null ? System.currentTimeMillis() : Double.parseDouble(scoreObj.toString());
        return new ClaimResult(true, score);  // 返回成功 + 原始分数
    }

    private long parseLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String text) {
            try {
                return Long.parseLong(text);
            } catch (NumberFormatException ignored) {
                return 0L;
            }
        }
        return 0L;
    }

    /**
     * 生成一个全局唯一的、递增的序列号，通常用于给任务或消息分配队列顺序编号。
     *
     * @return 序号
     */
    private long nextQueueSeq() {
        RAtomicLong seq = redissonClient.getAtomicLong(QUEUE_SEQ_KEY); // 自增队列序号 seq：排第几（队列顺序
        return seq.incrementAndGet();
    }

    private void cancelFuture(ScheduledFuture<?> future) {
        if (future != null && !future.isCancelled()) {
            future.cancel(false);
        }
    }

    //广播一个唤醒信号
    private void publishQueueNotify() {
        redissonClient.getTopic(NOTIFY_TOPIC).publish("permit_released"); //这会往 Redis 的 topic rag:global:chat:queue:notify 发布一条消息
    }

    private RejectedContext recordRejectedConversation(String question, String conversationId, String userId) {
        if (StrUtil.isBlank(question)) {
            return null;
        }

        if (StrUtil.isBlank(userId)) {
            try {
                userId = StpUtil.getLoginIdAsString();
            } catch (Exception ignored) {
                return null;
            }
        }

        String actualConversationId = StrUtil.isBlank(conversationId)
                ? IdUtil.getSnowflakeNextIdStr()
                : conversationId;
        boolean isNewConversation = conversationGroupService.findConversation(actualConversationId, userId) == null;

        memoryService.append(actualConversationId, userId, ChatMessage.user(question));
        String messageId = memoryService.append(actualConversationId, userId, ChatMessage.assistant(REJECT_MESSAGE));

        String title = isNewConversation ? resolveTitle(actualConversationId, userId) : "";
        if (isNewConversation && StrUtil.isBlank(title)) {
            title = buildFallbackTitle(question);
        }
        String taskId = IdUtil.getSnowflakeNextIdStr();
        return new RejectedContext(actualConversationId, taskId, messageId, title);
    }

    private String resolveTitle(String conversationId, String userId) {
        var conversation = conversationGroupService.findConversation(conversationId, userId);
        if (conversation == null) {
            return "";
        }
        return conversation.getTitle();
    }

    private String buildFallbackTitle(String question) {
        if (StrUtil.isBlank(question)) {
            return "";
        }
        int maxLen = memoryProperties.getTitleMaxLength() != null ? memoryProperties.getTitleMaxLength() : 30;
        String cleaned = question.trim();
        if (cleaned.length() <= maxLen) {
            return cleaned;
        }
        return cleaned.substring(0, maxLen);
    }

    private void sendRejectEvents(SseEmitter emitter, RejectedContext rejectedContext) {
        SseEmitterSender sender = new SseEmitterSender(emitter);
        if (rejectedContext != null) {
            sender.sendEvent(SSEEventType.META.value(), new MetaPayload(rejectedContext.conversationId, rejectedContext.taskId));
            sender.sendEvent(SSEEventType.REJECT.value(), new MessageDelta(RESPONSE_TYPE, REJECT_MESSAGE));
            String title = rejectedContext.title;
            String messageId = String.valueOf(String.valueOf(rejectedContext.messageId));
            sender.sendEvent(SSEEventType.FINISH.value(), new CompletionPayload(messageId, title));
        }
        sender.sendEvent(SSEEventType.DONE.value(), "[DONE]");
        sender.complete();
    }

    private record RejectedContext(String conversationId, String taskId, String messageId, String title) {
    }

    private record ClaimResult(boolean claimed, double score) {
        static ClaimResult notClaimed() {
            return new ClaimResult(false, 0D);
        }
    }

    /**
     * 释放一个许可证
     *
     * @param permitId 许可ID
     * @param permitRef 许可引用
     */
    private void releasePermit(String permitId, AtomicReference<String> permitRef) {
        if (permitRef.compareAndSet(permitId, null)) {
            redissonClient.getPermitExpirableSemaphore(SEMAPHORE_NAME)
                    .release(permitId);
            publishQueueNotify();
        }
    }

    /**
     * 加载 Lua 脚本
     *
     * @return Lua 脚本内容
     */
    private String loadLuaScript() {
        try {
            ClassPathResource resource = new ClassPathResource(CLAIM_LUA_PATH);
            return StreamUtils.copyToString(resource.getInputStream(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to load lua script: " + CLAIM_LUA_PATH, ex);
        }
    }

    private void runOnAcquire(Runnable onAcquire) {
        try {
            onAcquire.run();  // 执行传入的业务逻辑
        } catch (Exception ex) {
            log.warn("执行排队后入口失败", ex);
        }
    }

    /**
     * 获取当前用户ID
     *
     * @return 用户ID
     */
    private String resolveUserId() {
        String userId = UserContext.getUserId();
        if (StrUtil.isNotBlank(userId)) {
            return userId;
        }
        try {
            return StpUtil.getLoginIdAsString();
        } catch (Exception ignored) {
            return null;
        }
    }

    @PreDestroy
    public void shutdown() {
        if (notifyListenerId != -1) {
            redissonClient.getTopic(NOTIFY_TOPIC).removeListener(notifyListenerId);
        }
        scheduler.shutdown();
        awaitSchedulerShutdown();
        if (pollNotifier != null) {
            pollNotifier.shutdown();
        }
    }

    private void awaitSchedulerShutdown() {
        try {
            if (!scheduler.awaitTermination(3, TimeUnit.SECONDS)) {
                scheduler.shutdownNow();
            }
        } catch (InterruptedException ex) {
            scheduler.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    private static final class PollNotifier {
        private final IntSupplier permitSupplier;
        private final ScheduledExecutorService notifyExecutor = new ScheduledThreadPoolExecutor(
                1,
                r -> {
                    Thread thread = new Thread(r);
                    thread.setName("chat_queue_notify");
                    thread.setDaemon(true);
                    return thread;
                }
        );
        private final java.util.concurrent.ConcurrentHashMap<String, PollerEntry> pollers = new java.util.concurrent.ConcurrentHashMap<>();
        private final java.util.concurrent.atomic.AtomicBoolean firing = new java.util.concurrent.atomic.AtomicBoolean(false);
        private final ScheduledExecutorService cleanupExecutor = new ScheduledThreadPoolExecutor(
                1,
                r -> {
                    Thread thread = new Thread(r);
                    thread.setName("chat_queue_cleanup");
                    thread.setDaemon(true);
                    return thread;
                }
        );

        PollNotifier(IntSupplier permitSupplier) {
            this.permitSupplier = permitSupplier;
        }

        private record PollerEntry(Runnable poller, long registerTime) {
        }

        void register(String requestId, Runnable poller) {
            pollers.put(requestId, new PollerEntry(poller, System.currentTimeMillis()));
        }

        void unregister(String requestId) {
            pollers.remove(requestId);
        }

        private final java.util.concurrent.atomic.AtomicInteger pendingNotifications = new java.util.concurrent.atomic.AtomicInteger(0);

        void fire() {
            pendingNotifications.incrementAndGet();
            if (!firing.compareAndSet(false, true)) {
                return;
            }
            notifyExecutor.execute(() -> {
                do {
                    pendingNotifications.set(0);
                    try {
                        if (permitSupplier.getAsInt() <= 0) {
                            continue;
                        }
                        for (PollerEntry entry : pollers.values()) {
                            entry.poller().run();
                        }
                    } finally {
                        firing.set(false);
                    }
                } while (pendingNotifications.get() > 0 && firing.compareAndSet(false, true));
            });
        }

        void shutdown() {
            cleanupExecutor.shutdown();
            notifyExecutor.shutdown();
            awaitExecutorShutdown(cleanupExecutor);
            awaitExecutorShutdown(notifyExecutor);
            pollers.clear();
        }

        private void awaitExecutorShutdown(ScheduledExecutorService executor) {
            try {
                if (!executor.awaitTermination(2, TimeUnit.SECONDS)) {
                    executor.shutdownNow();
                }
            } catch (InterruptedException ex) {
                executor.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }

        private void startCleanup() {
            cleanupExecutor.scheduleAtFixedRate(() -> {
                long now = System.currentTimeMillis();
                pollers.entrySet().removeIf(entry ->
                        now - entry.getValue().registerTime() > TimeUnit.MINUTES.toMillis(5)
                );
            }, 1, 1, TimeUnit.MINUTES);
        }
    }
}
