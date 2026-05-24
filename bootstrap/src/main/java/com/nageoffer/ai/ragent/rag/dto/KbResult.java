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

package com.nageoffer.ai.ragent.rag.dto;

import com.nageoffer.ai.ragent.framework.convention.RetrievedChunk;

import java.util.List;
import java.util.Map;

/**
 * KB 检索结果
 * 这是用于封装KB检索的完整结果
 * @param groupedContext 分组后的上下文文本 这是一个格式化后的字符串，将所有检索到的文档片段组织成 LLM 可以理解的文本格式 “分组"指的是：按照不同的意图节点ID将文档片段分类后，再拼接成的完整文本
 * @param intentChunks   意图 ID -> 分片列表  展示引用来源、调试分析、二次处理  Key: 意图节点的 ID（字符串）   Value: 该意图节点对应的所有检索片段列表
 */
public record KbResult(String groupedContext, Map<String, List<RetrievedChunk>> intentChunks) {
    /**
     * 空结果
     */
    public static KbResult empty() {
        return new KbResult("", Map.of());
    }
}
