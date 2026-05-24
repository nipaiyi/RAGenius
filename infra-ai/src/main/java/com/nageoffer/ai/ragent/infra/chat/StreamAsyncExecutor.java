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

package com.nageoffer.ai.ragent.infra.chat;

import com.nageoffer.ai.ragent.infra.http.ModelClientErrorType;
import com.nageoffer.ai.ragent.infra.http.ModelClientException;
import okhttp3.Call;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * 流式任务异步执行器
 * 统一处理线程池提交、拒绝兜底和取消句柄构建逻辑
 */
final class StreamAsyncExecutor {

    private static final String STREAM_BUSY_MESSAGE = "流式线程池繁忙";

    private StreamAsyncExecutor() {
    }

    /**
     * 提交任务
     *
     * @param executor 线程池
     * @param call     请求
     * @param callback 回调
     * @param streamTask 实际执行逻辑
     * @return 句柄
     */
    static StreamCancellationHandle submit(Executor executor,
                                           Call call,
                                           StreamCallback callback,
                                           Consumer<AtomicBoolean> streamTask) {
        // 任务取消标记
        AtomicBoolean cancelled = new AtomicBoolean(false);
        try {
            // ② 异步执行流式任务
            CompletableFuture.runAsync(() -> streamTask.accept(cancelled), executor);
            //改写为匿名内部类好看一点
//            CompletableFuture.runAsync(new Runnable() {
//                @Override
//                public void run() {
//                    streamTask.accept(cancelled);
//                }
//            }, executor);
        } catch (RejectedExecutionException ex) {
            // ③ 线程池拒绝处理（繁忙）
            call.cancel();
            callback.onError(new ModelClientException(STREAM_BUSY_MESSAGE, ModelClientErrorType.SERVER_ERROR, null, ex));
            return StreamCancellationHandles.noop(); // 返回空操作句柄
        }
        // ④ 返回 取消句柄（封装 call 和 cancelled 标志） 任务还在异步线程中跑但是主线程要返回句柄
        return StreamCancellationHandles.fromOkHttp(call, cancelled);
    }
}
