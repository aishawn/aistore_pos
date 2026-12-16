# 通用数据源连接器 — 设计与实现

更新日期：2026-12-16。负责人：待指定。适用 source SHA：`1bd60263` 上的未提交工作树（尚未部署）。

## 业务与数据流

```
Settings → Integrations（POS UI）
   → POST/PUT /api/integrations/connectors/sources
   → connector_source + connector_credential（AES-256-GCM）
   → ConnectorScheduler 到期排队 connector_run（QUEUED）
   → connector-runner POST .../runner/claim（领取 run、来源配置、本次解密凭据、run 回传令牌）
   → runner 只读登录来源网站（HTTP 会话或 Playwright 浏览器）
   → POST .../runs/{id}/records 分批写入 connector_product / connector_inventory_observation / connector_sale(+line)
   → POST .../runs/{id}/finish 记录运行终态与各数据集计数
   → 手动映射/导入，或 import_policy.inventory=AUTO 时在 finish 内应用完整库存快照
   → connector_import_run 记录 matched/applied/unmatched/skipped；库存写入 product_inventory
```

事实源划分：POS 是配置、排期和运行记录的权威；来源网站是上游数据源；`connector_*` 表是暂存，不是业务账本。当前仅商品映射/创建（新建商品为 `NOT_ACTIVE`，不填价格/税/条码冲突数据）和完整库存快照导入会写业务表；销售和商品价格/税仍只暂存。

## 接口与边界

- 管理员接口（JWT + `settings.integrations`，后端按 vendor/outlet 过滤）：`/api/integrations/connectors/adapters`、`/sources` CRUD、`/sources/{id}/test|sync|pause|resume`、`/sources/{id}/runs`、`/runs/{runId}`。
- 映射与导入接口：`GET /sources/{id}/products`（q/mapped/limit/offset，返回建议匹配）、`PUT|DELETE /sources/{id}/products/{externalId}/mapping`、`POST .../products/{externalId}/create`、`POST .../products/match-barcodes`、`POST .../import/inventory`、`GET .../imports`。
- runner 接口（`X-Connector-Runner-Token`；claim 后另需 run 级 `X-Connector-Callback-Token` 和 `X-Connector-Vendor-Id`）：`/runner/claim`、`/runner/runs/{id}/heartbeat|records|finish`。claim 响应是唯一返回解密凭据的位置。
- 凭据只写不读：任何 GET 只返回 `credentialConfigured`。密码/凭据字段以独立字段提交，配置 JSON 若包含 password/secret/token/cookie 键会被拒绝。
- 连接变更（适配器、方式、站点 URL、config、凭据）会把来源重置为 `DRAFT`、清空测试通过时间并取消排队中的运行；启用要求一次成功的 TEST 运行。
- 同一来源同时最多一个 `QUEUED`/`RUNNING` 运行；定时到期时若已有活动运行则跳过本轮并推进下次时间。租约 180 秒，runner 每 30 秒心跳；过期租约由调度器重新排队，同一 run 最多 3 次领取。
- 瞬时失败可重试（最多 3 次，退避重新排队）；`AUTH_FAILED`、`ACTION_REQUIRED`、`SELECTOR_CHANGED`、`INVALID_CONFIG`、`INVALID_RECORD`、`CREDENTIAL_MISSING` 会使来源暂停并要求重新测试。

## 数据模型

迁移脚本 `pos-api/src/main/resources/db/migration_connector_sources.sql`（由 `ConnectorSchemaMigrator` 在各业务分片执行）：

- `connector_source`：vendor/outlet、名称、适配器 key/version、策略、base_url、非机密 config JSONB、数据集、间隔（15–10080 分钟）、状态、测试/下次/上次同步时间。
- `connector_source.import_policy`：按数据集的导入策略；当前 `inventory` 支持 `STAGE`（默认）/`AUTO`，其他数据集仅 `STAGE`。
- `connector_credential`：source_id 主键、GCM 密文、key_version、更新人/时间。
- `connector_run`：source_id、vendor/outlet、`run_trigger`、状态、attempt、可用时间、租约、回调令牌哈希、脱敏错误、摘要 JSONB。
- `connector_product`、`connector_inventory_observation`、`connector_sale`、`connector_sale_line`：按 `(source_id, external_id…)` 幂等 upsert，保留原始 payload 与 `fetched_at`；销售时间、库存观测时间先按来源原文存 `*_raw` 文本，不在暂存层推断时区。
- `connector_product_link`：来源商品↔Orithos 商品确认映射，由管理员映射或创建商品时写入；同一来源内一个商品只能被一个来源商品映射。
- `connector_import_run`：一次数据集导入的历史（source_run_id、matched/applied/unmatched/skipped、时间、操作人）。

所有暂存写入均携带运行 id 与来源 id；空/不完整运行不会删除暂存行或业务数据。记录批量上限 500 条。

映射与导入规则：来源商品可按条码/名称建议匹配到本 outlet 的原生商品，可手工映射，或按来源名称创建新的 `NOT_ACTIVE` 商品（不推断价格、税）。同一来源内一个原生商品只能映射一个来源商品。库存导入只取最近一个 `SUCCEEDED/PARTIAL` 且 `summary.inventory.complete=true` 的运行；只更新已映射且属于来源 outlet 的商品；同一商品对应多个来源 outlet 标识时整组跳过；未映射/失效商品计入 unmatched，不删除或清零任何库存。auto 模式在 `finish` 事务内执行，重复 finish 通过已完成的 import 记录去重。

## 代码与适配器

- POS 控制面：`pos-api/src/main/java/com/orithos/modules/integration/connector/`（`ConnectorService`、`ConnectorController`、`ConnectorRunnerController`、`ConnectorScheduler`、`ConnectorTenantExecutor`、`ConnectorSecretCipher`、`ConnectorAdapterCatalog`）。
- 适配器清单：`pos-api/src/main/resources/connector/adapters.json`，当前只有 `generic-portal` v1，支持 `http-session` 与 `browser-session`，数据集 products/inventory/sales（sales 支持 JSON 嵌套行项目）。
- 凭据加密优先使用 `CONNECTOR_SECRET_KEY`（base64 的 32 字节）；未设置时复用已有 `POS_API_WEBHOOK_ENCRYPTION_KEY`、`TOKEN_ENCRYPTION_KEY` 或 `SHOPFRONT_INTEGRATION_TOKEN`，并通过带用途前缀的 SHA-256 派生连接器专用子密钥，不直接复用根密钥。runner 服务令牌优先 `CONNECTOR_RUNNER_TOKEN`，未设置时复用 `SHOPFRONT_INTEGRATION_TOKEN`。调度开关/周期为 `CONNECTOR_SCHEDULER_ENABLED`、`CONNECTOR_SCHEDULER_DELAY_MS`、`CONNECTOR_SCHEDULER_INITIAL_DELAY_MS`。
- 部署：根 `docker-compose.yml` 内置 `connector-runner` 服务，随 POS 由 Dokploy 构建；runner 在 Compose 网络内调用 `http://backend:8080`，并复用已传入的 `SHOPFRONT_INTEGRATION_TOKEN`。`LegacyApiWriteProtectionFilter` 对 `/api/integrations/connectors/**` 放行，但管理接口仍要求 JWT + `settings.integrations`，runner 接口仍校验服务令牌与 run 令牌。
- UI：`pos-ui/src/components/ConnectorSourcesPanel.tsx`，嵌入 `pos-ui/app/settings/integrations/page.tsx`；表单由适配器 manifest 的 configFields/credentialFields 生成。
- Runner：`connector-runner/`（Python 3.13，FastAPI + httpx + BeautifulSoup + Playwright）。严格 https、DNS 解析后拒绝私网/回环/链路本地/保留地址并检查重定向；浏览器请求逐请求校验；只读、不落盘凭据/cookie、不绕过验证码或二次验证。每个数据集在摘要中报告 `complete`：单页或遇到空页为 true，达到 `maxPages` 仍未到空页为 false。

## 异常与兼容

- 分片：控制面迁移在所有业务分片执行；调度与 runner claim 通过 `ConnectorTenantExecutor` 逐 vendor 切换租户数据源；回调按请求携带的 vendorId 路由。未启用分片时直接使用单数据源。
- 依赖：迁移沿用 `CommandLineRunner` + `ResourceDatabasePopulator`；不依赖 Odoo，不改动现有 Shopfront 同步接口与表。
- 运行失败：runner 无法回调 POS 时由租约过期恢复；重复回传记录按唯一键幂等。测试失败、需要人工处理的失败会把来源暂停，避免反复无效登录。
- 已知边界：销售不导入原生账本；商品价格/税不自动写入；HTML 表单若依赖复杂 JavaScript/多步验证码/多因素认证，通用适配器不支持；每页/字段映射依赖管理员提供的路径或选择器，站点改版会报 `SELECTOR_CHANGED` 或空结果并由运行历史暴露。新增/歧义商品不会自动创建，必须先由管理员确认映射或创建。
