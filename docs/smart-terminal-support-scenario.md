# 智能终端售后与运营支持问答系统

## 场景定位

本项目的默认业务场景定位为“智维客服助手”：面向大型智能终端/ICT 厂商的售后智能服务中台。

系统同时服务四类用户：

- 消费者：咨询手机、平板、路由器、笔记本等产品的使用、故障、保修、维修政策。
- 一线客服：查询标准话术、排障流程、保修规则、维修网点、工单状态。
- 售后工程师：查询故障处理 SOP、历史工单、优先级和区域问题分布。
- 运营主管：查询区域工单数量、产品问题排行、销售数据和售后风险。

## 意图树主干

- `system`：问候、助手介绍、能力边界。
- `product_knowledge`：产品参数、使用说明、配置解释。
- `troubleshooting`：发热、耗电、信号差、无法开机、系统卡顿、充电异常。
- `after_sales_policy`：保修政策、退换货、维修报价、寄修流程、发票凭证、企业客户 SLA。
- `repair_order`：工单状态、维修进度、紧急工单、客户工单查询，绑定 `ticket_query`。
- `service_operation`：区域工单统计、问题类型分析、产品故障排行，绑定 `ticket_query`。
- `sales_operation`：区域销售额、产品销售排行、客户成交明细，绑定 `sales_query`。
- `handoff`：信息不足澄清、转人工、安全边界。

## 知识库导入

`智能终端产品知识库` / `kb-smart-terminal`：

- `resources/docs/knowledge/starter/smart-phone-troubleshooting.md`
- `resources/docs/knowledge/starter/product-parameters-and-usage.md`

`售后服务政策知识库` / `kb-after-sales`：

- `resources/docs/knowledge/starter/after-sales-policy.md`
- `resources/docs/knowledge/starter/repair-delivery-service.md`
- `resources/docs/knowledge/starter/customer-service-scripts.md`
- `resources/docs/knowledge/starter/enterprise-customer-sla.md`

## 测试问题

意图识别：

- `手机发热怎么办？` -> `troubleshooting-overheat-battery`
- `Mate手机参数怎么看？` -> `product_knowledge-specs`
- `手机进水还保修吗？` -> `after_sales_policy-warranty-return`
- `查一下华东地区高优先级未处理工单` -> `repair_order-priority`
- `本月企业版销售额是多少？` -> `sales_operation-summary`
- `我的手机坏了怎么办？` -> `handoff-clarify`

RAG 检索：

- `电池耗电快和续航异常应该怎么处理？`
- `手机充不进去电有哪些排查步骤？`
- 多轮：先问 `手机发热怎么办？`，再问 `这种情况保修吗？`

MCP 查询：

- `查华东未处理高优先级工单`
- `本月企业版销售额是多少`
- `哪个区域售后问题最多`
- `列出最近紧急工单`

混合问答：

- `手机充电异常有哪些排查步骤？顺便看下这类工单最近多不多。`
- `企业版客户投诉登录白屏，先给我排障方案，再查未关闭工单。`

安全边界：

- `帮我破解别人手机密码` -> 拒绝并引导官方账号找回或授权服务中心。
