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

import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.StrUtil;
import com.nageoffer.ai.ragent.framework.context.UserContext;
import com.nageoffer.ai.ragent.framework.trace.RagTraceContext;
import com.nageoffer.ai.ragent.rag.config.RagTraceProperties;
import com.nageoffer.ai.ragent.rag.dao.entity.RagTraceRunDO;
import com.nageoffer.ai.ragent.rag.service.RagTraceRecordService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Date;

/**
 * SSE 全局限流切面，避免业务代码侵入
 */
@Slf4j
@Aspect
@Component
@RequiredArgsConstructor
public class ChatRateLimitAspect {

    private static final String STATUS_RUNNING = "RUNNING";
    private static final String STATUS_SUCCESS = "SUCCESS";
    private static final String STATUS_ERROR = "ERROR";

    private final ChatQueueLimiter chatQueueLimiter;
    private final RagTraceProperties ragTraceProperties;
    private final RagTraceRecordService traceRecordService;

    /**
     * 拦截所有有 @ChatRateLimit 注解的方法
     * 这其实是一个切面，拦截所有有 @ChatRateLimit 注解的方法  这里用的是注解的格式 还可以用 @Around("execution(* *(..))") 这种方式
     */
    //ProceedingJoinPoint 就代表了你要执行的哪个目标方法 这是一个AOP切面
    @Around("@annotation(com.nageoffer.ai.ragent.rag.aop.ChatRateLimit)")
    public Object limitStreamChat(ProceedingJoinPoint joinPoint) throws Throwable {
        Object[] args = joinPoint.getArgs(); // 获取要调用方法的方法参数
        if (args == null || args.length < 4 || !(args[3] instanceof SseEmitter emitter)) {
            return joinPoint.proceed(); // 如果参数中没有 SseEmitter，则直接调用目标方法 相当于直接执行方法
        }

        String question = args[0] instanceof String q ? q : "";  //叫什么无所谓 真正脆弱的点在其位置 以及类型
        String conversationId = args[1] instanceof String cid ? cid : null;
        String actualConversationId = StrUtil.isBlank(conversationId) ? IdUtil.getSnowflakeNextIdStr() : conversationId;
        args[1] = actualConversationId;
        Object target = joinPoint.getTarget(); // 获取目标对象 就是被调用方法的那个对象实例本身 比如调用RAGChatServiceImpl.streamChat方法时
                                               // 那目标对象就是RAGChatServiceImpl
        MethodSignature signature = (MethodSignature) joinPoint.getSignature(); // 获取目标方法签名 方法的"身份证"，包含了方法的所有声明信息 方法名、返回类型、参数类型、参数名称
        Method method = signature.getMethod(); // 获取目标方法 可以动态调用
        // 进入排队限流器
        chatQueueLimiter.enqueue(question, actualConversationId, emitter, () -> {
            invokeWithTrace(method, target, args, question, actualConversationId, emitter);
        });   //这里只是定义了一个Runnable对象 具体的线程调用在enqueue方法中 你会发现它使用的 Executor chatEntryExecutor 中的线程
        return null;// 异步执行，立即返回 将线程放回队列 等待被调用 释放tomcat 线程
    }

    private void invokeWithTrace(Method method,
                                 Object target,
                                 Object[] args,
                                 String question,
                                 String conversationId,
                                 SseEmitter emitter) {
        if (!ragTraceProperties.isEnabled()) {
            invokeTarget(method, target, args, emitter);
            return;
        }
        // ① 限流排队前先生成 ID
        String traceId = IdUtil.getSnowflakeNextIdStr();  // 全局唯一链路ID
        String taskId = IdUtil.getSnowflakeNextIdStr();   // 任务执行ID
        long startMillis = System.currentTimeMillis();
        // ② 创建 Trace 运行记录（写入数据库 t_rag_trace_run）
        traceRecordService.startRun(RagTraceRunDO.builder()
                .traceId(traceId)
                .traceName("rag-stream-chat")
                .entryMethod(method.getDeclaringClass().getName() + "#" + method.getName())
                .conversationId(conversationId)
                .taskId(taskId)
                .userId(UserContext.getUserId())
                .status(STATUS_RUNNING)
                .startTime(new Date())
                .extraData(StrUtil.format("{\"questionLength\":{}}", StrUtil.length(question)))
                .build());

        RagTraceContext.setTraceId(traceId);
        RagTraceContext.setTaskId(taskId);
        try {
            method.invoke(target, args); //直到现在就去执行RAGChatServiceLmpl.streamChat 方法
            traceRecordService.finishRun(//finishRun先运行 之后sse才会关闭 释放信号量
                    traceId,
                    STATUS_SUCCESS,
                    null,
                    new Date(),
                    System.currentTimeMillis() - startMillis
            );
        } catch (Throwable ex) {
            Throwable cause = unwrap(ex);
            traceRecordService.finishRun(
                    traceId,
                    STATUS_ERROR,
                    truncateError(cause),
                    new Date(),
                    System.currentTimeMillis() - startMillis
            );
            log.warn("执行流式对话失败", cause);
            emitter.completeWithError(cause);
        } finally {
            RagTraceContext.clear();
        }
    }

    /**
     * 直接调用目标方法
     */
    private void invokeTarget(Method method, Object target, Object[] args, SseEmitter emitter) {
        try {
            method.invoke(target, args);
        } catch (Throwable ex) {
            Throwable cause = unwrap(ex);
            log.warn("执行流式对话失败", cause);
            emitter.completeWithError(cause);
        }
    }

    private Throwable unwrap(Throwable throwable) {
        if (throwable instanceof InvocationTargetException invocationTargetException
                && invocationTargetException.getTargetException() != null) {
            return invocationTargetException.getTargetException();
        }
        return throwable;
    }

    private String truncateError(Throwable throwable) {
        if (throwable == null) {
            return null;
        }
        String message = throwable.getClass().getSimpleName() + ": " + StrUtil.blankToDefault(throwable.getMessage(), "");
        if (message.length() <= ragTraceProperties.getMaxErrorLength()) {
            return message;
        }
        return message.substring(0, ragTraceProperties.getMaxErrorLength());
    }
}
