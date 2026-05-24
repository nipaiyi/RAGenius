# Starter Knowledge Pack

This folder contains starter markdown files for the seeded smart terminal after-sales scenario in `resources/database/init_kb_intent_seed_pg.sql`.

## KB and Collection Mapping

1. `智能终端产品知识库` -> `kb_smart_terminal`
2. `售后服务政策知识库` -> `kb_after_sales`

## Recommended Import Mapping

Import the following files into `智能终端产品知识库`:

1. `smart-phone-troubleshooting.md`
2. `product-parameters-and-usage.md`

Import the following files into `售后服务政策知识库`:

1. `after-sales-policy.md`
2. `repair-delivery-service.md`
3. `customer-service-scripts.md`
4. `enterprise-customer-sla.md`

## Intent Coverage

1. `product_knowledge-specs` -> product parameters and configuration explanations.
2. `product_knowledge-usage` -> daily usage, setup, data migration and connectivity.
3. `troubleshooting-overheat-battery` -> overheating, battery drain and charging heat.
4. `troubleshooting-signal-network` -> cellular, Wi-Fi, Bluetooth and router connectivity.
5. `troubleshooting-system-charging` -> boot, lag, app crash and charging failures.
6. `after_sales_policy-warranty-return` -> warranty, return and exchange rules.
7. `after_sales_policy-repair` -> repair appointment, mail-in repair and repair quotes.
8. `after_sales_policy-sla` -> enterprise customer SLA and ticket priority rules.

## Important

The SQL only creates metadata and intent topology. Retrieval quality depends on successful document ingestion and embedding.

The older demo files in this folder, if present, are left for compatibility. Use the six files above for the smart terminal after-sales test scenario.
