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

package com.nageoffer.ai.ragent.rag.core.mcp.client;

import com.nageoffer.ai.ragent.rag.core.mcp.MCPRequest;
import com.nageoffer.ai.ragent.rag.core.mcp.MCPResponse;
import com.nageoffer.ai.ragent.rag.core.mcp.MCPTool;
import com.nageoffer.ai.ragent.rag.core.mcp.MCPToolExecutor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 远程 MCP 工具执行器
 * 实现 MCPToolExecutor 接口，通过 MCPClient 远程调用 MCP Server 上的工具
 * 这定义了远程调用的类  而要想得到具体的远程工具 就需要实现这个类
 */
@Slf4j
@RequiredArgsConstructor
public class RemoteMCPToolExecutor implements MCPToolExecutor {

    private final MCPClient mcpClient;   // HTTP 客户端  其实就是你配置的那个服务器的URL  通过这个客户端来发HTTP请求
    private final MCPTool toolDefinition; // ← 工具定义（每个实例唯一）

    @Override
    public MCPTool getToolDefinition() {
        return toolDefinition;
    }

    @Override
    public MCPResponse execute(MCPRequest request) {
        //发 HTTP 请求
        long start = System.currentTimeMillis();
        try {
            String result = mcpClient.callTool(toolDefinition.getToolId(), request.getParameters());
            long costMs = System.currentTimeMillis() - start;

            if (result == null) {
                MCPResponse response = MCPResponse.error(request.getToolId(), "REMOTE_CALL_FAILED", "远程工具调用失败");
                response.setCostMs(costMs);
                return response;
            }

            MCPResponse response = MCPResponse.success(request.getToolId(), result);
            response.setCostMs(costMs);
            return response;
        } catch (Exception e) {
            long costMs = System.currentTimeMillis() - start;
            String reason = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            log.warn("远程 MCP 工具调用异常, toolId={}, reason={}", request.getToolId(), reason);

            MCPResponse response = MCPResponse.error(request.getToolId(), "REMOTE_CALL_ERROR", reason);
            response.setCostMs(costMs);
            return response;
        }
    }
}
