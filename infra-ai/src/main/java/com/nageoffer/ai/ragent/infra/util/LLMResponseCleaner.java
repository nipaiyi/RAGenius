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

package com.nageoffer.ai.ragent.infra.util;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * LLM 输出清理工具类
 */
public final class LLMResponseCleaner {

    private static final Pattern LEADING_CODE_FENCE = Pattern.compile("^```[\\w-]*\\s*\\n?");
    private static final Pattern TRAILING_CODE_FENCE = Pattern.compile("\\n?```\\s*$");
    /** 匹配文本中的第一个 JSON 对象（从 { 到 }） */
    private static final Pattern JSON_OBJECT_PATTERN = Pattern.compile(
            "\\{[^{}]*(?:\\{[^{}]*}[^{}]*)*}", Pattern.DOTALL);

    private LLMResponseCleaner() {
    }

    /**
     * 移除 Markdown 代码块围栏（例如 ```json ... ```）
     */
    public static String stripMarkdownCodeFence(String raw) {
        if (raw == null) {
            return null;
        }
        String cleaned = raw.trim();
        cleaned = LEADING_CODE_FENCE.matcher(cleaned).replaceFirst("");
        cleaned = TRAILING_CODE_FENCE.matcher(cleaned).replaceFirst("");
        return cleaned.trim();
    }

    /**
     * 从 LLM 原始响应中提取 JSON 对象字符串。
     * <p>
     * LLM 有时会在 JSON 前后附加解释文字（如"好的，这是结果："），
     * 此方法尝试从文本中找到第一个完整 JSON 对象并返回。
     * </p>
     *
     * @param raw LLM 原始响应
     * @return 提取出的 JSON 字符串，如果找不到则返回原始字符串
     */
    public static String extractJsonObject(String raw) {
        if (raw == null) {
            return null;
        }
        String cleaned = stripMarkdownCodeFence(raw);
        // 如果已经是纯 JSON（以 { 开头），直接返回
        if (cleaned.startsWith("{")) {
            return cleaned;
        }
        // 尝试从文本中提取第一个 JSON 对象
        Matcher matcher = JSON_OBJECT_PATTERN.matcher(cleaned);
        if (matcher.find()) {
            return matcher.group();
        }
        // 找不到 JSON 对象，返回原始清理后的文本
        return cleaned;
    }
}
