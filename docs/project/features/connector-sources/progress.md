# 通用数据源连接器 — 进展与问题

更新日期：2026-12-16；负责人：待指定。

## 已完成

- M1 控制面：新增 `connector_*` 表迁移、AES-256-GCM 凭据加密、数据源 CRUD、测试连接、立即同步、暂停/启用、运行历史接口；后端按 `settings.integrations` 权限与 vendor/outlet 过滤。
- M1 调度与运行：POS 每 30 秒排队到期来源，处理租约恢复、去重与重试；runner 领取机制与 run 级回传令牌；来源变更/人工处理失败自动暂停并清除测试通过状态。
- M1 UI：Settings → Integrations 新增 Data sources 区，支持列表、新增/编辑向导、测试、启用/暂停、立即同步、查看运行、删除；密码永不回填。
- M1 Runner：独立 `connector-runner` 服务，含 `generic-portal` v1 适配器（HTTP 表单/JSON/HTML、CSRF 隐藏字段、页码分页、销售行项目、Playwright 浏览器策略）、SSRF 防护、心跳与失败上报。
- 凭据与令牌复用已有密钥：`CONNECTOR_SECRET_KEY` 未配置时从 `POS_API_WEBHOOK_ENCRYPTION_KEY`（或 `TOKEN_ENCRYPTION_KEY`）派生连接器专用子密钥；`CONNECTOR_RUNNER_TOKEN` 未配置时复用 `SHOPFRONT_INTEGRATION_TOKEN`，无需新增密钥。
- 部署方式：根 `docker-compose.yml` 增加 `connector-runner` 服务，随 POS 一起由 Dokploy 构建部署；容器内通过 `http://backend:8080` 调 POS API，runner 令牌复用 Compose 已传入的 `SHOPFRONT_INTEGRATION_TOKEN`；无需新建 Dokploy 服务或新密钥。
- M2a 映射与库存导入：Settings → Integrations 的 Products 面板列出暂存商品、条码/名称建议匹配、手工映射、按条码批量匹配、按来源名称创建 `NOT_ACTIVE` 商品；库存导入只应用最近完整快照中已映射且同一 outlet 的商品，支持手动与 `import_policy.inventory=AUTO` 自动应用，并记录 `connector_import_run` 历史；runner 每个数据集摘要新增 `complete`，达到 `maxPages` 仍未空页视为不完整。
- 验证：Java 定向测试 `ConnectorSecretCipherTest`、`ConnectorAdapterCatalogTest` 共 4 个测试通过；runner pytest 11/11 通过；一次性本地 PostgreSQL 18 临时库重复执行两份迁移与新增 SQL 冒烟通过；POS UI typecheck 通过，定向 ESLint 0 错误/1 条 effect 警告。
- 部署验证（2026-12-16）：Dokploy POS Compose 部署 `b8f74741` Done；`https://skr.orithos.com.au/api/public/version` 前后端运行 SHA 均为 `b8f74741`；`connector-runner` 容器 running (healthy)，日志显示每 5 秒向 `http://backend:8080/api/integrations/connectors/runner/claim` 请求并返回 HTTP 200。
- 部署中修复的两个发布阻断：镜像缺少 `libatomic1` 导致 Playwright 安装失败（`4085d03e`）；`LegacyApiWriteProtectionFilter` 把 `/api/integrations/**` 列为退役接口使 runner claim 返回 410（`b8f74741`）。
- 线上端到端验证（2026-12-16，运行 SHA `fd6be3ec8c3fb2d8eb3ca70414e76a50d6e37387`）：用公开演示门户创建临时来源；测试连接成功，启用后手动同步（run #2）与调度器自动排队的 SCHEDULED 同步（run #4）均 SUCCEEDED，`products` 摘要为 records=4、complete=true，暂存商品数为 4；两个临时来源随后均删除（来源数回到 0）。只写连接器配置与暂存，不涉及业务账本。

## 问题与下一步

| 问题 ID | 优先级 | 问题 / 证据 | 状态 | 负责人 | 下一步 / 关闭条件 |
|---|---|---|---|---|---|
| CONN-001 | P1 | 销售、商品价格/税与商品自动启用仍未入账：销售和价格/税只保存在暂存，自动导入仅支持 inventory | OPEN | 待指定 | 完成带完整性门禁和幂等键的销售/价格导入设计、实现与回归；未映射行保持待处理 |
| CONN-002 | P1 | 部署已完成：`b8f74741` 前后端运行 SHA 一致，`connector-runner` 容器 healthy，claim 持续 HTTP 200；详见部署 session | CLOSED | 集成 owner | 已用运行 SHA、容器健康与 claim 日志关闭；真实来源验收见 CONN-004 |
| CONN-003 | P1 | 只有 `generic-portal` v1；特殊站点结构需要新增适配器代码并随 runner 发布 | OPEN | 待指定 | 按真实来源逐个实现适配器与脱敏 fixture 回归，并在 UI manifest 中登记 |
| CONN-004 | P1 | 线上端到端已验证：公开演示门户临时来源完成测试连接、手动同步和 SCHEDULED 自动同步（各 4 条 products 暂存），临时来源已删除；见部署 session | CLOSED | 集成 owner | 已用运行 SHA、run 回执与暂存计数关闭；真实用户门店来源另见 CONN-006 |
| CONN-006 | P1 | 用户真实门店来源尚未配置：当前线上来源数为 0；没有可用的用户来源站点地址/账号，且现有环境中的 Shopfront 由既有 crawler 链路负责 | OPEN | 店主 | 提供首个门店来源的网站地址、账号和要同步的数据集后，在 Settings → Integrations 配置并完成测试连接 |
| CONN-005 | P2 | 暂存未定义原始 payload 保留期/清理任务 | OPEN | 待指定 | 实现保留期清理与账本保留策略分离，并在设计/验证中记录 |

## 验证闭环

当前关闭级别：仅本地 fixture/静态检查与临时库 SQL 冒烟。真实数据库服务层迁移、部署、真实来源抓取与业务账本导入均未执行，不能把本候选当成已上线能力。测试 session：[2026-12-16 connector sources foundation](../../../test-sessions/2026-12-16-connector-sources-foundation.md)。

## 迭代策略

先安全与数据边界（暂存、脱敏、只读、SSRF、租户隔离），再补 M2 映射/导入与完整快照门禁，最后按真实来源增加适配器与运营告警。每次涉及自动入账的改动都必须增加“部分/失败运行不删数据、不误改库存”的回归。
