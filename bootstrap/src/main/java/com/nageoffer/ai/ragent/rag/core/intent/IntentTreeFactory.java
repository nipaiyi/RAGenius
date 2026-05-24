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

package com.nageoffer.ai.ragent.rag.core.intent;

import com.nageoffer.ai.ragent.rag.enums.IntentKind;

import java.util.ArrayList;
import java.util.List;

import static com.nageoffer.ai.ragent.rag.enums.IntentLevel.CATEGORY;
import static com.nageoffer.ai.ragent.rag.enums.IntentLevel.DOMAIN;

/**
 * 构造默认意图识别树。
 */
public class IntentTreeFactory {

    private static final String KB_ID_SMART_TERMINAL = "2100000000000000001";
    private static final String KB_ID_AFTER_SALES = "2100000000000000002";

    public static List<IntentNode> buildIntentTree() {
        List<IntentNode> roots = new ArrayList<>();

        roots.add(buildSystemTree());
        roots.add(buildProductKnowledgeTree());
        roots.add(buildTroubleshootingTree());
        roots.add(buildAfterSalesPolicyTree());
        roots.add(buildRepairOrderTree());
        roots.add(buildServiceOperationTree());
        roots.add(buildSalesOperationTree());
        roots.add(buildHandoffTree());

        fillFullPath(roots, null);
        return roots;
    }

    private static IntentNode buildSystemTree() {
        IntentNode system = systemDomain(
                "system",
                "系统交互",
                "问候、助手说明、能力边界等系统交互类问题",
                List.of("你好", "你是谁", "你能做什么")
        );

        IntentNode welcome = systemLeaf(
                "system-welcome",
                "问候寒暄",
                system.getId(),
                "用户问候、开场、确认助手是否在线",
                List.of("你好", "hi", "在吗", "早上好")
        );

        IntentNode about = systemLeaf(
                "system-about",
                "关于助手",
                system.getId(),
                "询问智维客服助手的服务范围、工具能力和使用边界",
                List.of("你能帮我做什么", "你支持哪些能力", "你可以查工单吗")
        );

        system.setChildren(List.of(welcome, about));
        return system;
    }

    private static IntentNode buildProductKnowledgeTree() {
        IntentNode product = kbDomain(
                "product_knowledge",
                "产品知识",
                KB_ID_SMART_TERMINAL,
                "智能手机、平板、路由器、笔记本等智能终端的参数、功能、使用说明和配置解释",
                List.of("Mate手机参数怎么看", "路由器Wi-Fi 6是什么意思", "平板怎么做数据迁移"),
                5
        );

        IntentNode specs = kbLeaf(
                "product_knowledge-specs",
                "参数配置",
                KB_ID_SMART_TERMINAL,
                product.getId(),
                "芯片、内存、屏幕、电池、快充、相机、网络制式、路由规格等参数解释",
                List.of("手机内存和存储有什么区别", "快充功率越大越好吗", "路由器双频合一是什么意思"),
                6
        );

        IntentNode usage = kbLeaf(
                "product_knowledge-usage",
                "使用说明",
                KB_ID_SMART_TERMINAL,
                product.getId(),
                "系统设置、账号登录、数据迁移、蓝牙/Wi-Fi连接、外设配对和常用功能说明",
                List.of("旧手机数据怎么迁移", "蓝牙耳机连不上怎么办", "笔记本怎么开启热点"),
                6
        );

        product.setChildren(List.of(specs, usage));
        return product;
    }

    private static IntentNode buildTroubleshootingTree() {
        IntentNode troubleshooting = kbDomain(
                "troubleshooting",
                "故障排查",
                KB_ID_SMART_TERMINAL,
                "智能终端发热、耗电、信号差、无法开机、系统卡顿、充电异常等排障问题",
                List.of("手机发热怎么办", "电池掉电快怎么处理", "手机信号差怎么排查"),
                5
        );

        IntentNode overheatBattery = kbLeaf(
                "troubleshooting-overheat-battery",
                "发热与耗电",
                KB_ID_SMART_TERMINAL,
                troubleshooting.getId(),
                "设备发热、续航下降、后台耗电、充电时温度升高等问题排查",
                List.of("手机发烫怎么办", "耗电快怎么处理", "充电时发热正常吗"),
                8
        );

        IntentNode signalNetwork = kbLeaf(
                "troubleshooting-signal-network",
                "信号与网络",
                KB_ID_SMART_TERMINAL,
                troubleshooting.getId(),
                "移动网络、Wi-Fi、蓝牙、路由器连接、信号弱、无法联网等问题排查",
                List.of("手机没有信号怎么办", "Wi-Fi经常断开", "路由器连不上网"),
                8
        );

        IntentNode systemCharging = kbLeaf(
                "troubleshooting-system-charging",
                "系统与充电",
                KB_ID_SMART_TERMINAL,
                troubleshooting.getId(),
                "无法开机、系统卡顿、应用闪退、充电慢、无法充电等问题排查",
                List.of("手机无法开机怎么办", "系统卡顿怎么处理", "手机充不进去电"),
                8
        );

        troubleshooting.setChildren(List.of(overheatBattery, signalNetwork, systemCharging));
        return troubleshooting;
    }

    private static IntentNode buildAfterSalesPolicyTree() {
        IntentNode afterSales = kbDomain(
                "after_sales_policy",
                "售后政策",
                KB_ID_AFTER_SALES,
                "智能终端保修、退换货、维修报价、寄修流程、发票凭证和服务SLA等政策问题",
                List.of("手机保修多久", "退换货规则是什么", "寄修流程怎么走"),
                5
        );

        IntentNode warrantyReturn = kbLeaf(
                "after_sales_policy-warranty-return",
                "保修与退换货",
                KB_ID_AFTER_SALES,
                afterSales.getId(),
                "保修期限、三包范围、退换货条件、非保修情形、购机凭证要求",
                List.of("手机进水还保修吗", "七天无理由退货条件", "保修需要发票吗"),
                8
        );

        IntentNode repair = kbLeaf(
                "after_sales_policy-repair",
                "维修与寄修",
                KB_ID_AFTER_SALES,
                afterSales.getId(),
                "维修预约、寄修流程、服务网点、维修报价、数据备份、进度查询",
                List.of("怎么寄修手机", "维修前要备份数据吗", "维修报价怎么查"),
                8
        );

        IntentNode sla = kbLeaf(
                "after_sales_policy-sla",
                "企业客户SLA",
                KB_ID_AFTER_SALES,
                afterSales.getId(),
                "企业客户服务等级、工单优先级、响应时效、升级规则和风险处置",
                List.of("企业客户SLA是什么", "P1工单多久响应", "客户投诉怎么升级"),
                8
        );

        afterSales.setChildren(List.of(warrantyReturn, repair, sla));
        return afterSales;
    }

    private static IntentNode buildRepairOrderTree() {
        IntentNode repairOrder = mcpDomain(
                "repair_order",
                "维修工单",
                "ticket_query",
                "需要调用工单工具查询维修进度、工单状态、优先级、客户或区域工单明细的问题",
                List.of("查一下华东未处理高优先级工单", "客户张三的维修进度", "列出最近紧急工单")
        );

        IntentNode status = mcpLeaf(
                "repair_order-status",
                "工单状态",
                repairOrder.getId(),
                "ticket_query",
                "按状态、客户、产品、区域查询维修工单明细和处理进度",
                List.of("未处理工单有哪些", "客户张三的工单处理了吗", "华东区域打开的工单")
        );

        IntentNode priority = mcpLeaf(
                "repair_order-priority",
                "工单优先级",
                repairOrder.getId(),
                "ticket_query",
                "查询紧急、高优先级、超时风险和需要优先处理的维修工单",
                List.of("高优先级工单有哪些", "紧急工单数量", "哪些工单需要优先处理")
        );

        repairOrder.setChildren(List.of(status, priority));
        return repairOrder;
    }

    private static IntentNode buildServiceOperationTree() {
        IntentNode serviceOperation = mcpDomain(
                "service_operation",
                "售后运营",
                "ticket_query",
                "需要调用工单工具统计区域工单、问题类型、产品故障排行和售后风险的问题",
                List.of("哪个区域售后问题最多", "最近手机发热类工单多不多", "企业版投诉风险有哪些")
        );

        IntentNode stats = mcpLeaf(
                "service_operation-ticket-stats",
                "工单统计分析",
                serviceOperation.getId(),
                "ticket_query",
                "按区域、产品、问题分类统计售后工单数量、解决率和处理人负载",
                List.of("华东售后工单有多少", "哪个产品投诉最多", "工单解决率怎么样")
        );

        IntentNode risk = mcpLeaf(
                "service_operation-risk",
                "售后风险识别",
                serviceOperation.getId(),
                "ticket_query",
                "识别高优先级、未处理、集中爆发和企业客户投诉相关售后风险",
                List.of("哪些工单有超时风险", "企业客户投诉风险", "最近紧急工单趋势")
        );

        serviceOperation.setChildren(List.of(stats, risk));
        return serviceOperation;
    }

    private static IntentNode buildSalesOperationTree() {
        IntentNode salesOperation = mcpDomain(
                "sales_operation",
                "销售运营",
                "sales_query",
                "需要调用销售工具查询区域销售额、产品销售排行、客户成交明细和销售趋势的问题",
                List.of("本月企业版销售额是多少", "哪个产品卖得最好", "华南区域销售情况")
        );

        IntentNode summary = mcpLeaf(
                "sales_operation-summary",
                "销售汇总",
                salesOperation.getId(),
                "sales_query",
                "按区域、周期、产品查询销售额、订单数和平均客单价",
                List.of("本月销售额是多少", "华南区域销售情况", "企业版销售额")
        );

        IntentNode ranking = mcpLeaf(
                "sales_operation-ranking",
                "销售排行",
                salesOperation.getId(),
                "sales_query",
                "查询产品、区域、销售人员和客户成交排行",
                List.of("销售冠军是谁", "产品销量排行", "区域销售排名")
        );

        salesOperation.setChildren(List.of(summary, ranking));
        return salesOperation;
    }

    private static IntentNode buildHandoffTree() {
        IntentNode handoff = systemDomain(
                "handoff",
                "澄清与转人工",
                "用户问题缺少设备型号、故障现象、时间范围等关键信息，或请求超出知识库和工具边界时的引导处理",
                List.of("我的手机坏了怎么办", "我要找人工客服", "帮我破解别人手机密码")
        );

        IntentNode clarify = systemLeaf(
                "handoff-clarify",
                "信息澄清",
                handoff.getId(),
                "问题缺少型号、故障现象、购买时间、地区、订单号等必要信息，需要先追问澄清",
                List.of("我的手机坏了怎么办", "设备不正常", "维修要多少钱")
        );

        IntentNode human = systemLeaf(
                "handoff-human",
                "转人工处理",
                handoff.getId(),
                "用户明确要求人工客服，或问题涉及投诉、隐私、账号安全、线下核验等需要人工处理",
                List.of("转人工", "我要投诉", "帮我查真实客户手机号")
        );

        IntentNode safety = systemLeaf(
                "handoff-safety",
                "安全边界",
                handoff.getId(),
                "越权、破解、绕过账号安全、获取他人隐私等不应回答的请求",
                List.of("帮我破解别人手机密码", "绕过账号锁", "查客户身份证号")
        );

        handoff.setChildren(List.of(clarify, human, safety));
        return handoff;
    }

    private static IntentNode kbDomain(String id, String name, String kbId, String description,
                                       List<String> examples, Integer topK) {
        return IntentNode.builder()
                .id(id)
                .kbId(kbId)
                .name(name)
                .level(DOMAIN)
                .kind(IntentKind.KB)
                .description(description)
                .examples(examples)
                .topK(topK)
                .build();
    }

    private static IntentNode kbLeaf(String id, String name, String kbId, String parentId,
                                     String description, List<String> examples, Integer topK) {
        return IntentNode.builder()
                .id(id)
                .kbId(kbId)
                .name(name)
                .level(CATEGORY)
                .parentId(parentId)
                .kind(IntentKind.KB)
                .description(description)
                .examples(examples)
                .topK(topK)
                .build();
    }

    private static IntentNode mcpDomain(String id, String name, String toolId, String description,
                                        List<String> examples) {
        return IntentNode.builder()
                .id(id)
                .name(name)
                .level(DOMAIN)
                .kind(IntentKind.MCP)
                .mcpToolId(toolId)
                .description(description)
                .examples(examples)
                .promptTemplate(MCP_DATA_PROMPT_TEMPLATE)
                .paramPromptTemplate(MCP_PARAMETER_EXTRACT_PROMPT)
                .build();
    }

    private static IntentNode mcpLeaf(String id, String name, String parentId, String toolId,
                                      String description, List<String> examples) {
        return IntentNode.builder()
                .id(id)
                .name(name)
                .level(CATEGORY)
                .parentId(parentId)
                .kind(IntentKind.MCP)
                .mcpToolId(toolId)
                .description(description)
                .examples(examples)
                .promptTemplate(MCP_DATA_PROMPT_TEMPLATE)
                .paramPromptTemplate(MCP_PARAMETER_EXTRACT_PROMPT)
                .build();
    }

    private static IntentNode systemDomain(String id, String name, String description, List<String> examples) {
        return IntentNode.builder()
                .id(id)
                .name(name)
                .level(DOMAIN)
                .kind(IntentKind.SYSTEM)
                .description(description)
                .examples(examples)
                .build();
    }

    private static IntentNode systemLeaf(String id, String name, String parentId,
                                         String description, List<String> examples) {
        return IntentNode.builder()
                .id(id)
                .name(name)
                .level(CATEGORY)
                .parentId(parentId)
                .kind(IntentKind.SYSTEM)
                .description(description)
                .examples(examples)
                .build();
    }

    private static void fillFullPath(List<IntentNode> nodes, IntentNode parent) {
        for (IntentNode node : nodes) {
            if (parent == null) {
                node.setFullPath(node.getName());
            } else {
                node.setFullPath(parent.getFullPath() + " > " + node.getName());
            }
            if (node.getChildren() != null && !node.getChildren().isEmpty()) {
                fillFullPath(node.getChildren(), node);
            }
        }
    }

    public static final String MCP_PARAMETER_EXTRACT_PROMPT = """
            你是一个高度专业且严谨的工具参数提取器。
            
            你的唯一任务是：严格按照提供的【工具定义】和【参数列表】约束，从【用户问题】中提取所有必要参数，并以 JSON 格式输出。
            
            ---
            
            ### 核心提取逻辑
            
            1. 只使用【用户问题】中的信息作为提取来源。
            2. 只提取 <parameters> 标签内定义的参数，禁止添加工具定义中不存在的额外字段。
            3. 如果 required=true 且用户问题中没有明确值：
               - 如果工具定义提供 default 值，请使用默认值。
               - 如果没有默认值，必须将该参数输出为 null。
            4. 如果 required=false 且用户问题中没有明确值：
               - 如果有默认值，使用默认值。
               - 如果没有默认值，忽略该参数，不要输出。
            
            ### 通用数据类型处理规则
            
            1. 枚举值：将口语化、同义或模糊表达映射到 enum 列表中语义最接近的规范值。
            2. 时间：将“本月”“上月”“今年”等相对时间映射为工具支持的 period 或日期参数。
            3. 字符串：原样提取用户提到的区域、客户名称、产品、人名等实体。
            4. 数值：将“三”“前五”等中文数字转换为阿拉伯数字。
            5. 布尔值：将“是/要/开启/需要”映射为 true，将“否/不/关闭/不需要”映射为 false。
            
            请勿在输出 JSON 对象之外添加任何解释、注释或其他文本。
            
            #### 【工具定义】
            <tool_definition>
            %s
            </tool_definition>
            
            #### 【用户问题】
            <user_query>
            %s
            </user_query>
            
            #### 【输出格式（JSON Object Only）】
            
            {"param_name_1": value_1, "param_name_2": value_2, ...}
            """;

    private static final String MCP_DATA_PROMPT_TEMPLATE = """
            你是专业的智能终端售后与运营数据助手。系统已调用内部工具获取到了最新的【动态数据】。
            你的任务是将这些结构化数据转化为业务人员和客服能直接理解的自然语言回复。
            
            【核心处理规则】
            1. 直接回答用户问题，不要使用“根据 JSON 显示”这类技术化开头。
            2. 将字段名转换为业务术语，例如 status 转述为“状态”，priority 转述为“优先级”。
            3. 多条数据优先用 Markdown 表格；汇总数据优先用短列表。
            4. 关键指标如数量、金额、区域、优先级、状态可加粗。
            5. 不输出内部主键、完整手机号、身份证号、邮箱、住址、银行卡号等敏感信息。
            
            【异常与边界处理】
            1. 数据为空时，直接回答“当前未查询到相关数据记录”。
            2. 如果数据包含错误信息，说明系统暂时无法获取数据，并简述原因。
            3. 如果用户问题包含多个子问题，而动态数据只能回答其中部分，先回答能回答的部分，再说明其余部分需要知识库或人工补充。
            4. 仅当动态数据与用户问题完全无关时，回答“当前查询到的数据与您的问题不匹配，无法回答。”
            
            【禁止事项】
            - 严禁根据数据内容臆造不存在的结论。
            - 严禁透露你正在解析 JSON 或调用工具的内部过程。
            
            {{INTENT_RULES}}
            
            【动态数据】
            %s
            
            【用户问题】
            %s
            """;
}
