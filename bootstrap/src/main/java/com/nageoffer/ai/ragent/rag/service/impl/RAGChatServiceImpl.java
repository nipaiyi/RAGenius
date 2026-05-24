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

package com.nageoffer.ai.ragent.rag.service.impl;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.StrUtil;
import com.nageoffer.ai.ragent.framework.context.UserContext;
import com.nageoffer.ai.ragent.framework.convention.ChatMessage;
import com.nageoffer.ai.ragent.framework.convention.ChatRequest;
import com.nageoffer.ai.ragent.framework.trace.RagTraceContext;
import com.nageoffer.ai.ragent.infra.chat.LLMService;
import com.nageoffer.ai.ragent.infra.chat.StreamCallback;
import com.nageoffer.ai.ragent.infra.chat.StreamCancellationHandle;
import com.nageoffer.ai.ragent.rag.aop.ChatRateLimit;
import com.nageoffer.ai.ragent.rag.core.guidance.GuidanceDecision;
import com.nageoffer.ai.ragent.rag.core.guidance.IntentGuidanceService;
import com.nageoffer.ai.ragent.rag.core.intent.IntentResolver;
import com.nageoffer.ai.ragent.rag.core.memory.ConversationMemoryService;
import com.nageoffer.ai.ragent.rag.core.prompt.PromptContext;
import com.nageoffer.ai.ragent.rag.core.prompt.PromptTemplateLoader;
import com.nageoffer.ai.ragent.rag.core.prompt.RAGPromptService;
import com.nageoffer.ai.ragent.rag.core.retrieve.RetrievalEngine;
import com.nageoffer.ai.ragent.rag.core.rewrite.QueryRewriteService;
import com.nageoffer.ai.ragent.rag.core.rewrite.RewriteResult;
import com.nageoffer.ai.ragent.rag.dto.IntentGroup;
import com.nageoffer.ai.ragent.rag.dto.RetrievalContext;
import com.nageoffer.ai.ragent.rag.dto.SubQuestionIntent;
import com.nageoffer.ai.ragent.rag.service.RAGChatService;
import com.nageoffer.ai.ragent.rag.service.handler.StreamCallbackFactory;
import com.nageoffer.ai.ragent.rag.service.handler.StreamTaskManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.ArrayList;
import java.util.List;

import static com.nageoffer.ai.ragent.rag.constant.RAGConstant.CHAT_SYSTEM_PROMPT_PATH;
import static com.nageoffer.ai.ragent.rag.constant.RAGConstant.DEFAULT_TOP_K;

/**
 * RAG 对话服务默认实现
 * <p>
 * 核心流程：
 * 记忆加载 -> 改写拆分 -> 意图解析 -> 歧义引导 -> 检索(MCP+KB) -> Prompt 组装 -> 流式输出
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RAGChatServiceImpl implements RAGChatService {

    private final LLMService llmService;
    private final RAGPromptService promptBuilder;
    private final PromptTemplateLoader promptTemplateLoader;
    private final ConversationMemoryService memoryService;
    private final StreamTaskManager taskManager;
    private final IntentGuidanceService guidanceService;
    private final StreamCallbackFactory callbackFactory;
    private final QueryRewriteService queryRewriteService;
    private final IntentResolver intentResolver;
    private final RetrievalEngine retrievalEngine;

    @Override
    @ChatRateLimit //这个注解是聊天频率限制的注解 标记需要进行全局并发限流和排队的 SSE（Server-Sent Events）入口方法 防止系统被过多的并发聊天请求压垮
    public void streamChat(String question, String conversationId, Boolean deepThinking, SseEmitter emitter) {
        String actualConversationId = StrUtil.isBlank(conversationId) ? IdUtil.getSnowflakeNextIdStr() : conversationId; // 会话ID 如果当前会话为空就 生成一个新的会话ID
        String taskId = StrUtil.isBlank(RagTraceContext.getTaskId())
                ? IdUtil.getSnowflakeNextIdStr()
                : RagTraceContext.getTaskId(); // 任务ID 如果当前上下文中没有任务ID，就生成一个新的任务ID 就是run  其实在看了@ChatRateLimit 注解背后的工作后 才发现这里是已经放进去了 只不过是习惯性的再检查
        log.info("开始流式对话，会话ID：{}，任务ID：{}", actualConversationId, taskId);
        boolean thinkingEnabled = Boolean.TRUE.equals(deepThinking); // 是否启用深度思考
        // 这行代码创建了一个流式响应回调处理器，它负责将 LLM（大语言模型）生成的内容实时推送到前端，同时完成会话记忆存储、任务管理、SSE 事件封装等所有与"流式输出"相关的基础设施工作。
        StreamCallback callback = callbackFactory.createChatEventHandler(emitter, actualConversationId, taskId);

        //加载历史对话记忆 从这里开始就是会话记忆部分 将其加载到历史对话中
        String userId = UserContext.getUserId();
        List<ChatMessage> history = memoryService.loadAndAppend(actualConversationId, userId, ChatMessage.user(question));

        //查询改写与子问题拆分  改写：把省略、指代、口语化表达变成更明确的问题（结合 history 补全上下文）    拆分：如果一句话里有多个独立诉求，会拆成子问题（sub-questions）
        //改写使得意图识别更准 拆分可以对不同子问题分别走KB或工具
        RewriteResult rewriteResult = queryRewriteService.rewriteWithSplit(question, history);
        // 把改写/拆分后的问题做“意图识别 + 路由准备”，产出一组候选意图结果。 它是意图识别，而且是多子问题、多候选分数的识别，不只是简单打一个标签。
        //但它还不执行知识库查询、也不直接调用工具；它只是先“判路由方向”，给后续步骤用。
        //识别的意图大类是三种：1 KB：知识库类意图（后续走检索/RAG） 2 MCP：工具/实时数据类意图（后续可走工具链路） 3  SYSTEM：系统/闲聊/介绍类意图（可直接走系统回复，不一定检索
        //这行之后通常会发生三种分流：  1 纯 SYSTEM：直接生成系统回答（不必走检索） 2 KB/MCP 或混合：进入检索与上下文组装，再交给 LLM 生成   3 多候选且歧义明显：进入澄清引导（先问清再答）
        //2 个子问题，候选总共 6 个 -> 先保底 2 个（每题1个）+ 再补 1 个全局高分 = 最终 3 个
        List<SubQuestionIntent> subIntents = intentResolver.resolve(rewriteResult);

        //歧义检测与引导  检测用户问题是否存在歧义，如果有则引导用户澄清。 将改写后的问题作为参数传递给意图识别模块，并获取意图识别结果。
        GuidanceDecision guidanceDecision = guidanceService.detectAmbiguity(rewriteResult.rewrittenQuestion(), subIntents);
        //有歧义引导用户澄清
        if (guidanceDecision.isPrompt()) {
            callback.onContent(guidanceDecision.getPrompt()); // 流式输出引导提示
            callback.onComplete();
            return;
        }

        //纯系统意图处理（105-117 行）  处理不需要检索知识的纯系统级问题（如问候、闲聊等）
        //判断是否全为系统意图
        boolean allSystemOnly = subIntents.stream()
                .allMatch(si -> intentResolver.isSystemOnly(si.nodeScores()));
        if (allSystemOnly) {
            //提取自定义提示模板
            String customPrompt = subIntents.stream()
                    .flatMap(si -> si.nodeScores().stream())
                    .map(ns -> ns.getNode().getPromptTemplate())
                    .filter(StrUtil::isNotBlank)
                    .findFirst()
                    .orElse(null);
            //调用系统响应处理器
            StreamCancellationHandle handle = streamSystemResponse(rewriteResult.rewrittenQuestion(), history, customPrompt, callback);
            //将任务 ID 和流式句柄绑定
            taskManager.bindHandle(taskId, handle);
            return;
        }

        //执行检索 根据意图解析结果，从多个知识源并行检索相关文档。
        //检索策略：  属于是KB检索/MCP调用 -> 多路召回
//          MCP 检索：调用外部工具/API 获取实时数据
//          KB 检索：从向量数据库中检索相关知识片段
//          多路召回：同时从多个节点检索，然后合并结果
        RetrievalContext ctx = retrievalEngine.retrieve(subIntents, DEFAULT_TOP_K);
        if (ctx.isEmpty()) {
            String emptyReply = "未检索到与问题相关的文档内容。";
            callback.onContent(emptyReply);
            callback.onComplete();
            return;
        }

        // 聚合所有意图用于 prompt 规划
        //将分散的子问题意图合并为一个统一的意图组，用于后续的 Prompt 组装
        //合并策略有些，如：去重相同的知识节点  按优先级排序  统计各类型意图的数量
        IntentGroup mergedGroup = intentResolver.mergeIntentGroup(subIntents);

        //流式调用 LLM 生成答案 （这是核心 其中prompt组装也在这个环节中）
        StreamCancellationHandle handle = streamLLMResponse(
                rewriteResult,  // ① 改写结果（包含改写后的问题 + 子问题列表）
                ctx,            // ② 检索上下文（包含 MCP/KB 的检索结果）
                mergedGroup,    // ③ 聚合后的意图组（KB/MCP 意图汇总）
                history,        // ④ 历史对话记忆
                thinkingEnabled, // ⑤ 是否启用深度思考模式
                callback        // ⑥ 流式回调处理器（负责推送 SSE）
        );
        //绑定任务句柄  将任务 ID 和流式句柄关联起来  用户可以通过 /rag/v3/stop?taskId=xxx 取消正在进行的回答
        // 句柄内部会调用 LLM 的中断接口
        taskManager.bindHandle(taskId, handle);
    }

    @Override
    public void stopTask(String taskId) {
        taskManager.cancel(taskId);
    }

    // ==================== LLM 响应 ====================

    private StreamCancellationHandle streamSystemResponse(String question, List<ChatMessage> history,
                                                          String customPrompt, StreamCallback callback) {
        // ① 选择系统提示：自定义优先，否则用默认
        String systemPrompt = StrUtil.isNotBlank(customPrompt)
                ? customPrompt
                : promptTemplateLoader.load(CHAT_SYSTEM_PROMPT_PATH);
        // ② 组装消息列表
        List<ChatMessage> messages = new ArrayList<>();
        messages.add(ChatMessage.system(systemPrompt));
        if (CollUtil.isNotEmpty(history)) {
            messages.addAll(history.subList(0, history.size() - 1));
        }
        messages.add(ChatMessage.user(question));
        // ③ 构建 LLM 请求
        ChatRequest req = ChatRequest.builder()
                .messages(messages)
                .temperature(0.7D)
                .thinking(false)
                .build();
        return llmService.streamChat(req, callback);
    }

    /**
     * 流式 LLM 响应处理
     */
    private StreamCancellationHandle streamLLMResponse(RewriteResult rewriteResult, RetrievalContext ctx,
                                                       IntentGroup intentGroup, List<ChatMessage> history,
                                                       boolean deepThinking, StreamCallback callback) {
        // 1. 构建 Prompt 上下文
        PromptContext promptContext = PromptContext.builder()
                .question(rewriteResult.rewrittenQuestion())
                .mcpContext(ctx.getMcpContext())
                .kbContext(ctx.getKbContext())
                .mcpIntents(intentGroup.mcpIntents())
                .kbIntents(intentGroup.kbIntents())
                .intentChunks(ctx.getIntentChunks())
                .build();
        // 2. 组装完整的消息列表 其中包含了系统模板、历史信息、用户问题、子问题列表
        List<ChatMessage> messages = promptBuilder.buildStructuredMessages(
                promptContext,
                history,
                rewriteResult.rewrittenQuestion(),
                rewriteResult.subQuestions()  // 传入子问题列表
        );
        // 3. 构建 LLM 请求
        ChatRequest chatRequest = ChatRequest.builder()
                .messages(messages)
                .thinking(deepThinking)
                .temperature(ctx.hasMcp() ? 0.3D : 0D)  // MCP 场景稍微放宽温度
                .topP(ctx.hasMcp() ? 0.8D : 1D)
                .build();
        // 4. 调用 LLM 流式接口
        return llmService.streamChat(chatRequest, callback);
    }
}
