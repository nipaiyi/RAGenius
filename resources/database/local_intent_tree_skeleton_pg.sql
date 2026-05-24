-- Local intent tree skeleton for the smart terminal after-sales scenario (PostgreSQL)
-- This script only creates intent metadata. It does not create KB metadata or document content.
-- kind: 0=KB, 1=SYSTEM, 2=MCP
-- level: 0=DOMAIN, 1=CATEGORY, 2=TOPIC

BEGIN;

-- Disable starter nodes from older local skeletons when applying this script
-- over an existing development database.
UPDATE t_intent_node
SET deleted = 1,
    enabled = 0,
    update_time = CURRENT_TIMESTAMP
WHERE intent_code IN (
    'kb',
    'kb-phone',
    'kb-phone-buying',
    'kb-phone-specs',
    'kb-phone-trouble',
    'kb-leodep',
    'kb-leodep-setup',
    'kb-leodep-usage',
    'kb-free-tunnel',
    'kb-free-tunnel-setup',
    'kb-free-tunnel-trouble',
    'mcp',
    'mcp-weather',
    'mcp-weather-current',
    'mcp-weather-forecast',
    'mcp-sales',
    'mcp-sales-summary',
    'mcp-sales-ranking',
    'mcp-ticket',
    'mcp-ticket-status',
    'mcp-ticket-priority'
);

INSERT INTO t_intent_node (
    id, kb_id, intent_code, name, level, parent_code, description, examples,
    collection_name, top_k, mcp_tool_id, kind, prompt_snippet, prompt_template,
    param_prompt_template, sort_order, enabled, create_by, update_by,
    create_time, update_time, deleted
)
VALUES
    -- SYSTEM
    ('2600000000000000001', NULL, 'system', '系统交互', 0, NULL,
     '问候、助手说明、能力边界等系统交互类问题',
     '["你好","你是谁","你能做什么"]',
     NULL, NULL, NULL, 1, NULL, NULL, NULL, 10, 1, 'admin', 'admin', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    ('2600000000000000002', NULL, 'system-welcome', '问候寒暄', 1, 'system',
     '用户问候、开场、确认助手是否在线',
     '["你好","hi","在吗","早上好"]',
     NULL, NULL, NULL, 1, NULL, NULL, NULL, 11, 1, 'admin', 'admin', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    ('2600000000000000003', NULL, 'system-about', '关于助手', 1, 'system',
     '询问智维客服助手的服务范围、工具能力和使用边界',
     '["你能帮我做什么","你支持哪些能力","你可以查工单吗"]',
     NULL, NULL, NULL, 1, NULL, NULL, NULL, 12, 1, 'admin', 'admin', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),

    -- KB: Product knowledge
    ('2600000000000000010', '2100000000000000001', 'product_knowledge', '产品知识', 0, NULL,
     '智能手机、平板、路由器、笔记本等智能终端的参数、功能、使用说明和配置解释',
     '["Mate手机参数怎么看","路由器Wi-Fi 6是什么意思","平板怎么做数据迁移"]',
     'kb-smart-terminal', 5, NULL, 0, NULL, NULL, NULL, 20, 1, 'admin', 'admin', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    ('2600000000000000011', '2100000000000000001', 'product_knowledge-specs', '参数配置', 1, 'product_knowledge',
     '芯片、内存、屏幕、电池、快充、相机、网络制式、路由规格等参数解释',
     '["手机内存和存储有什么区别","快充功率越大越好吗","路由器双频合一是什么意思"]',
     'kb-smart-terminal', 6, NULL, 0, NULL, NULL, NULL, 21, 1, 'admin', 'admin', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    ('2600000000000000012', '2100000000000000001', 'product_knowledge-usage', '使用说明', 1, 'product_knowledge',
     '系统设置、账号登录、数据迁移、蓝牙/Wi-Fi连接、外设配对和常用功能说明',
     '["旧手机数据怎么迁移","蓝牙耳机连不上怎么办","笔记本怎么开启热点"]',
     'kb-smart-terminal', 6, NULL, 0, NULL, NULL, NULL, 22, 1, 'admin', 'admin', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),

    -- KB: Troubleshooting
    ('2600000000000000020', '2100000000000000001', 'troubleshooting', '故障排查', 0, NULL,
     '智能终端发热、耗电、信号差、无法开机、系统卡顿、充电异常等排障问题',
     '["手机发热怎么办","电池掉电快怎么处理","手机信号差怎么排查"]',
     'kb-smart-terminal', 5, NULL, 0, NULL, NULL, NULL, 30, 1, 'admin', 'admin', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    ('2600000000000000021', '2100000000000000001', 'troubleshooting-overheat-battery', '发热与耗电', 1, 'troubleshooting',
     '设备发热、续航下降、后台耗电、充电时温度升高等问题排查',
     '["手机发烫怎么办","耗电快怎么处理","充电时发热正常吗"]',
     'kb-smart-terminal', 8, NULL, 0, NULL, NULL, NULL, 31, 1, 'admin', 'admin', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    ('2600000000000000022', '2100000000000000001', 'troubleshooting-signal-network', '信号与网络', 1, 'troubleshooting',
     '移动网络、Wi-Fi、蓝牙、路由器连接、信号弱、无法联网等问题排查',
     '["手机没有信号怎么办","Wi-Fi经常断开","路由器连不上网"]',
     'kb-smart-terminal', 8, NULL, 0, NULL, NULL, NULL, 32, 1, 'admin', 'admin', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    ('2600000000000000023', '2100000000000000001', 'troubleshooting-system-charging', '系统与充电', 1, 'troubleshooting',
     '无法开机、系统卡顿、应用闪退、充电慢、无法充电等问题排查',
     '["手机无法开机怎么办","系统卡顿怎么处理","手机充不进去电"]',
     'kb-smart-terminal', 8, NULL, 0, NULL, NULL, NULL, 33, 1, 'admin', 'admin', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),

    -- KB: After-sales policy
    ('2600000000000000030', '2100000000000000002', 'after_sales_policy', '售后政策', 0, NULL,
     '智能终端保修、退换货、维修报价、寄修流程、发票凭证和服务SLA等政策问题',
     '["手机保修多久","退换货规则是什么","寄修流程怎么走"]',
     'kb-after-sales', 5, NULL, 0, NULL, NULL, NULL, 40, 1, 'admin', 'admin', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    ('2600000000000000031', '2100000000000000002', 'after_sales_policy-warranty-return', '保修与退换货', 1, 'after_sales_policy',
     '保修期限、三包范围、退换货条件、非保修情形、购机凭证要求',
     '["手机进水还保修吗","七天无理由退货条件","保修需要发票吗"]',
     'kb-after-sales', 8, NULL, 0, NULL, NULL, NULL, 41, 1, 'admin', 'admin', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    ('2600000000000000032', '2100000000000000002', 'after_sales_policy-repair', '维修与寄修', 1, 'after_sales_policy',
     '维修预约、寄修流程、服务网点、维修报价、数据备份、进度查询',
     '["怎么寄修手机","维修前要备份数据吗","维修报价怎么查"]',
     'kb-after-sales', 8, NULL, 0, NULL, NULL, NULL, 42, 1, 'admin', 'admin', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    ('2600000000000000033', '2100000000000000002', 'after_sales_policy-sla', '企业客户SLA', 1, 'after_sales_policy',
     '企业客户服务等级、工单优先级、响应时效、升级规则和风险处置',
     '["企业客户SLA是什么","P1工单多久响应","客户投诉怎么升级"]',
     'kb-after-sales', 8, NULL, 0, NULL, NULL, NULL, 43, 1, 'admin', 'admin', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),

    -- MCP: Repair order
    ('2600000000000000040', NULL, 'repair_order', '维修工单', 0, NULL,
     '需要调用工单工具查询维修进度、工单状态、优先级、客户或区域工单明细的问题',
     '["查一下华东未处理高优先级工单","客户张三的维修进度","列出最近紧急工单"]',
     NULL, NULL, 'ticket_query', 2, NULL, NULL, NULL, 50, 1, 'admin', 'admin', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    ('2600000000000000041', NULL, 'repair_order-status', '工单状态', 1, 'repair_order',
     '按状态、客户、产品、区域查询维修工单明细和处理进度',
     '["未处理工单有哪些","客户张三的工单处理了吗","华东区域打开的工单"]',
     NULL, NULL, 'ticket_query', 2, NULL, NULL, NULL, 51, 1, 'admin', 'admin', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    ('2600000000000000042', NULL, 'repair_order-priority', '工单优先级', 1, 'repair_order',
     '查询紧急、高优先级、超时风险和需要优先处理的维修工单',
     '["高优先级工单有哪些","紧急工单数量","哪些工单需要优先处理"]',
     NULL, NULL, 'ticket_query', 2, NULL, NULL, NULL, 52, 1, 'admin', 'admin', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),

    -- MCP: Service operation
    ('2600000000000000050', NULL, 'service_operation', '售后运营', 0, NULL,
     '需要调用工单工具统计区域工单、问题类型、产品故障排行和售后风险的问题',
     '["哪个区域售后问题最多","最近手机发热类工单多不多","企业版投诉风险有哪些"]',
     NULL, NULL, 'ticket_query', 2, NULL, NULL, NULL, 60, 1, 'admin', 'admin', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    ('2600000000000000051', NULL, 'service_operation-ticket-stats', '工单统计分析', 1, 'service_operation',
     '按区域、产品、问题分类统计售后工单数量、解决率和处理人负载',
     '["华东售后工单有多少","哪个产品投诉最多","工单解决率怎么样"]',
     NULL, NULL, 'ticket_query', 2, NULL, NULL, NULL, 61, 1, 'admin', 'admin', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    ('2600000000000000052', NULL, 'service_operation-risk', '售后风险识别', 1, 'service_operation',
     '识别高优先级、未处理、集中爆发和企业客户投诉相关售后风险',
     '["哪些工单有超时风险","企业客户投诉风险","最近紧急工单趋势"]',
     NULL, NULL, 'ticket_query', 2, NULL, NULL, NULL, 62, 1, 'admin', 'admin', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),

    -- MCP: Sales operation
    ('2600000000000000060', NULL, 'sales_operation', '销售运营', 0, NULL,
     '需要调用销售工具查询区域销售额、产品销售排行、客户成交明细和销售趋势的问题',
     '["本月企业版销售额是多少","哪个产品卖得最好","华南区域销售情况"]',
     NULL, NULL, 'sales_query', 2, NULL, NULL, NULL, 70, 1, 'admin', 'admin', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    ('2600000000000000061', NULL, 'sales_operation-summary', '销售汇总', 1, 'sales_operation',
     '按区域、周期、产品查询销售额、订单数和平均客单价',
     '["本月销售额是多少","华南区域销售情况","企业版销售额"]',
     NULL, NULL, 'sales_query', 2, NULL, NULL, NULL, 71, 1, 'admin', 'admin', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    ('2600000000000000062', NULL, 'sales_operation-ranking', '销售排行', 1, 'sales_operation',
     '查询产品、区域、销售人员和客户成交排行',
     '["销售冠军是谁","产品销量排行","区域销售排名"]',
     NULL, NULL, 'sales_query', 2, NULL, NULL, NULL, 72, 1, 'admin', 'admin', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),

    -- SYSTEM: Handoff
    ('2600000000000000070', NULL, 'handoff', '澄清与转人工', 0, NULL,
     '用户问题缺少设备型号、故障现象、时间范围等关键信息，或请求超出知识库和工具边界时的引导处理',
     '["我的手机坏了怎么办","我要找人工客服","帮我破解别人手机密码"]',
     NULL, NULL, NULL, 1, NULL, NULL, NULL, 80, 1, 'admin', 'admin', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    ('2600000000000000071', NULL, 'handoff-clarify', '信息澄清', 1, 'handoff',
     '问题缺少型号、故障现象、购买时间、地区、订单号等必要信息，需要先追问澄清',
     '["我的手机坏了怎么办","设备不正常","维修要多少钱"]',
     NULL, NULL, NULL, 1, NULL, NULL, NULL, 81, 1, 'admin', 'admin', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    ('2600000000000000072', NULL, 'handoff-human', '转人工处理', 1, 'handoff',
     '用户明确要求人工客服，或问题涉及投诉、隐私、账号安全、线下核验等需要人工处理',
     '["转人工","我要投诉","帮我查真实客户手机号"]',
     NULL, NULL, NULL, 1, NULL, NULL, NULL, 82, 1, 'admin', 'admin', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    ('2600000000000000073', NULL, 'handoff-safety', '安全边界', 1, 'handoff',
     '越权、破解、绕过账号安全、获取他人隐私等不应回答的请求',
     '["帮我破解别人手机密码","绕过账号锁","查客户身份证号"]',
     NULL, NULL, NULL, 1, NULL, NULL, NULL, 83, 1, 'admin', 'admin', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0)
ON CONFLICT (id) DO UPDATE
SET
    kb_id = EXCLUDED.kb_id,
    intent_code = EXCLUDED.intent_code,
    name = EXCLUDED.name,
    level = EXCLUDED.level,
    parent_code = EXCLUDED.parent_code,
    description = EXCLUDED.description,
    examples = EXCLUDED.examples,
    collection_name = EXCLUDED.collection_name,
    top_k = EXCLUDED.top_k,
    mcp_tool_id = EXCLUDED.mcp_tool_id,
    kind = EXCLUDED.kind,
    prompt_snippet = EXCLUDED.prompt_snippet,
    prompt_template = EXCLUDED.prompt_template,
    param_prompt_template = EXCLUDED.param_prompt_template,
    sort_order = EXCLUDED.sort_order,
    enabled = EXCLUDED.enabled,
    update_by = EXCLUDED.update_by,
    update_time = CURRENT_TIMESTAMP,
    deleted = 0;

COMMIT;
