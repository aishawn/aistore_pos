# 销量预测与补货：进展与问题

更新日期：2027-01-01。负责人待分配，优先级 P0 为发布/数据安全阻断，P1 为功能质量，P2 为效果增强。

## 已完成

只读销售/库存采集、每日快照、Python 多候选模型、逐商品选模、滚动/分群回测、风险与建议、紧急风险筛选均有实现。只读快照与模拟成本不能作为真实缺货或经营收益。

验证范围：已实现（主分支基线）；E-RO / E-URGENT 有旧 runtime 线上只读验证；E-FC730 为研究回测，生产模型质量与自动采购准入未通过。

2027-01-01 POS AI 补货交接审批、供应商交期缺口工作台与每日行动项（POS 源码 `ac58bcd0`，AI-services 无变更；未在真实业务数据上启用）：

- POS 新增管理员 + `stock.replenishment` 的 `POST /api/ai/retail/replenishment/handoff/{recommendationId}/approve`：仅显式批准平台建议状态并重新读取预览，不创建订单；`GET .../handoff/{recommendationId}` 的 `READY` 预览带规范化 `previewSha256`；旧 `POST /replenishment/drafts` 仍为 409。
- `POST /api/replenishment/approvals` 新增 `origin=AI_V2` 分支（`ReplenishmentHandoffApprovalService`，需 `app.ai.retail.handoff-approval-enabled=true`，默认 false → 40900）：服务端重取 handoff，`APPROVAL_REQUIRED` 时显式批准再重取，只接受 `READY`、`execution_owner=pos-api`、`requires_pos_approval=true`、`transmitted=false`；校验规范化摘要与请求 `previewSha256` 一致（变更需重新审阅）、单一已映射供应商、仅整件建议数量且不得改量/混供应商/未映射行、`REORDER` 行；同事务经 `OrderService` 创建 `OPEN` 未发送原生草稿 RFQ 并写 `ai_replenishment_approval` 审计（新增 `origin`、`recommendation_id`、`handoff_sha256`，新迁移 `db/migration_ai_replenishment_handoff.sql` 与部分唯一索引）；同 Idempotency-Key 同内容重放原单、不同内容拒绝、同一 handoff 第二 key 返回已有 AI 草稿避免重复；不发送/确认采购单、不收货、不写成本或供应商条款。V1 POS 审批保持 `POS_V1` 兼容。
- 只读 `GET /api/replenishment/lead-time-backlog?limit=` 代理 AI `GET /v1/data/lead-time-backlog`（默认 50、最大 200），在当前租户/门店把平台供应商映射到原生 POS 供应商并附 `POS_MAPPING_UNAVAILABLE` 警告，返回受控 `DISABLED`/`UNAVAILABLE`；不修改交期。
- POS UI `/stock/replenishment` 顶部新增只读供应商交期缺口面板（链接现有 `/suppliers/{id}/edit`）与 AI V2 补货面板：`APPROVAL_REQUIRED`→显式批准→`READY`→审阅草稿对话框（可取消行、不可改量）→创建草稿 RFQ 并显示草稿名/链接及“未发送”提示；不可执行/缺映射/门禁未达只显示原因且无写操作。`ManagerDailyBriefPanel` 内嵌 `DailyBriefActionItems`：最多 5 条确定性只读行动项（待处理 AI 补货→补货页、待处理 AI 定价→价格建议页、未确认交期供应商→补货页、低于成本/亏损利润泄漏→利润泄漏页），单源失败/为空仅隐藏该行；无新页面、无新聊天入口、无额外 LLM 调用。
- 本地验证：POS 定向 Maven 6 个测试类 53 tests，0 failures/errors/skips（Temurin 21；新 `ReplenishmentHandoffApprovalServiceTest` 10 tests，覆盖仅从已预览批准 handoff 建草稿、摘要变更拒绝、自动批准后重取预览、未映射行、非整件、改量、同 key 重放/不同内容拒绝、第二 key 复用已有草稿、flag 关闭）；UI `tsc --noEmit` exit 0，`replenishment-handoff` 单测 7 passed，聚焦 ESLint 无新增问题（页面 5 条既有 hook warning 保留），`git diff --check` 通过。扩展回归因并发无关改动 `modules/insights/anomaly` 的 `AnomalyService.java` 编译失败未执行到测试，不计入通过；未跑完整 `mvn clean verify`、UI build/浏览器验收或任何真实写入。
- 部署与边界：`ac58bcd0`、`11986a08` 已推送。Dokploy 对 `ac58bcd0` 的部署 `Error`：Docker 完整后端 `mvn -B clean verify` 跑完 2,424 tests（1 failure / 0 errors / 4 skipped），唯一失败为 `ApiDocumentationTest` 要求为新 `ReplenishmentLeadTimeBacklogController` 登记 curated API documentation tag；该构建中新增 handoff 审批 10 tests 与既有审批 3 tests 通过。`11986a08` 补登记该 tag 后其自身部署仍报 `Error`（截取日志未含最终失败行；该提交树仍缺并发会话的 `AnalyticsController` tag）。最终 `ff661c2b`（并发会话的 analytics tag 修复，位于 `11986a08` 之上）部署 `Done`（约 6 分钟）；线上只读 `/api/public/version` 在 app/ai/sca 返回前端+后端 `ff661c2bcd5547f3164303d430daf6c96fae237f`（skr/demo 返回同一前端 commit、`backend: null`）。部署成功只证明构建/部署与运行身份，未做认证浏览器流程、线上迁移、flag 启用、`READY` handoff、操作员验收或任何写入。生产 flag 默认关闭、三店仍 `forecast=ADVISORY` / `replenishment=SHADOW/BLOCKED`，已确认交期覆盖仍为 0；没有真实建议批准、草稿/采购单/库存/成本/供应商写入或模型晋升。下一步仍由 owner 用真实证据确认 `MANUAL_CONFIRMED` 交期，并在批准的测试环境做认证端到端验收后再考虑启用。详见[POS AI 交接审批 session](../../../../test-sessions/2027-01-01-pos-ai-replenishment-handoff-approval.md)。

2026-12-31 JSONL 导出回放与本地 SCA 真实数据迁移链演练（AI-services 源码 `fdf7b40091c2ab3f6f79c4d971218f80ccc16cfa`，POS 仅文档）：

- `orithos_export` 新增 `_dataset_path`/`_load` 的 `.jsonl` 回退（`.json` 仍优先），逐行解析对象；PostgreSQL 只读校准导出把大表 `inventory_history` 流写为 JSONL，因此无需离线转换即可经普通连接器回放。该路径仅用于本地只读校准/回放，不改变数据契约、补货策略、模型、门禁或持久化建议。
- 本地验证：定向导出测试 6 passed；用一次性本地 PostgreSQL 18.7.0 运行完整离线 `pytest tests eval/test_report_manifest.py -q` → 223 passed（26.87s）；compileall 与 `git diff --check` 通过。提交 `fdf7b40` 已推送（`c9c4b39..fdf7b40`）；Dokploy `orithos`/`production`/`ai-services` 部署 `oX9WypUoAAh3H9NmXxdvC` 对精确提交 Done，外部 `/healthz` HTTP 200 UP。未核验租户 runtime-SHA，线上仍使用 SQLite。
- 真实只读 SCA 导出本地演练：连接器 health OK（products 5,346 / sales 93,636 / sale_items 124,113 / inventory_history 501,808 / trading_closures 0）；普通本地 `RetailPlatform.sync`（显式 datasets）生成 615,677 行 / 26 表 / 176,730,112 字节 SQLite。随后在一次性本地 PostgreSQL 18.7.0（端口 55433）上完成 `BACKUP_VERIFIED` → `RESTORE_VERIFIED` → 两次 `COPIED_AND_VERIFIED` → 两次 `VERIFIED_MATCH`，0 mismatch，总耗时 208.43s。脱敏报告在 ignored `orithos-ai-services-v2/.local/rehearsal-sca-chain-report.json`。
- 边界：这是本地真实数据工程演练，不是生产 PostgreSQL 切换/回滚、线上数据卷备份、RLS/租户隔离证明、预测认证、运营接受、POS 草稿/审批/采购/收据或业务写入；三店仍 `forecast=ADVISORY`、`replenishment=SHADOW/BLOCKED`。详见[本地导出回放与迁移链演练 session](../../../../test-sessions/2026-12-31-retail-platform-jsonl-replay-and-rehearsal.md)。

2026-12-31 POS 只读预览已批准补货交接（POS 源码 `29bec20a`，POS 消费现有 AI 交接合同、无 AI 代码变更）：

- POS 新增 `GET /api/ai/retail/replenishment/handoff/{recommendationId}`，要求管理员与 `stock.replenishment` 权限。经 `RetailShadowClient` 读取 AI `replenishment_draft_handoff_v1`，`RetailShadowMapper` 校验 schema、租户/门店范围、`readiness_mode=EXECUTABLE`、`execution_owner=pos-api`、`requires_pos_approval=true`、`transmitted=false`、`line_count` 及正数 SKU/件数；不符合的 payload 变为受控 `UNAVAILABLE`。`RetailShadowService` 将 404 映射为 `NOT_FOUND`、`APPROVAL_REQUIRED` 映射为未批准、非 `EXECUTABLE` 的 409 映射为 `NOT_EXECUTABLE`、无草稿合格行映射为 `NO_DRAFTABLE_LINES`，并通过 `posLookup` 仅在当前 outlet/tenant 内解析 POS 商品和供应商 id；缺映射时返回显式 `UNMAPPED_PRODUCT_LINES`/`UNMAPPED_SUPPLIER_LINES` 或 `POS_MAPPING_UNAVAILABLE` 警告，不猜测 id。
- 本地验证：POS 定向 `mvn -B "-Dtest=RetailShadowServiceTest,RetailShadowControllerAccessTest,RetailShadowMapperTest,RetailShadowClientTest" test` → 33 tests, 0 failures/errors/skips（Temurin 21）；`git diff --check` 通过。覆盖客户端路径/令牌/租户头、READY 映射与 POS id 解析、未映射告警、跨租户 payload 拒绝、APPROVAL_REQUIRED/NOT_EXECUTABLE/NO_DRAFTABLE_LINES/NOT_FOUND/UNAVAILABLE 状态、非管理员拒绝和管理员委托。未在本地运行完整 `mvn clean verify`，也未执行认证线上 READY 端到端调用。
- 部署与只读线上：`29bec20ab01dfa1d9a248bd0355fab4bd2d66882` 已推送 `origin/main`（`bdf1ac9b..29bec20a`）；Dokploy `orithos`/`production`/POS 对该精确提交 Done；SKR/SCA/Demo `/api/public/version` 前后端均为 `29bec20ab01dfa1d9a248bd0355fab4bd2d66882`，外部 `/healthz` HTTP 200 UP。未认证探测 `/api/ai/retail/replenishment/handoff/probe-not-found` 三店均 401，符合受保护 API 预期；这不能证明认证 preview 成功。
- 边界与下一步：这是只读预览和 POS 原生 id 解析，不审批、不建草稿、不写采购单/库存/供应商，也没有 UI 或认证线上 READY 实测；原 `POST /replenishment/drafts` 仍为 409。所有门店仍 `forecast=ADVISORY`、`replenishment=SHADOW/BLOCKED`；下一步需在 POS 原生工作流内以显式操作员批准、审计与幂等实现独立写入切片，并待 AI gate 放开后做真实 READY 映射核对。详见[POS 交接预览 session](../../../../test-sessions/2026-12-31-retail-platform-pos-handoff-preview.md)。

2026-12-31 POS 原生 V1 补货回退路径只读演练（POS 源码 `032ce96f`，无代码/AI 变更）：

- 认证只读 `GET /api/replenishment/plan?coverageDays=21` 在 SKR/SCA 均返回 HTTP 200、`READ_ONLY_PREVIEW`：SKR 667 商品（250 READY / 417 REVIEW_DATA，建议 250 SKU / 6,126 件），SCA 644 商品（383 READY / 261 REVIEW_DATA，建议 383 SKU / 10,714 件）；`mode=exceptions` 计数一致，`GET /api/public/version` 前后端均为 `032ce96f`。
- 两店 `draftEnabled=false`：SKR 因 8 个无效库存快照，SCA 因环境禁用 Draft RFQ；交期仍为 DERIVED/UNKNOWN，`forecast.enabled=true`、`modelVersion=8`。这说明 V1 原生读取路径仍可作为回退，但不是 AI-services 停用、数据回滚/切换、租户 runtime-SHA、UI 验收或业务写入验收；未调用 Demo，也未执行草稿/审批/采购/库存写入。详见[回退只读演练 session](../../../../test-sessions/2026-12-31-pos-v1-replenishment-fallback-drill.md)。

2026-12-31 retail-platform 实现版本清单（AI-services 源码 `c9c4b39`，POS 仅文档）：

- 在 `retail_platform/decision_versions.py` 新增 `VERSION_MANIFEST_SCHEMA="retail_version_manifest_v1"` 与 `build_retail_version_manifest()`；`RetailPlatform.version_manifest()` 通过认证 `GET /v1/version-manifest` 返回确定性排序的 `components`（数据契约、决策元数据 schema、预测引擎、输入指纹算法、补货策略版本）、`segment_models` 和两条边界说明。该接口不读取租户/门店数据，不改变数量、门禁、策略、选模或持久化建议内容；它是实现版本清单，不是训练/校准模型注册表、数据血缘、激活记录、质量证明或运营允许。未认证请求为 401。
- 本地验证：定向 `tests/retail_platform/test_version_manifest.py` + `test_api.py` 8 passed；未设置 PostgreSQL 测试 URL 时完整离线 `python -m pytest tests eval/test_report_manifest.py -q` 206 passed / 15 skipped；compileall 与 `git diff --check` 通过。测试覆盖组件/模型/说明确定性排序、契约版本值、401/200 认证。该切片未单独运行 PostgreSQL 仓储测试。
- 部署与只读线上：推送 `c9c4b39d5d39c332f9e0d21999e19991aa5e5071`（`5add09b..c9c4b39`）；Dokploy `orithos`/`production`/`ai-services` 部署 `VjYUtrOlEPIYRCjZAxZoQ` 对精确提交标题 Done（记录 `commit=null`），`https://ai.orithos.com.au/healthz` HTTP 200 UP。认证只读 `GET /v1/retail/version-manifest`（服务令牌、`X-Orithos-Tenant: skr`、`X-Orithos-Store: main`）HTTP 200（826 字节），五个组件、模型 `best_selling=seasonal_naive_ew_v1`/`intermittent=recency_weighted_mean_v1`/`ordinary=two_stage_occurrence_v1` 和两条边界说明与源码一致；未认证 HTTP 401。原始响应位于 ignored `.local/live-version-manifest-20261231.json`。该接口不返回租户数据，只做一次认证调用；无持久化或业务写入。
- 边界：清单来自编译期常量，不证明各店 gate、模型质量或实际后端；无历史版本表、无租户 runtime-SHA、无模型制品/训练血缘/晋升证据。线上仍为 SQLite，三店仍 `forecast=ADVISORY`、`replenishment=SHADOW/BLOCKED`；无交期确认、预测认证、POS 审批/草稿/采购/收据、运营接受、模型晋升或业务写入。详见[实现版本清单 session](../../../../test-sessions/2026-12-31-retail-platform-version-manifest.md)。

2026-12-31 retail-platform 补货决策版本与输入指纹（AI-services 源码 `5add09b`，POS 仅文档）：

- 新增 `retail_platform/decision_versions.py` 与 `build_replenishment_decision_versions(...)`，对范围、`as_of`、覆盖/预测窗口、策略版本、`SEGMENT_MODELS`、预测/补货配置和按 SKU 排序的补货输入（去除易变 `now`）做规范 JSON 的 SHA-256，输出 `replenishment_decision_versions_v1`、`retail-data.v1`、`retail_platform.forecast_engine/v1`、`canonical_v2`、`sha256:<digest>`、指纹算法和分群模型。`RetailPlatform.replenishment_plan(...)` 把它放入计划结果和新建议 payload，`replenishment_draft_handoff(...)` 从已存 payload 读取；旧建议的 `versions` 为 `null`，不回填。数量、readiness、门禁、策略和选模未改。
- 本地验证：定向 `tests/retail_platform/test_canonical_replenishment.py` + `test_end_to_end.py` 13 passed；未设置 PostgreSQL 测试 URL 时完整离线 `python -m pytest tests eval/test_report_manifest.py -q` 204 passed / 15 skipped；compileall 与 `git diff --check` 通过。测试覆盖摘要确定性、输入/策略变化导致摘要变化及计划、持久化建议、handoff 的版本传递。
- 部署与只读线上：推送 `5add09ba5dd4c5911a64f4f7247e2005d63a8f7d`（`aa189d6..5add09b`）；Dokploy `orithos`/`production`/`ai-services` 部署 `2rMtUnh5o07EeaBYpX2rW` 对精确提交标题 Done（记录 `commit=null`），`https://ai.orithos.com.au/healthz` HTTP 200 UP。认证只读 `POST /v1/retail/replenishment/recommend`（`store_id=main`、`coverage_days=21`、`persist=false`）对 SKR/SCA 均 HTTP 200，均含 `schema_version=replenishment_decision_versions_v1`、`policy_version=canonical_v2`；SKR 251 行、摘要 `21634fe6…`，SCA 222 行、摘要 `15f888aa…`。证据在 ignored `.local/live-recommend-version-{skr,sca}.json`。未请求持久化或业务写入。
- 边界：这是审计/重放指纹，不是模型注册表、训练/校准血缘、质量门禁或晋升证明；`model_version` 仅标识引擎代码线，摘要变化不代表质量变化。现有历史建议没有版本，不回填。线上仍为 SQLite；SKR/SCA 只读计算已验证，Demo 未单独调用；三店仍 `forecast=ADVISORY`、`replenishment=SHADOW/BLOCKED`，无交期确认、预测认证、POS 草稿/审批/采购/收据、运营接受、模型晋升或业务写入。详见[决策版本 session](../../../../test-sessions/2026-12-31-retail-platform-decision-versions.md)。

2026-12-31 retail-platform 经验证的 SQLite 恢复（AI-services 源码 `aa189d6`，POS 仅文档）：

- 在 `retail_platform/store/migrate_sqlite_to_postgres.py` 增加 `restore_sqlite_backup(backup_path, target_path)` 与 CLI `--restore-to PATH`（与 `--backup-to`/`--preflight`/`--verify` 互斥、无需目标 URL）：备份库只读打开并校验完整性、`user_version=1`、表列集合、行数与顺序无关 SHA-256 摘要；拒绝同路径或任何已存在目标；通过 SQLite backup API 以独占新建文件恢复，随后只读重开并要求与源备份快照完全一致，成功返回 `RESTORE_VERIFIED`、`source_integrity_check=ok`、`target_integrity_check=ok` 与逐表 `digest_match`。失败只删除本次新建目标并抛脱敏 `MigrationError`；它是恢复到新路径的原语，不是原地恢复、线上数据卷替换、轮换或切库。
- 本地验证：一次性 PostgreSQL 17.11（`127.0.0.1:55432`）仓储测试 25 passed（新增 4 个恢复测试）；同一环境完整离线 `python -m pytest tests eval/test_report_manifest.py -q` 203 passed / 15 skipped；compileall 与 `git diff --check` 通过。测试覆盖备份后源库被修改/删除仍能恢复原状态、恢复副本可作为真实 PostgreSQL 迁移源并通过 `VERIFIED_MATCH`、拒绝已有/同路径且不改写已有字节、无目标 URL 的 CLI 成功/失败退出码。
- 已推送 `aa189d6`；Dokploy `orithos`/`production`/`ai-services` 部署 `InHMU3eWxU-c4RE_XlFX6` 对精确提交标题 Done（记录 `commit=null`），`https://ai.orithos.com.au/healthz` HTTP 200 UP。部署环境未改动，线上仍为 SQLite；没有线上数据卷备份/恢复，没有原地恢复、切换、回滚、轮换、加密、异地保存、生产 PostgreSQL、RLS、按租户分库、连接池或真实数据复制/对账演练；本地测试仅证明一次性测试库上的新路径恢复原语。仍无交期确认、预测认证、POS 审批/草稿/采购/收据、运营接受、模型晋升或业务写入；三店保持 `forecast=ADVISORY`、`replenishment=SHADOW/BLOCKED`。详见[经验证 SQLite 恢复 session](../../../../test-sessions/2026-12-31-retail-platform-verified-sqlite-restore.md)。

2026-12-31 retail-platform 经验证的 SQLite 备份（AI-services 源码 `70c09a4`，POS 仅文档）：

- 在 `retail_platform/store/migrate_sqlite_to_postgres.py` 增加 `backup_sqlite_database(source_path, backup_path)` 与 CLI `--backup-to PATH`（与 `--preflight`/`--verify` 互斥，无需目标 URL）：源库只读，源快照校验完整性、`user_version=1`、表列集合、行数与顺序无关 SHA-256 摘要；拒绝与源同路径或覆盖已有文件；通过 SQLite backup API 新建备份后只读重开，要求与源快照完全一致，成功返回 `BACKUP_VERIFIED`、`source_integrity_check=ok`、`backup_integrity_check=ok` 与逐表 `digest_match`。失败仅删除本次新建的不完整备份并抛脱敏 `MigrationError`；它不恢复、不轮换、不切库。
- 本地验证：一次性 PostgreSQL 17.11（`127.0.0.1:55432`）定向仓储测试 21 passed（新增 5 个备份测试）；同一环境完整离线 `python -m pytest tests eval/test_report_manifest.py -q` 214 passed；`python -m compileall -q retail_platform eval` 与 `git diff --check` 通过。测试覆盖备份可作为 `--source` 完成实际复制与复制后对账、拒绝已有路径且不改写其字节、拒绝同路径、损坏源不生成备份、无目标 URL 的 CLI 成功/失败退出码。
- 已推送 `70c09a4`；Dokploy `orithos`/`production`/`ai-services` 部署 `e3cnPLKrSi2hKr51Zf1sy` 对精确提交标题 Done（记录 `commit=null`），`https://ai.orithos.com.au/healthz` HTTP 200 UP。部署环境未改动，此前只读检查确认未设置 `RETAIL_PLATFORM_DATABASE_URL`，线上继续使用 SQLite；没有对真实数据卷执行备份，没有恢复/切换/回滚、备份轮换、加密、异地保存、生产 PostgreSQL 或业务写入。详见[经验证 SQLite 备份 session](../../../../test-sessions/2026-12-31-retail-platform-verified-sqlite-backup.md)。

2026-12-31 retail-platform SQLite→PostgreSQL 迁移后对账校验（AI-services 源码 `e94015b`，POS 仅文档）：

- 在 `retail_platform/store/migrate_sqlite_to_postgres.py` 增加只读 `verify_sqlite_to_postgres(source_path, database_url)` 与 CLI `--verify`（与 `--preflight` 互斥）：独立重读 SQLite 完整性/版本/表列/行数与摘要，PostgreSQL 端以 `REPEATABLE READ READ ONLY` 事实读快照比较表列集合、逐表行数和顺序无关 SHA-256 行摘要；一致返回 `VERIFIED_MATCH`，行数/摘要差异返回 `VERIFIED_MISMATCH` 且 CLI 退出 1，表列缺失或连接失败返回脱敏 `MigrationError`。该命令不复制或修复数据，不停止 worker，不切换后端。
- 本地验证：一次性 PostgreSQL 17.11（`127.0.0.1:55432`）仓储测试 16 passed；完整离线 `python -m pytest tests eval/test_report_manifest.py -q` 209 passed；compileall 与 `git diff --check` 通过。新增 4 个测试覆盖复制后一致、目标行被篡改（行数一致但摘要不一致）、未初始化目标和 CLI 0/1 退出码。
- 已推送 `e94015b`；Dokploy `orithos`/`production`/`ai-services` 部署 `E53TThYC7Hvg7nT4SmXN8` 对精确提交标题 Done（记录 `commit=null`），`https://ai.orithos.com.au/healthz` HTTP 200 UP。部署环境仍未设置 `RETAIL_PLATFORM_DATABASE_URL`，继续使用 SQLite；没有生产 PostgreSQL、真实数据复制/对账演练、切换/回滚演练或业务写入。详见[迁移后对账 session](../../../../test-sessions/2026-12-31-retail-platform-migration-postcopy-verify.md)。

2026-12-31 retail-platform SQLite→PostgreSQL 迁移前源库完整性预检（AI-services 源码 `440e754`，POS 仅文档）：

- 在 `retail_platform/store/migrate_sqlite_to_postgres.py` 增加只读 `preflight_sqlite_migration(source_path)` 和 CLI `--preflight`：对源 SQLite 执行 `PRAGMA integrity_check`、校验 `user_version=1` 并统计各表行数，不要求目标 URL、不改写任何行；损坏或不可读的源库统一映射为脱敏 `MigrationError`。真正复制前也会再次执行同一完整性检查，复制报告新增 `source_integrity_check=ok`；原有停写、空目标、单事务、行数与 SHA-256 摘要校验和回滚语义不变。
- 本地验证：离线预检定向 3 passed；一次性 PostgreSQL 17.11（`127.0.0.1:55432`）仓库测试 12 passed；完整离线 `python -m pytest tests eval/test_report_manifest.py -q` 205 passed；`python -m compileall -q retail_platform eval` 与 `git diff --check` 通过。
- 已推送 `440e754`；Dokploy `orithos`/`production`/`ai-services` 部署 `tX4Ah1_fHnDfrUflMRE0h` 对精确提交标题 Done（记录 `commit=null`），`https://ai.orithos.com.au/healthz` HTTP 200 UP。部署环境仍未设置 `RETAIL_PLATFORM_DATABASE_URL`，继续使用 SQLite；没有生产 PostgreSQL、迁移/切换/回滚演练、真实数据复制对账或业务写入。详见[迁移预检 session](../../../../test-sessions/2026-12-31-retail-platform-migration-preflight.md)。

2026-12-31 retail-platform 经验证的 SQLite → PostgreSQL 数据迁移工具（AI-services 源码 `eee4d52aa8c0e68a5553ae2917bbcce69b83106b`，POS 仅文档）：

- 新增 `retail_platform/store/migrate_sqlite_to_postgres.py` 的 `migrate_sqlite_to_postgres(...)`、`MigrationError` 与 CLI：源 SQLite 只读打开并要求 `user_version=1`，通过 `Repository(database_url=...)` 初始化目标 schema，拒绝任何非空的目标业务表，要求源/目标列一致，源表 `EXCLUSIVE` 锁，单事务分批复制除 `schema_meta` 外的全部表，校验每表行数和不依赖顺序的 SHA-256 行摘要，失败回滚并返回 `COPIED_AND_VERIFIED`；错误信息不包含数据库 URL。该工具要求停写并先备份，不是运行时自动切换或回退。
- 本地一次性 PostgreSQL 17.11（`127.0.0.1:55432`）验证：定向 `python -m pytest tests/retail_platform/test_repository_postgres.py -q` 9 passed；完整离线 `python -m pytest tests eval/test_report_manifest.py -q` 202 passed；`python -m compileall -q retail_platform tests` 与 `git diff --check` 通过。新增 4 个迁移测试覆盖成功复制与摘要校验、非空目标拒绝、旧 schema 版本拒绝、CLI/环境错误脱敏。
- 部署与只读线上：AI-services 已推送 `eee4d52`；Dokploy `orithos`/`production`/`ai-services` 部署 `qVhCZyzLL1mMqswJIuMJ_` 对精确提交标题 Done（记录 `commit=null`），`https://ai.orithos.com.au/healthz` HTTP 200 `{"status":"UP","service":"ai-gateway"}`。部署环境键名只读核对 `hasPlatformDatabaseUrl=false`，实际继续使用 SQLite；未配置生产 PostgreSQL、未运行迁移、未切换或回退，也没有公共 HTTP 路由可核验该 CLI。仍缺 RLS、按租户分库、连接池、备份/恢复演练、真实数据复制对账演练、后端选择证据与切换/回滚 runbook。本轮无业务写入。详见[PostgreSQL 迁移 session](../../../../test-sessions/2026-12-31-retail-platform-postgres-migration.md)。

2026-12-31 retail-platform 可选 PostgreSQL 持久化后端（AI-services 源码 `0cadd7215a67be985e46de835891562755adaf63`，POS 仅文档）：

- `retail_platform/store/repository.py` 的 `Repository` 支持可选 `database_url`；API 由 `RETAIL_PLATFORM_DATABASE_URL` 选择 PostgreSQL，未设置时仍用 `RETAIL_PLATFORM_DB_PATH` 的 SQLite 默认值；Compose 透传该可选变量。PostgreSQL 使用兼容 DDL、`information_schema`/`schema_meta` 迁移、共享连接锁与 SQLSTATE 23 完整性错误映射；SQLite 的 `PRAGMA user_version` 与启动补列逻辑保留。README/DESIGN 明确该后端为可选，尚未生产切换。
- 本地验证使用一次性 PostgreSQL 17.11（`127.0.0.1:55432`，独立测试数据库与每次运行独立 schema），定向仓储测试 5 passed；设置 `RETAIL_PLATFORM_TEST_POSTGRES_URL` 时完整离线 `python -m pytest tests eval/test_report_manifest.py -q` 为 198 passed，未设置时为 193 passed / 5 skipped；compileall 与 `git diff --check` 通过。测试覆盖租户/门店隔离、冲突回滚连接复用、建议/API 客户端/worker 报告读写、90 日统计、幂等晋升快照、重开持久化、并发读及历史负库存迁移。
- 部署与边界：AI-services 已推送 `0cadd72`；Dokploy `orithos`/`production`/`ai-services` 部署 `QXJnM9rHK6tE2knIZS0NW` 对精确提交标题 Done（记录 `commit=null`），`https://ai.orithos.com.au/healthz` HTTP 200 `{"status":"UP","service":"ai-gateway"}`。部署栈仍未设置 URL，实际继续使用 SQLite；没有生产 PostgreSQL 实例、数据迁移、备份/恢复演练、RLS 或按租户分库，也未核验租户/worker 选用的后端或 runtime-SHA。本轮无模型/策略/供应商交期/草稿/采购/收据或业务写入。详见[PostgreSQL 后端 session](../../../../test-sessions/2026-12-31-retail-platform-postgresql-repository.md)。

2026-12-31 POS → AI 供应商交期来源透传（SKR / SCA / Demo；POS 源码 `a74880b961d0e7b9067ec914d5c8a2fb32f8033e`，AI-services 源码 `954bf6e4751a54687af83e23b7890b5e616db375`）：

- POS `ShopfrontIntegrationController` 的 native-data 商品导出在既有 outlet-scoped `supplier` join 中输出 `lead_time_days` 与 `lead_time_source`；AI `retail_platform/connectors/orithos_export.py` 保留显式来源，兼容无来源的旧行，但显式 `UNKNOWN`/null 不回退到默认或 PO 推导。只改两侧只读边界，不改变规范策略、确认规则或业务写入路径；仍然只有正值且来源为 `MANUAL`/`MANUAL_CONFIRMED` 才算已确认交期。
- 本地验证：POS `mvn -q -Dtest=ShopfrontIntegrationControllerTest test` → 95 tests, 0 failures（Temurin 21）；AI 定向 `pytest tests/retail_platform/test_orithos_export.py tests/retail_platform/test_mapping.py -q` → 10 passed；完整离线 `python -m pytest tests eval/test_report_manifest.py -q` → 193 passed；AI compileall 与两侧 `git diff --check` 通过。fixture 覆盖人工来源覆盖 PO 派生样本、显式 unknown/null 不回落。
- 部署与只读线上：Dokploy AI 精确提交部署 `7l6lqa_Q_zkIMGg9BhCIA` Done（记录 `commit=null`，标题对应 `954bf6e`），POS `a74880b9` 部署 Done；demo/skr/sca `/api/public/version` 前后端均为 `a74880b961d0e7b9067ec914d5c8a2fb32f8033e`（built `2026-12-31T08:45:46Z`）；外部 `/healthz` HTTP 200 UP。只读 native-data 前三页：SKR 1,500 商品中 1,607 个供应商关联全部含两个字段，`DERIVED_PO_DUE_DATE` 860 行（正值）、null/null 747 行、`MANUAL`/`MANUAL_CONFIRMED` 0；SCA 1,500 商品中 357 个关联全部含两个字段，derived 8、null/null 349、manual 0。脱敏证据 `orithopos-master/.local/provenance-live-20261231.json`。
- 边界与下一步：这只是只读边界透传和 POS 导出现场证据，不是交期确认。三店 confirmed 覆盖仍为 0，readiness 仍 `forecast=ADVISORY`、`replenishment=SHADOW/BLOCKED`（`lead_time_coverage`）。AI 人工重部署 `FED2KziVr7ZTIUPwP4iyx` Done 后尚无新 worker 周期：最新 SKR `swr_1b836270fb8c`、SCA `swr_d900736f574b` 均在 POS 本次部署前生成，backlog 仍显示旧 `DERIVED`/`UNKNOWN`；下一计划周期（23:55 Australia/Melbourne）摄取后需复核显式来源。无供应商编辑、交期确认、草稿/采购单/收据、模型晋升、运营接受或业务写入。[provenance session](../../../../test-sessions/2026-12-31-retail-platform-lead-time-provenance.md)

2026-12-31 只读供应商交期确认待办（AI-services 源码 `d8c6b297a7e18726ce062fd2bfd201d0aff867b1`，POS 仅文档）：

- 新增 `retail_platform/onboarding/lead_time_backlog.py`、仓储 `supplier_lead_time_rows(tenant_id, store_id)`、平台 `lead_time_backlog(...)` 与 `GET /v1/data/lead-time-backlog?store_id=...&limit=...`（默认 50，最大 200），返回 `lead_time_backlog_v1`。只读按租户/门店范围列出有供应商条款的 ACTIVE 商品，按供应商聚合已确认/未确认/缺失条款数、最近 90 个门店销售日的已售条款与未解决数、来源和正值原始交期天数，并附最多 5 个未解决示例 SKU；`limit` 只截断供应商行，汇总覆盖全部供应商。
- 分类：正值且来源为 `MANUAL`/`MANUAL_CONFIRMED` 的条款记 `CONFIRMED`，其他正值为 `UNCONFIRMED`，非正值为 `MISSING`；供应商状态为 `CONFIRMED`/`PARTIAL`/`UNCONFIRMED`/`MISSING`。未知、推导或旧历史值不会被自动当作确认交期，供应商主数据和确认动作仍由 POS 人工维护。
- 本地验证：定向 `python -m pytest tests/retail_platform/test_lead_time_backlog.py -q` → 1 passed；完整离线 `python -m pytest tests eval/test_report_manifest.py -q` → 192 passed；compileall 与 `git diff --check` 通过。测试覆盖分类、排序、租户/门店隔离、最近销售按门店过滤、排除停用商品、limit 截断及 API 401/403/422。
- 部署与只读线上：Dokploy `orithos`/`production`/`ai-services` 部署 `Esg17iM22QpcXPDVsR4RA` 对精确提交标题 Done（部署记录 `commit=null`）；`/healthz` HTTP 200 UP。认证只读三店 `limit=5` 均 HTTP 200 且 `readOnly=true`、`suppliersTruncated=true`：SKR/Demo 108 个供应商全部未解决（97 `UNCONFIRMED`/11 `MISSING`；13,826 条款、0 已确认、12,848 未确认、978 缺失、4,328 已售条款/4,328 未解决；头部供应商 2,753 条款中 `DERIVED=2749`、`UNKNOWN=4`、正值 7 天）；SCA 36 个供应商全部 `UNCONFIRMED`（2,114 条款、0 已确认、2,114 未确认、0 缺失、1,091 已售条款/1,091 未解决；头部供应商 1,115 条款中 `DERIVED=1114`、`UNKNOWN=1`、正值 7 天）。原始响应在 ignored `.local/lead-time-backlog-{skr,sca,demo}-20261231T083019Z.json`。
- 边界：这是只读交期确认待办，不是交期确认、供应商编辑、预测认证、运营接受、POS 草稿/采购/收据或业务写入；三店 readiness 仍为 `forecast=ADVISORY`、`replenishment=SHADOW/BLOCKED`，租户 runtime-SHA 未独立验证。下一步由采购/供应商 owner 使用该清单确认真实交期，再重跑 readiness 与 shadow。[session](../../../../test-sessions/2026-12-31-retail-platform-lead-time-backlog.md)

2026-12-31 每日只读 shadow worker 运行报告注册表与首轮线上报告（SKR / SCA；AI-services 源码 `0e217902e3ac042efae1832cc31f3168c63eacdd`，POS 仅文档）：

- 新增 `shadow_worker_run` 表与 `POST/GET /v1/shadow-worker/runs`：服务凭据决定租户，写角色、门店范围、`shadow_worker_run_v1` 版本、无顶层 `lines`、≤512,000 字节；`policy_shadow.status` 为 `OK`/`DISABLED` 才记 `OK`，否则 `PARTIAL`。worker 在原有周期内持久化紧凑报告后再附加 `worker_report`，失败隔离为 `FAILED`，不改变策略内容、不调用业务写接口。
- 本地验证：`python -m pytest tests/test_shadow_worker.py tests/retail_platform/test_shadow_worker_runs.py -q` → 15 passed；完整离线 `python -m pytest tests eval/test_report_manifest.py -q` → 191 passed；compileall 与 `git diff --check` 通过。测试覆盖租户/门店隔离、版本/完整 lines 拒绝、analyst 写拒绝、PARTIAL、compact report 与持久化失败隔离；首轮定向失败是 fixture 把令牌作用到两店导致跨店 200，已改为 main-only。
- 部署与只读线上：Dokploy `orithos` / `production` / `ai-services` 部署 `xr2C6umvbhnQP_nvaseet` 对精确提交标题 `done`（记录 `commit=null`，标题对应已推送提交）；`/healthz` HTTP 200 UP。认证只读 `GET /v1/retail/shadow-worker/runs?store_id=main&limit=3` 读到 SKR `swr_ecef78c00624`（generated `2026-12-31T07:55:27Z`；比较/变更 10,130，canonical 建议 5,108 vs legacy 1,907 件，目标 18,445.9527 vs 15,820.1782；补货 `skus_to_order=164`、`units_to_order=2,736`、`draft_ready=0`；预测认证 BLOCKED、WAPE 0.4413 / 103 SKU、目标 0.4；数据 gate BLOCKED `recommendations_draft`）与 SCA `swr_e775d4b8c1ee`（generated `2026-12-31T07:58:04Z`；5,084、13,076 vs 11,095、目标 13,246.0666 vs 11,677.3382；181 / 9,424；预测认证 BLOCKED、WAPE 0.4804 / 11 SKU；数据 gate BLOCKED `recommendations_draft`），均为 `OK`、`SHADOW_ONLY`、`readinessMode=SHADOW`，跳过预测/未覆盖库存 0。随后 Demo 也读到实际启动周期 `swr_9b2f68ec1a32`（generated `2026-12-31T08:03:46Z`；10,130 个比较/变更 SKU，canonical 建议 5,140 vs legacy 1,970 件，目标 18,364.254 vs 15,809.495；补货 `skus_to_order=175`、`units_to_order=2,826`、`draft_ready=0`；预测认证 BLOCKED、WAPE 0.4385 / 109 SKU；数据 gate BLOCKED `recommendations_draft`），三店均有记录。证据请求保存在 ignored `.local/worker-run-skr-live.json`、`worker-run-sca-live.json` 与 `worker-run-demo-live.json`。
- 边界与下一步：这是只读 worker 报告注册和首轮 SKR/SCA/Demo 实际产物核验，不是运营接受、预测认证、交期确认、POS 草稿/采购/收据、模型晋升或业务写入；租户/worker runtime-SHA 未独立核验，SQLite 尚未迁移 PostgreSQL。下一步观察后续周期，并由运营确认交期和预测/数据门禁，再推进 POS 批准的只读交接。[worker 运行报告 session](../../../../test-sessions/2026-12-31-retail-platform-worker-run-registry.md)。

2026-12-31 V2 采购执行归属边界与只读 POS 草稿交接（AI-services 源码 `c378acc95992f13fe6b08b29ee400be2785485b2`，POS 仅文档）：

- 删除 V2 本地采购执行旁路：`retail_platform/platform.py` 移除 `PlatformSettings.allow_execution` 和 `RETAIL_PLATFORM_ALLOW_EXECUTION` 环境开关，`execute_recommendation(...)` 在租户/范围检查后始终抛出 `Conflict`（`execution_owner=pos-api`、`handoff` 路径），不创建本地采购单、不把建议改成 `EXECUTED`、不写 `executed_at` 或执行审计。新增只读 `replenishment_draft_handoff(...)` 和 `GET /v1/recommendations/{recommendation_id}/replenishment-handoff`：仅对 `APPROVED` 的 `replenishment` 建议、门店 `EXECUTABLE` readiness 和至少一行 `REORDER` + `draft_allowed=true` 返回 `schema_version=replenishment_draft_handoff_v1` 的交接；包含来源/门店/建议/覆盖信息、`execution_owner=pos-api`、`requires_pos_approval=true`、`transmitted=false` 与行明细。它是纯读取合同，不保存草稿、不调用 POS、不写采购单/收据/审计；POS 仍是草稿、审批、执行和账本唯一 owner。`retail_platform/tools/registry.py` 更新审批工具描述，删除 compose 执行开关，同步 V2 README/DESIGN/PHASE1；POS 应用代码未变。
- 本地验证：定向 `python -m pytest tests/retail_platform/test_api.py tests/retail_platform/test_end_to_end.py -q` → 9 passed；完整离线 `python -m pytest tests eval/test_report_manifest.py -q` → 186 passed；`python -m compileall -q retail_platform tests` 和 `git diff --check` 通过。Dokploy `orithos` / `production` / `ai-services` 部署 `hi9hmcJ1eD0Riw8RRh55r` 对精确提交标题显示 Done（部署记录的 `commit` 字段为 null）；`GET https://ai.orithos.com.au/healthz` HTTP 200 UP。认证只读网关检查（`GET /v1/retail/recommendations`，服务令牌与租户/门店头）：三店 HTTP 200，SKR/SCA 最新补货建议为 `DRAFT`、Demo 为 `PENDING_APPROVAL`；用现有补货建议调用新交接路由，三店均 HTTP 409（不是 404），证明路由已部署且在批准前被门禁拒绝；未生成交接 payload、未批准、未建草稿/采购单或写业务数据。
- 边界与后续：POS 尚未消费该只读交接；未核验租户 runtime-SHA，未做运营接受、交期确认、预测认证、模型晋升、建议批准/执行、采购/收据联动。三店 `forecast` 仍 `ADVISORY`、`replenishment` 仍 `SHADOW/BLOCKED`。后续仅在明确批准的测试环境中由 POS 消费已批准建议的 handoff，持久化审批/审计并创建草稿；执行与收货须另经门禁。[POS 草稿交接 session](../../../../test-sessions/2026-12-31-retail-platform-pos-draft-handoff.md)。

2026-12-31 只读补货建议后销售观察（M4，SKR / SCA / Demo，AI-services 源码 `5ffb211468250737a12dbf36223b52bc0c08c912`，POS 仅文档）：

- 新增 `retail_platform/evaluation/replenishment_outcomes.py`、仓储 `list_recommendations(kind=...)`、平台 `replenishment_outcomes(...)` 与 `GET /v1/evaluation/replenishment-outcomes`（`store_id`、`limit` 1..200，默认 50）。报告 `replenishment_recommendation_outcomes_v1` 固定 `OBSERVATIONAL_ONLY`、`productionGate=false`，只读、租户/门店隔离；仅统计 `kind=replenishment` 的 `REORDER` 且 `suggested_units > 0` 的行，窗口为 `as_of+1..as_of+7/28`，返回已记录销售数量与含 GST 净销售额，不计算毛利/因果/节省。
- 本地验证：`python -m pytest tests/retail_platform/test_replenishment_outcomes.py -q` 5 passed；完整离线 `python -m pytest tests eval/test_report_manifest.py -q` 185 passed；compileall 与 `git diff --check` 通过。覆盖范围过滤、非补货/非 REORDER 排除、7/28 天求和、PARTIAL/NOT_STARTED/NOT_COVERED/NO_DATA/UNOBSERVABLE、错误作用域与 422/403 等。
- 部署与只读线上：Dokploy `orithos` / `production` / `ai-services` 部署 `kiEgp2PJbgkW7TSrgDxtS` 对精确提交显示 Done；外部 `https://ai.orithos.com.au/healthz` HTTP 200 UP。认证只读调用 HTTP 200，SKR/SCA/Demo 各返回最新 5 条建议、494/1,015/550 个可观察行；最新 `as_of=2026-12-31` 建议为 `NOT_STARTED`，较旧建议部分覆盖；没有 `COMPLETE` 窗口。证据见[建议后观察 session](../../../../test-sessions/2026-12-31-retail-platform-replenishment-outcomes.md)。
- 边界：这是与已记录销售的只读关联，不是采纳、预测准确率、毛利、节省、因果或服务率；尚无批准/执行工作流和采购/收据链路，未核验租户 runtime-SHA；无 POS 应用、模型晋升、供应商/交期、草稿或业务写入。

2026-12-31 每日只读 shadow worker 记录 V2 策略对照摘要（SKR / SCA，AI-services 源码 `47cb1fe55aba32a723b704c3b8490f2563114351`，POS 仅文档）：

- `retail-shadow` 在最终 readiness 调用之后新增只读 `/v1/replenishment/shadow-compare` 调用；仅保留 top-level 元数据与 aggregate `summary`，丢弃逐 SKU 明细。`SHADOW_POLICY_COMPARE` 默认 true（`0/false/no/off` 为 `DISABLED`），`SHADOW_POLICY_COVERAGE_DAYS` 为 1..180（默认 21），`SHADOW_POLICY_MAX_SKUS` 为 1..50,000（代码未设时省略；compose 默认 50000）。默认生产补货计划的 2,000 SKU 上限和策略不变，worker 不调用任何写入路径；比较失败记录为 `FAILED`/`UNEXPECTED`，不中止当日导出等步骤。
- 本地验证：`python -m pytest tests/test_shadow_worker.py -q` 10 passed；`python -m pytest tests eval/test_report_manifest.py -q` 180 passed；`python -m compileall -q retail_platform tests` 与 `git diff --check` 通过。新增覆盖包括配置边界/禁用、payload 与逐 SKU 行剥离、HTTP/配置失败隔离、非预期 decision 以及最终 readiness 后的调用顺序。
- 部署：Dokploy `orithos` / `production` / `ai-services` 对精确提交 `47cb1fe55aba32a723b704c3b8490f2563114351` 的部署 `3zXWaR7wVDHKKPImy1Lff` 显示 Done；`GET https://ai.orithos.com.au/healthz` 返回 HTTP 200 `{"status":"UP","service":"ai-gateway"}`。没有独立核验 worker 的 runtime-SHA，也没有观察到首个计划 worker 周期实际写入的 `policy_shadow` 报告，因此本切片只证明代码、测试与部署状态，不证明租户每日循环已完成或策略已获运营接受。无 POS 应用、模型、供应商/交期、草稿、采购单或业务数据写入。详见[每日 worker shadow session](../../../../test-sessions/2026-12-31-retail-platform-worker-policy-shadow.md)。

2026-12-31 认证只读线上补货策略影子对照全目录（SKR / SCA，AI-services 源码 `0e30dcbf33841d049abe0650ed292836123c7bdf`，POS 仅文档）：

- AI-services 在只读 `shadow-compare` 上新增可选 `max_skus`（1..50,000），默认生产计划仍使用 `forecast.max_skus_per_run=2,000`；报告新增 `forecastSkuLimit`。本次使用已有服务令牌及 `X-Orithos-Tenant: skr|sca`、`X-Orithos-Store: main`，显式传入 `max_skus=50000` 调用公网 `/v1/retail/replenishment/shadow-compare`（`store_id=main`、`coverage_days=21`、`include_unchanged=false`），两店均 HTTP 200。
- 两店 readiness 仍为 `forecast=ADVISORY/PARTIAL`、`replenishment=SHADOW/BLOCKED`（唯一 blocker `lead_time_coverage`），预测认证仍失败（SKR 103 个畅销 SKU 四窗口 WAPE 0.435、SCA 11 个 WAPE 0.471，目标 0.4）；报告为 `replenishment_policy_shadow_v1`、`SHADOW_ONLY`、`productionGate=false`，保护期 21 天、预测视野 14 天。
- 全目录结果：两店 `forecastSkuLimit=50000`、`forecastSkippedSkuCount=0`、`inventoryUncoveredSkuCount=0`；SKR 比较并变更 10,130 个 SKU，canonical REORDER 244（`STOCK_SUFFICIENT->REORDER` 137 + `REORDER->REORDER` 107），建议件数 legacy 1,772 → canonical 4,927（+3,155），目标库存 15,375.0385 → 18,082.3004（+2,707.2619）；SCA 比较并变更 5,084 个 SKU，canonical REORDER 159，建议件数 9,294 → 11,563（+2,269），目标库存 9,919.585 → 11,707.5123（+1,787.9273）。两店 `draftAllowed=true` 与 `leadTimeConfirmed=true` 均为 0；差异原因为问题集合、状态、商业/数据门禁、交期来源、目标库存、建议件数与草稿许可。
- 与前次前 2,000 SKU 快照相比：SKR 由 2,000 行扩至 10,130 行、跳过 8,130 → 0、REORDER 243 → 244、建议件数 4,903 → 4,927、目标库存 18,036.6632 → 18,082.3004；SCA 由 2,000 行扩至 5,084 行、跳过 3,084 → 0，REORDER、建议件数和目标库存不变（此前 159 个 REORDER 均在前 2,000 内）。前 2,000 session 保持为历史快照，不再作为当前覆盖上限结论。
- 验证与部署：shadow 测试 10 passed，完整离线 `python -m pytest tests eval/test_report_manifest.py -q` 170 passed，compileall 与 `git diff --check` 通过；Dokploy `orithos` / `production` / `ai-services` 对精确提交 `0e30dcb` 显示 Done，外部 `https://ai.orithos.com.au/healthz` HTTP 200 UP。租户 runtime-SHA 未独立核验。没有供应商主数据编辑、交期确认、POS 补货草稿、采购单、模型晋升或任何业务写入；所有计划输入的全目录只读比较不是预测效果、服务水平或运营接受结论。详见[全目录 shadow session](../../../../test-sessions/2026-12-31-retail-platform-full-catalogue-shadow-skr-sca.md)。

2026-12-31 认证只读线上补货策略影子对照（SKR / SCA，AI-services 源码 `4416c54152e050a354aadbb8da3c81353a5e27cd`，无应用代码变更）：

- 通过公网 AI 网关的零售路径完成只读调用：`GET /v1/retail/data/readiness?store_id=main` 和 `POST /v1/retail/replenishment/shadow-compare`（`store_id=main`、`coverage_days=21`、`include_unchanged=false`），使用已有服务令牌及 `X-Orithos-Tenant: skr|sca`、`X-Orithos-Store: main`；两店两个调用均为 HTTP 200，没有绕过访问控制或记录凭证。此前使用网关根路径的探测返回 403，该历史探测不代表认证租户入口不可用。
- 两店 readiness 均为 `forecast=ADVISORY` / `status=PARTIAL`、`replenishment=SHADOW` / `status=BLOCKED`，唯一 blocker 为 `lead_time_coverage`；预测认证均未通过（SKR：103 个畅销 SKU 四窗口 WAPE 0.435，目标 0.4；SCA：11 个畅销 SKU WAPE 0.471，目标 0.4）。这是门禁拦截，不是可执行建议或运营接受。
- 线上 shadow 报告均为 `replenishment_policy_shadow_v1`、`readinessMode=SHADOW`、`decision=SHADOW_ONLY`、`productionGate=false`，保护期 21 天、预测视野 14 天。两店仅评估需求排序前 2,000 个 SKU（`max_skus_per_run`）；SKR 跳过预测 8,130 个、SCA 跳过 3,084 个，两店库存未覆盖均为 0；两店 `changedSkuCount=2000`，canonical `REORDER` 分别为 243 / 159，canonical `draftAllowed=true` 和 `leadTimeConfirmed=true` 均为 0。
- 同一输入下 legacy → canonical：SKR 建议件数 1,748 → 4,903（+3,155），目标库存 15,283.42 → 18,036.6632（+2,753.2433）；SCA 9,294 → 11,563（+2,269），目标库存 9,919.585 → 11,707.5123（+1,787.9273）。差异原因包含问题集合（两店各 2,000）、状态（SKR 140 / SCA 1,388）、商业或数据门禁（SKR 2 / SCA 1,384）、目标库存、建议件数、草稿许可和交期来源；报告还给出逐 SKU 示例与状态迁移计数。
- 边界：这是对同一批输入的只读策略比较，不是预测效果、缺货率、服务水平或节省金额结论；线上只覆盖前 2,000 个需求排序 SKU，SCA 的 159 个 canonical REORDER 与更早广覆盖计划快照的 378 个不是同一范围。没有供应商主数据编辑、交期确认、POS 草稿或采购单写入，没有模型或阈值晋升；租户级 runtime-SHA 端点未在响应中提供，部署身份依据为 Dokploy 记录与 `/healthz`。详见[认证线上 shadow session](../../../../test-sessions/2026-12-31-retail-platform-live-shadow-skr-sca.md)。

2026-12-31 Shadow 草稿安全门一致性与真实 8 窗口校准（AI-services `4416c54152e050a354aadbb8da3c81353a5e27cd`，POS 仅更新事实文档）：

- 修复 `SHADOW` 比较中的许可不一致：`retail_platform/evaluation/policy_shadow.py` 的 `compare_replenishment_policies(..., allow_canonical_draft=True)` 在 readiness 非 `EXECUTABLE` 时只把 canonical `draftAllowed` 清为 false，状态、目标库存、建议量、保护期和问题集合保持不变；`RetailPlatform.shadow_compare_replenishment(...)` 使用同一次读取的 readiness 模式传入该开关。没有改变预测、补货策略或采购规则。
- 真实 8 窗口基准（同一 103 天只读导出，非重叠 7 天窗口，2026-11-11 至 12-30；`COMPLETE` / `REPORT_ONLY` / `productionGate=false`）：SCA 966 个 SKU、每窗 284–348，production WAPE 1.5054、P50/P80/P90 pinball 0.1925/0.1805/0.1598、P80/P90 覆盖 94.94%/95.93%；零需求 WAPE 1.0000 / P50 pinball 0.1279，production P50/WAPE 仍差。Demo/SKR 同源 2,486 个 SKU、每窗 1,983–2,142，production WAPE 1.4006、P50/P80/P90 pinball 0.2102/0.2005/0.1670、P80/P90 覆盖 92.50%/94.98%；零需求 P50 pinball 0.1501。production 的 P80/P90 pinball 总体最好（SCA 间歇需求 P80 零需求更低），但不据此晋升模型。
- 只读 P50 减法诊断：SCA 生产 P50 pinball 0.1930，减 0.3/天为 0.1480，减 1.0/天为 0.1325（零需求 0.1316）；Demo/SKR 为 0.2136 → 0.1702 / 0.1590（零需求 0.1564）。未采用该调整：规范目标为 `P50*保护天 + (P80-P50)*保护天 = P80*保护天`，固定 P80 时降低 P50 只改变展示的缓冲拆分，不改变目标库存或建议量；数量驱动仍需单独校准 P80/P90 与数据/交期门。
- 一份修复前保存的 SCA shadow 报告（2,000 个 SKU，legacy 建议 8,800 件 vs canonical 11,023 件，目标库存 9,425.27 vs 11,214.98，7 个 `REORDER` 行在 `LEAD_TIME_UNCONFIRMED` 下仍 `draftAllowed=true`）证明该不一致存在；它是历史证据，不作为线上当前行为或运营接受。认证 shadow 端点探测得到 HTTP 403，未做线上影子对照或租户 runtime SHA 核验。
- 本地验证：shadow 测试 8 passed，完整离线 `python -m pytest tests eval/test_report_manifest.py -q` 168 passed；compileall 与 `git diff --check` 通过。Dokploy `orithos` / `production` / `ai-services` 对精确提交 `4416c54` 部署 `u2gEzTcqSde5SkT0C-rvI` 为 Done；外部 `https://ai.orithos.com.au/healthz` HTTP 200 UP。未改 POS 应用、供应商主数据、模型、采购草稿或任何业务数据；三店 data-only gates 仍为 `SHADOW`。详见 [shadow gate session](../../../../test-sessions/2026-12-31-retail-platform-shadow-gate-calibration.md)。

2026-12-31 AI-services 执行准入安全门：交期确认与预测认证同时作为 `EXECUTABLE` 前置（AI-services `fdb567d8326805c24167561eff3931e65550959a`，POS 仅更新事实文档）：

- 修复就绪门漏洞：此前 `lead_time_coverage` 只影响数据质量 `status`、`forecast_certified` 非 required，门店即使交期确认覆盖为 0、预测仅为 `ADVISORY`，补货仍可能显示 `EXECUTABLE`。现在补货 `EXECUTABLE` 需要交期确认覆盖 > 0、预测对请求期的认证、数据检查通过且库存/数据门满足；否则保持 `SHADOW`/`BLOCKED` 并给出 blocker。`retail_platform` 与 `CanonicalReplenishmentEngine` 均把 `MANUAL` 与 `MANUAL_CONFIRMED` 视为已确认，缺失/推导/旧/收货推导交期仍不可执行。
- 真实运行边界：`orithos_export` 供应商导出不带交期来源，正数交期规范化后只能是 `DERIVED`，因此线上三店当前都不能进入 `EXECUTABLE`；已写入 `retail_platform/README.md`。
- 本地验证：定向测试 35 passed，完整离线 `python -m pytest tests eval/test_report_manifest.py -q` 167 passed；compileall 与 `git diff --check` 通过。Dokploy `orithos` / `production` / `ai-services` 对精确提交 `fdb567d`（部署记录显示 Done，人工/自动各一次）及 docs 提交 `9f7ed2fe44d9ea9ce0bf69ea682a0efea2c368fd`（Done）完成部署；外部 `/healthz` HTTP 200 UP。
- 线上只读核验（认证调用 `GET /v1/retail/data/readiness?store_id=main`，租户头 `skr`/`sca`/`demo`）：三店均 `forecast=ADVISORY`、`replenishment.status=BLOCKED`、`replenishment.mode=SHADOW`、唯一 blocker `lead_time_coverage`。SKR 商品 10,868 / 销售日 1,066 / 已确认交期 0 / 原始交期 10,426 / 原始覆盖 0.972；SCA 5,084 / 1,015 / 0 / 1,790 / 1.0；Demo 与 SKR 同源指标。未写业务数据，未做模型晋升或 POS 应用变更。
- 边界：门禁安全已验证，但没有改变数据质量或预测效果；模型 P50/WAPE 结论仍与 SCA/SKR 真实导出基准一致。下一步是在导出或运营确认路径中提供可核验的 `MANUAL_CONFIRMED` 交期，并继续 P50/分位校准与认证；不要在真实认证前把 `SHADOW` 输出当可执行建议。详见 [readiness gate session](../../../../test-sessions/2026-12-31-retail-platform-readiness-gate.md)。

2026-12-31 SCA 真实只读基线与 103 天滚动预测基准（AI-services 源码未改，固定 `c1ab20f658d40b6846e96b8c02fbda51a1e64036`；POS 仅更新事实文档）：

- 更正上一轮口头检查“没有 SCA 基线”的范围错误：`sca.orithos.com.au`（vendor 152、outlet 205）是活跃门店，有真实销售、库存、采购和补货计划。新增只读导出、认证只读计划摘要、契约基线和四窗口基准，未改应用代码、模型、补货规则、供应商主数据或业务数据。
- SCA 导出：5,346 商品、5,088 当前库存、501,808 行库存历史、93,636 行销售 / 123,446 行完成销售明细、627 张采购单 / 0 条收货、103 个库存日、1,015 个销售日。契约基线 13 项发现（10 HIGH / 2 MEDIUM / 1 LOW），forecast/replenishment 均为 `SHADOW`；5,084 活跃商品中 1,789 有供应商、4,491 有正售价、4,970 有税码、5,083 成本已验证，2,113 条供应商关联均无正数 MOQ。
- SCA 计划（coverage 21，数据截止约 2026-12-31T03:45Z）：641 个计划商品，378 个建议 SKU / 10,590 件，`DATA_INCOMPLETE`、263 个数据缺口；待订缺口 15,201.58 件、候选 19,799 件。交期确认 0 / 推导 2 / 未知 639，10,590 件建议全部没有已确认交期。计划是读取时点快照，不是采购承诺。
- SCA 103 天四窗口基准 `COMPLETE`、`productionGate=false`：1,204 个 SKU-window / 8,308 个观察 SKU-day；production WAPE 1.4661、horizon WAPE 0.8387、P50/P80/P90 pinball 0.1930/0.1827/0.1622、P80/P90 覆盖 94.57%/95.47%；零需求基线 WAPE 1.0000、P50 pinball 0.1316。production P50 差于零需求，WAPE 差于零需求和朴素基线（naive-last 1.2894），但 P80/P90 pinball 为测试模型中最好；不能据此晋升。
- SKR 既有 103 天基准重读：production WAPE 1.3655、P50/P80/P90 pinball 0.2136/0.2062/0.1714、覆盖 92.78%/95.23%，同样 P50 差于零需求（0.1564）。SCA 评估序列 SHA-256 `1050619d...` 与 Demo/SKR 的共享 `31ec1c5c...` 不同，SCA 是独立样本，不能把 Demo/SKR 当作两份独立证据。
- 边界：仅有只读数据和报告；未运行新的自动化测试、线上影子策略比较、租户 runtime SHA、模型校准/晋升、POS 补货草稿或业务写入。三店补货和预测 data-only gate 均为 `SHADOW`。下一步优先修复真正需要下单 SKU 的供应商/价格/税/交期/MOQ 缺口，定义按门店和分群的 P50/分位校准与晋升门禁，再做认证只读影子比较。详见 [SCA 基线/基准 session](../../../../test-sessions/2026-12-31-retail-platform-sca-baseline-benchmark.md)。

2026-12-31 AI-services 提交 `c1ab20f658d40b6846e96b8c02fbda51a1e64036` 新增只读补货策略影子比较（POS 应用代码未改，不写业务数据）：

- `retail_platform/evaluation/policy_shadow.py` 在同一批 `ReplenishmentInput` 和同一策略配置上运行 V2 规范策略与历史统计原型，输出报告 `replenishment_policy_shadow_v1`、`decision=SHADOW_ONLY` 与 `productionGate=false`；默认隐藏无差异行，可直接查看保护期/交期来源、负库存阻断、状态、目标库存、建议数量、草稿许可、问题集合与商业/数据门禁差异及原因。
- 新增 `RetailPlatform.shadow_compare_replenishment(...)` 与 `POST /v1/replenishment/shadow-compare`（`tenant_id`/`store_id`），返回 `kind=replenishment_policy_shadow`、比较结果与就绪模式；不持久化建议、不建草稿、不创建采购单。
- 本地验证：影子测试 7 passed；影子+规范策略定向测试 15 passed；完整离线命令 `python -m pytest tests eval/test_report_manifest.py -q` 163 passed；compileall 与 `git diff --check` 通过。Dokploy `orithos` / `production` / `ai-services` 对精确提交显示 `1. Done`；`https://ai.orithos.com.au/healthz` 返回 HTTP 200 UP。
- 边界：仅有离线夹具测试与部署/进程健康证据；未认证调用线上影子接口、未取得租户 runtime SHA、未用真实 Demo/SKR 数据比较策略或做运营验收，未改变预测效果、服务水平和业务数据；两店 data-only gate 仍为 `SHADOW`。详见 [影子比较 session](../../../../test-sessions/2026-12-31-retail-platform-policy-shadow.md)。

2026-12-31 AI-services 提交 `9d0deccb5c89ed97e756ae9225e70abc2516bf8d` 将 V2 `retail_platform` 补货建议切换到与 POS 工作区一致的规范策略（POS 应用代码未改）：

- 新增 `retail_platform/engines/canonical_replenishment.py`，`/v1/replenishment/recommend` 改为调用 `CanonicalReplenishmentEngine`。保护期仅为复核覆盖 `C` 加显式 `MANUAL` 交期 `L`；目标为保护期 P50 加同期 `P80−P50`；可用量为现有加在途。缺失或未确认交期只使用覆盖期并输出 `LEAD_TIME_UNKNOWN`/`LEAD_TIME_UNCONFIRMED`；负库存保留在计算中并以 `REVIEW_DATA` 阻断，不再静默截零；供应商/成本门禁仅在正需求形成缺口时生效。
- 供应商条款增加 `lead_time_source`：仅显式 `MANUAL`/`MANUAL_CONFIRMED` 视为已确认，`DERIVED`/`UNKNOWN`/`RECEIPT_CONFIRMED` 不被当作有效人工交期，历史裸数字不会被自动确认；SQLite 旧库启动时幂等补列。平台计划返回 `policy_version=canonical_v2`、保护期和 P80−P50 依据。原有统计原型保留但不再被平台调用。
- 本地验证：`tests/retail_platform/test_canonical_replenishment.py` 8 passed；完整离线命令 `python -m pytest tests eval/test_report_manifest.py -q` 156 passed；compileall 与 `git diff --check` 通过。Dokploy `ai-services` 对精确提交显示 `1. Done`，`https://ai.orithos.com.au/healthz` 返回 HTTP 200 UP。
- 边界：此次仅对齐确定性策略语义，未用真实 Demo/SKR 数据重新跑补货，因此不声称改善预测准确度、缺货率或持有成本；未验证租户级 runtime SHA 或线上补货接口，未改 POS 应用、模型或业务数据；两店 data-only gate 仍为 `SHADOW`。详见 [规范补货 session](../../../../test-sessions/2026-12-31-retail-platform-canonical-replenishment.md)。

2026-12-31 AI-services 提交 `c3c287f1d7e82849830c1ffc369ce26664942e89` 新增真实导出的滚动多模型基准（POS 应用代码未改，报告只读）：

- `retail_platform/onboarding/pos_export_history.py` 从只读 `orithos_retail_evaluation_v1` 导出构造规范日历史：只纳入完成销售、保留负数量完成销售并生成发现、按请求窗口补齐日历、由库存记录标记售罄日，null 库存数量保留为 unknown 且不算售罄。`eval/run_model_benchmark.py` 提供离线运行入口，报告记录来源、库存覆盖期、删失语义和 `evaluationSeriesSha256`。
- 本地验证：`tests/test_pos_export_history.py` 3/3 通过，完整离线命令 `python -m pytest tests eval/test_report_manifest.py -q` 148 passed，compileall 与 `git diff --check` 通过。Dokploy `orithos` / `production` / `ai-services` Compose 对精确提交显示 `1. Done`；`https://ai.orithos.com.au/healthz` 返回 HTTP 200 `UP`。未调用线上评估接口、未取得租户级 runtime SHA。
- 真实 Demo/SKR 只读导出完成 103 天（2026-09-19 至 12-30，2,486 SKU）和 180 天（2026-07-04 至 12-30，2,757 SKU）各四个滚动窗口，均为 `COMPLETE`、`productionGate=false`、`REPORT_ONLY`。103 天主结果：production WAPE 1.3655、horizon WAPE 0.7484、P50 pinball 0.2136、P80 0.2062、P90 0.1714、P80 覆盖 92.78%、P90 95.23%；零需求基线 WAPE 1.0000、P50 pinball 0.1564。生产引擎 P80/P90 pinball 优于确定性基线，但 P50 pinball 差于零需求，WAPE 高于 1，说明零需求商品占比较高时存在过度预测；零需求基线与生产引擎均非可直接晋升结论。
- 两店导出哈希不同，但评估序列 SHA-256 相同（103 天 `31ec1c5c...`，180 天 `9ab0805b...`），是同一镜像序列而不是两份独立样本。库存覆盖仅从 2026-09-19 开始，180 天请求在 9-19 前无法识别缺货删失，因此 103 天覆盖对齐结果为主。未训练/晋升模型、未改生产预测或补货规则、未写业务数据；两店 data-only gate 仍为 `SHADOW`。详见 [真实导出基准 session](../../../../test-sessions/2026-12-31-retail-platform-real-export-benchmark.md)。

2026-12-31 AI-services 提交 `383abace5ad43b3f07aa7df5e9daeeb133d3ccb5` 新增 V2 M1 规范滚动多模型预测基准（POS 应用代码未改，报告只读）：

- `retail_platform/evaluation/model_benchmark.py` 新增 `ForecastModelBenchmark.run(...)` 与 `forecast_model_benchmark_v1` 报告：在同一滚动起点和共享 SKU 队列上比较零需求、最后值、MA 7/14/28、WMA 14、指数平滑、周季节朴素和 Croston-SBA 等确定性基线以及 `production_engine`；所有模型对 holdout 闭店/缺货日统一删失，其他零需求日保留。报告覆盖 WAPE、horizon WAPE、偏差、P50/P80/P90 pinball 与经验覆盖率，以及按窗口、汇总、分群、分群最优和挑战者对比视图；规则基线的 P80/P90 区间只是训练误差诊断，不是经校准的服务水平。
- 新增 `POST /v1/evaluation/model-benchmark` 与 `RetailPlatform.benchmark_models(...)`，报告类型为 `forecast_model_benchmark`。`productionGate=false`，状态 `COMPLETE` 要求每个窗口达到最小 SKU 数且所有模型都有正需求观测；不完整的报告或单一汇总胜出都不能自动晋升模型，不改变生产引擎、WAPE/challenger 门禁、POS 账本或采购规则。
- 本地验证：`tests/retail_platform/test_model_benchmark.py` 4/4 通过；定向基准/API/端到端 12/12；完整离线命令 `python -m pytest tests eval/test_report_manifest.py -q` 145 passed；`eval/test_forecast_backtest.py` 5 passed、1 skipped（可选模型依赖未安装）；compileall 与 `git diff --check` 通过。以上均为离线 fixture，不代表真实门店效果。
- 部署：Dokploy `orithos` / `production` / `ai-services` Compose 对精确提交显示 `1. Done`；`https://ai.orithos.com.au/healthz` 返回 HTTP 200 UP。未运行真实 Demo/SKR 的历史滚动基准、租户级 runtime SHA、线上评估接口、模型校准/晋升、POS 应用验收或任何业务写入；两店 data-only gate 仍为 `SHADOW`。详见 [多模型基准 session](../../../../test-sessions/2026-12-31-retail-platform-multi-model-benchmark.md)。

2026-12-31 AI-services 提交 `a34919cb1c12df00e8b0911dacff9162472ede30` 新增 `retail-data.v1` 契约与 V1 适配层（M0，POS 应用代码未改）：

- `retail_platform/contracts/retail_data_v1.py` 定义带租户/门店/时区范围的销售、库存、供应商条款、交期、质量发现和零需求分类；`retail_platform/onboarding/v1_contract_adapter.py` 将现有 V1 `DailySales`、`InventorySnapshot`、`SupplierTerms` 显式映射为规范观测。缺失交易/可得/观测状态保留 UNKNOWN、当前营业日 COMPLETE 自动降为 PARTIAL、负数量/负库存保留原值并产生发现、V1 在途只作为 tentative、未经确认的交期数值为 UNKNOWN，所有发现带来源/版本/批次证据，跨租户或跨店写入被拒绝。
- 本地验证：适配器 `tests/retail_platform/test_v1_contract_adapter.py` 9/9 通过，`tests/retail_platform` 123/123，完整离线命令 140 passed，多模型/清单测试 7 passed、1 skipped（可选 LightGBM/StatsForecast 未安装），compileall 与 `git diff --check` 通过。测试只使用脱敏/合成夹具；未重新运行真实导出或训练模型。V2 的真实 Demo/SKR 基线仍是 `SHADOW`，本次适配器只把已有数据缺口变得可验证，不会解除门禁或授予 `REVIEW_EXECUTABLE`。
- 部署：Dokploy `orithos` / `production` / `ai-services` Compose 对精确提交显示 `1. Done`；外部 `/healthz` 返回 UP。未读取租户级 runtime SHA，未调用线上评估接口；无 POS 应用变更、模型晋升或业务写入。详见 [适配器 session](../../../../test-sessions/2026-12-31-retail-data-v1-adapter-conformance.md)。

2026-12-31 AI-services 提交 `359f1f93a573c8a2071460144723a9bfb3a072b8` 新增 `retail-data.v1` 只读基线与 PostgreSQL 只读导出适配器（V2 M0，POS 应用代码未改）：

- `retail_platform/onboarding/contract_baseline.py` 从脱敏导出、聚合计划摘要与来源限制生成 `retail_data_contract_baseline_v1`：记录门店数据范围、销售/库存/采购/交期覆盖、成本/售价/税/供应商/MOQ 缺口、负数量销售行、在途确认状态和快照年龄，并分别给出 `forecast`、`replenishment` 能力上限。报告仅能限制能力，不会授予 `REVIEW_EXECUTABLE`；未知保持 `null`，并保留原始发现。`eval/export_orithos_postgres_readonly.py` 通过 `REPEATABLE READ READ ONLY` 导出数据，仅作为 API 深分页超时时的只读校准/基线例外，不是运行时数据源或写路径。
- 本地验证：`tests/retail_platform/test_contract_baseline.py` 8/8 通过；完整本地命令 `PYTHONPATH=. python -m pytest -q tests eval/test_report_manifest.py eval/test_forecast_backtest.py` 136 passed、1 skipped（缺少可选 StatsForecast/LightGBM）；compileall 与 `git diff --check` 通过。未连接外部模型或业务写入。
- 真实 Demo/SKR 导出与基线（数据截止 `2026-12-30T12:45Z` 左右，生成于 2026-12-31 上午 Asia/Shanghai）：两店库存历史均 103 个业务日（低于 180 天基线）、1,113,465 行、当前库存 10,871 行；销售业务日均为 1,066 天，完成销售明细条数 Demo 320,433 / SKR 320,439，均有 620 条负数量完成销售行；完成销售行均不携带逐 SKU 可得/缺货或营业状态，采购单 2,488 张但收货记录 0。Demo 计划范围 1,323 个商品、建议 6 SKU / 42 件，交期确认 0 / 推导 0 / 未知 1,323；SKR 计划范围 681 个商品、建议 244 SKU / 5,822 件，交期确认 0 / 推导 451 / 未知 230。两店计划范围均无已确认交期，SKR 仍有 451 个推导交期未确认。
- 两店 `forecast` 与 `replenishment` 的 data-only gate 均为 `SHADOW`（`review_executable=false`），无 CRITICAL，发现数 Demo 11（8 HIGH / 2 MEDIUM / 1 LOW）与 SKR 12（9 HIGH / 2 MEDIUM / 1 LOW）。代码/数据边界：这些是 2026-12-31 读取时点的真实数据发现，不证明单事务快照、模型准确度或经营收益；基线只作能力上限，不代表已修复数据。部署状态见 session 记录。

2026-12-31 AI-services 提交 `51a1da85b09b39e6a13de2530d3a65449b058e9a`（docs-only）确认 V2 唯一主线与统一零售数据契约：

- `docs/decisions/0001-replenishment-v2-mainline.md` 明确 `retail_platform` 为唯一 V2 智能内核，`eval/` 仅研究，POS `pos-api` 继续独占账本/工作流/审批/草稿/审计且不新增 V2 公式，`forecast_service` 保持 V1 兼容分位服务，V1 冻结为回退；SQLite 仅限本地/测试；决定记录必须带版本、时区、分位、交期状态、成本/取整、缺口/候选/最终量、门禁与执行结果；V2 不自动写业务，按 M0→M4 递进。
- `docs/contracts/retail-data-contract-v1.md` 定义 `retail-data.v1`：销售观测的营业/缺货/完整度状态，库存可用量与在途定义，供应商条款与交期来源状态（未知不静默为 0，未确认不得成为可执行建议），采购收货生命周期，营业日历、促销归因、质量分级与能力模式（含 Demo/SKR 分开的基线字段）。
- `retail_platform/DESIGN.md` 与 `PHASE0.md` 标记为历史快照，与 ADR/契约冲突时以后两者为准；未改运行代码、模型、POS API、数据库或业务数据。验证：文档与相对链接存在、`git diff --check` 通过；Dokploy `ai-services` 对精确提交显示 `1. Done`，`/healthz` 返回 HTTP 200 UP，租户级 runtime SHA 与实时契约符合性仍未验证；无业务写入。详见 [2026-12-31 V2 ADR/契约 session](../../../../test-sessions/2026-12-31-ai-services-v2-adr-contract.md)。

2026-12-31 AI-services 提交 `b4b7d78c1c2d02f21881b30eae9b1d73b24d9e61` 补齐分位数预测与评估基础设施（POS 应用代码未改）：

- 规范引擎 `retail_platform/engines/forecast.py` 输出 `daily_p80`，并沿序列化、冷启动/粗回退、季节缩放与闭店日转换传播；直接预测的 P80 被限制在 `[P50, P90]`，回退值采用既有 P50→P90 启发式在正态分位比上的插值。P50 仍为点预测，P80 作为不确定缓冲的候选分位，P90 仍用于上界复核。
- `retail_platform/evaluation/lab.py` 的 holdout 评估新增按已评估 SKU/day 聚合的 P50/P80/P90 pinball 与经验 P80/P90 覆盖率；库存告缺日继续排除，滚动/challenger 结果只作报告，现有 WAPE/challenger 门禁未改。`eval/run_forecast_backtest.py` 的基准、分段和折内结果增加 pinball 损失和量化定义，所有模型与零需求基线共用同一评估口径。
- 本地验证：定向 `retail_platform` 测试 27 passed；`eval/test_forecast_backtest.py` 5 passed、1 skipped（本机无可选 StatsForecast/LightGBM）；完整 CI 命令 `python -m pytest -q tests eval/test_report_manifest.py` 123 passed（无业务数据库，离线 fixture/合成数据）。Dokploy `orithos` / `production` / `ai-services` Compose 对精确提交显示 `1. Done`；外部 `/healthz` 为 `UP`，但 `/v1/retail/tools` 跳转到 `/platform/stores`，未取得租户级 runtime SHA 或线上评估响应。未见模型晋升、WAPE 门禁变更、补货目标/权重变更或业务写入；真实 SKR/Demo 校准与经营效果仍待验证。详见 [2026-12-31 session](../../../../test-sessions/2026-12-31-ai-services-forecast-p80-metrics.md)。

2026-12-30 提交 `fc7ea89948d6139a28861250f9d71b4687160ba8` 修改 `/api/replenishment/plan` 与 `/stock/replenishment`：

- 修正保护期为“复核天数 + 已记录交期”，缺失交期显式标记 `LEAD_TIME_MISSING` 且不加交期天数；AI 预测目标加入保护期 P80−P50 不确定缓冲，规则回退不加虚构缓冲。
- 负库存不再在 SQL 中归零；只在真正有需求且有缺口时检查供应商/成本/售价，无需求或库存覆盖的行不进入 REVIEW；售价税前去成本检查使用现有 GST 口径（`price / 1.1 < landed_cost`）。
- 建议返回 `shortReason`、`reasonParts`、`warnings` 和更完整的算式字段；卡片/表格显示简略原因及警告，详情抽屉先显示“Why this recommendation”。采购草稿阻断给出具体库存/快照缺口。
- 本地验证：后端定向 3 个测试类 22/22 通过（Java 21.0.12.1、Maven 3.9.6；fixture 与 mock JDBC，不写库）；前端 `npm run typecheck` 通过，针对 3 个文件的 ESLint 0 error、4 条原有 `react-hooks/set-state-in-effect` warning。详见 [2026-12-30 session](../../../../test-sessions/2026-12-30-replenishment-order-trust.md)。未运行完整 `mvn -B clean verify`、未做真实门店登录点击验收或业务写入；部署身份以推送后 `/api/public/version` 记录为准。

2026-12-30 后续提交 `5ae0ccd3ad03196e19f19e4308d8cd3bc061ea2f` 修正在途库存来源与单位：

- 工作区、每日快照、预测风险、决策 shadow 和零售 shadow 共用 `OpenOrderStockQuery.CTE`；不再读取未维护的 `product_inventory.on_order`，只汇总未完成供应商采购单（`OPEN` / `SENT` / `PARTIALLY_RECEIVED`、`type='ORDER'`、剩余量不小于 0）。
- 原生采购行按行箱规从箱换算为单品单位（无效箱规回退 1）；Shopfront 导入行按单品单位直接汇总；排除退货/转库等其他单据类型。修正后补货缺口扣减的在途量与采购实际一致。
- 验证：后端 9 个定向测试类 54/54 通过（OpenOrderStockQuery 2、WorkspaceController 15、ForecastIntegration 4、DecisionEngine 3、InventoryDailySnapshotService 2、ForecastRiskService 5、DecisionShadowController 1、RetailShadowService 11、RetailShadowMapper 11；fixture/mock JDBC，不写库）；`git diff --check` 通过；Demo/SKR 前端/后端运行版本为 `edda40e1`（包含 `5ae0ccd3`），authenticated 只读 plan/report/brief/页面 KPI 核对一致（Demo 6 个 READY SKU/42 件、SKR 359/17,269 件），SKR 计划内商品的在途值与采购单无差异。唯一未收齐的 OPEN 行商品不在计划内，正数在途场景未在线上命中。详见 [2026-12-30 on-order session](../../../../test-sessions/2026-12-30-replenishment-on-order.md)。未执行直接 PostgreSQL SQL、完整 `mvn -B clean verify`、authenticated 浏览器点击验收或业务写入。

2026-12-30 后续提交 `c778e39fa6345b76228bcf2a753bd1f0e5b1c1a5` 在 `/stock/replenishment` 增加覆盖情景对比和交期缺口提示：

- 选择 7/14/28/42 天复核覆盖时，页面按同一门店、范围与筛选模式额外读取 21 天计划作为参照，比较 READY 建议件数、SKU 新增/移除/增减，以及按已记录单位成本估算的成本差；缺成本行单独计数，不编造成本。辅助请求失败只影响对比面板，不阻塞主计划。
- 缺失/无效交期的正数建议 SKU 会在计划顶部显示 SKU 数、件数和供应商入口；单供应商直达编辑页，多供应商进入供应商列表，并明确说明没有额外加交期天数。
- 验证：`npx tsx --test src/lib/replenishment-scenario.test.ts` 4/4 通过，`npm run typecheck` 通过，目标 ESLint 0 error、5 条 effect warning（其中 1 条位于新增情景请求 effect）；未改变后端、API、数据库或采购草稿门禁。Demo/SKR 前端/后端运行版本均为 `c778e39f`，authenticated 只读浏览器检查确认两家门店的 42 天情景面板及 SKR 缺失交期横幅（157 SKU / 5,880 件）可见；只读核对 Demo 42 天 10 SKU / 126 件 对 21 天 6 / 42 件（已记录成本估算 +AUD 537.59），SKR 594 / 33,448 对 360 / 17,301（+AUD 90,048.72）。详见 [coverage scenario session](../../../../test-sessions/2026-12-30-replenishment-coverage-scenarios.md)；未做本地/生产构建、业务写入或采购草稿。

2026-12-30 后续提交 `b6c41a299bcd77113c1538645b0e90875f5e166a`（UI token 对齐 `ed982d65bc6a27ff1b2ee32c1d81cbb4e4e5b587`）把缺交期提示继续落地到可操作明细：

- 缺交期横幅的“View affected SKUs”可展开全部受影响推荐行（商品、供应商、当前建议件数），并明确说明 Shopfront 供应商记录没有履约交期字段，缺失值保持空白而不是猜测；该说明与对 Shopfront 供应商查询字段的只读核对一致，账期天数没有被当作交期。
- 未改变后端、API、数据库、预测模型、缺交期计算公式或采购草稿门禁；明细只是把现有计划中的受影响行暴露给审批人。新增 `needsLeadTimeReview` 及测试覆盖：记录为 0 的交期视为已知，不误报；已有库存覆盖的行不触发缺交期提醒。
- 本地验证：`npx tsx --test src/lib/replenishment-scenario.test.ts` 5/5 通过；`npm run typecheck` 通过；目标 ESLint 0 error、5 条既有 `react-hooks/set-state-in-effect` warning。Demo/SKR 前端/后端运行版本均为 `ed982d65`（builtAt `2026-12-30T10:23:17Z` 左右，前端 `10:23:17.854Z`），authenticated 只读浏览器检查确认 SKR 42 天计划横幅显示 157 个 SKU / 5,898 件、明细可展开 157 行，表头为 Product / Supplier / Suggested units，并有 Shopfront 字段说明；Demo 42 天计划无缺交期横幅、两店无页面错误。详见 [lead-time detail session](../../../../test-sessions/2026-12-30-replenishment-lead-time-detail.md)；未执行本地/生产构建、业务写入、采购草稿或供应商主数据写入。

2026-12-30 后续提交 `fece8e24b338e6167830acef2a0d51a0d15d7773`（测试 fixture 修正 `50b9a2098898c68a31d00ecf804d67539bf5c969`）收紧供应商交期来源与确认：

- 删除启动时按采购日期推导交期的逻辑，改为幂等、仅加列的 schema 迁移，增加 `supplier.lead_time_source` / `lead_time_updated_at`。只有明确人工维护的 `MANUAL` 交期可计入保护期；非人工/旧值仍返回原始 `leadTimeSource` 作为证据，但有效 `leadTimeDays` 为 null，并带 `LEAD_TIME_MISSING`、`LEAD_TIME_UNCONFIRMED` 警告。采购日期或导入时间不再伪装成交期。
- 供应商编辑页对旧值/推导值要求操作者显式确认后才把该值作为人工交期发送；Shopfront 没有履约交期字段，账期天数或订单备注不能映射成交期。API 对显式提交的非空 `leadTimeDays` 视为人工输入，因此“确认”是 UI 守卫而非单独服务端令牌。
- 验证：定向 Java 21 测试 27/27 通过（ForecastIntegration 4、WorkspaceController 16、SupplierServiceTenantScope 7）；`npx tsx --test src/lib/replenishment-scenario.test.ts src/lib/supplier-lead-time.test.ts` 8/8 通过；`npm run typecheck` 通过；目标 ESLint 0 error、保留既有 effect warning。首次 `fece8e24` Dokploy 构建因两处 fixture 未设置 `lead_time_source=MANUAL` 失败，测试-only 修正 `50b9a209` 后 Dokploy `1. Done`（镜像构建阶段执行完整 `mvn -B clean verify`）。Demo/SKR 前端/后端运行版本均为 `50b9a209...`；authenticated 只读 API/浏览器检查（42 天覆盖）：Demo 10 个推荐 SKU / 126 件全部缺确认交期，横幅和 10 行明细与 API 一致；SKR 874 个商品中 580 个 `DERIVED_PO_DUE_DATE`、294 个 null，447 个推荐 SKU / 19,285 件全部缺确认交期，横幅和 447 行明细与 API 一致。此前 SKR 594 / 33,448 依赖未确认/推导交期；排除后为 447 / 19,285。详见 [lead-time provenance session](../../../../test-sessions/2026-12-30-replenishment-lead-time-provenance.md)；未做供应商编辑、采购草稿或任何业务写入，真实补足率和缺货改善未验证。

2026-12-30 后续提交 `d8365861d5c89ab6779eb357345b933de33523d8`（映射供应商回填修正 `aef18e8bd05d6370f88dbb6b6019f77b2020af02`）让建议量链条与缺交期审批责任可见：

- 计划商品增加 `demandShortfallQuantity`（P80 目标库存缺口，未做箱规/MOQ 取整）、`candidateOrderQuantity`（取整后的候选订单量，尚未应用行级数据/商业门禁）、`suggestedQuantity`（最终建议量），计划快照增加 `demandShortfallUnits` / `candidateOrderUnits`，页面 KPI、表格和详情算式使用同一口径。缺口和候选量不是新增建议，最终仍以 `suggestedQuantity` 为准。
- 因交期缺失或未确认而只按复核覆盖期计算的订单行标记 `coverageOnlyTarget=true`。采购草稿审批 DTO 增加 `acknowledgeMissingLeadTime`；只要提交行对应的计划商品 `coverageOnlyTarget=true`，审批服务要求显式确认（否则 40900），在草稿内部备注中写明缺交期确认，并持久化 `lead_time_acknowledged`、`lead_time_policy`、确认时间、行数和件数；审批历史读回 `leadTimeAcknowledgment` 对象。迁移幂等加列，旧记录默认未确认。采购草稿弹窗显示待确认 SKU/件数和要求，未勾选时 Create draft RFQ 禁用，取消勾选恢复禁用。`aef18e8b` 通过零售供应商按 id 接口回填映射供应商，确保已映射供应商能预选并让确认门禁真正可操作。
- 验证：定向 Java 21 测试 9 类 64/64 通过（fixture/mock JDBC），补货辅助测试 5/5，`npm run typecheck` 通过，目标 ESLint 0 error、6 条既有 effect warning。`aef18e8b` 首次自动部署 Cancelled（日志显示 Maven 已跑到 2275 tests / 0 failures / 0 errors / 4 skipped，属构建阶段取消而非测试失败），同一提交手动重新部署完成后 Dokploy `Done`；Demo/SKR 前端/后端运行版本均为 `aef18e8b...`（builtAt 前端 `2026-12-30T13:12:36.071Z`、后端 `13:12:34Z`）。
- Authenticated 只读核对（21 天覆盖，`2026-12-30T13:18:30.534Z`）：Demo 1,322 个商品，5 个推荐 SKU / 36 件，全部 `coverageOnlyTarget=true`，快照缺口 10.4 / 候选 67，草稿被 5,094 个库存映射异常阻断；SKR 676 个商品，237 个推荐 SKU / 5,715 件，全部 coverage-only，快照缺口 4,208.4 / 候选 6,230，草稿被 8 条无效快照阻断。两店页面缺口/候选/最终建议、缺交期文案与详情算式均与 API 一致。因线上草稿被数据质量门禁禁用，确认勾选/按钮启用逻辑通过仅修改响应 `draftEnabled=true` 的浏览器 fixture 验证；真实业务写入和线上审批持久化未执行。详见 [order transparency session](../../../../test-sessions/2026-12-30-replenishment-order-transparency.md)。

2026-11-04 已优化分群离线评测器显式模型路径，完整重跑 2,000 SKU、365 天、7/14/28 天及六模型，和既有分群报告逐字段一致。该优化只减少评测器开销，不改变预测策略。营业日评估已对 19 个 owner-confirmed 闭店日使用版本化日历；生产 forecast engine 仍不读取营业日历。详见[复跑 session](../../../../test-sessions/2026-11-04-forecast-evaluator-fast-path.md)和[分群报告](../../../../UAT_AI_FORECAST_SEGMENTED_2000SKU_2026-11-04.md)。

## 问题与下一步

| 问题 ID | 优先级 | 问题 | 状态 | 负责人 | 关闭条件 / 下一步 |
|---|---|---|---|---|---|
| AI-F01 | P0 | 已确认交期覆盖 0%，成本未可信 | OPEN | 采购/数据 owner 待指定 | 选择主要供应商试点 SKU，向供应商确认履约交期并按门店人工维护；只有 MANUAL 交期可计入保护期，不使用 Shopfront 账期、订单备注或不可靠的采购日期代理。 |
| AI-F02 | P0 | 原生历史不足且库存质量存疑 | OPEN | 库存/数据 owner 待指定 | 累计至少 28 个连续原生业务日并核查覆盖/缺口；修正异常范围后才形成生产缺货标签。历史研究无需等待未来采集。 |
| AI-F03 | P1 | 相对改善但绝对误差仍高 | OPEN | 算法 owner 待指定 | 按分群独立 holdout 达到预先定义的误差/Bias/安全/经营成本门槛，再提模型候选；不全店切换。 |
| AI-F04 | P1 | 全量冷读延迟与缓存效果待度量 | OPEN | 后端 owner 待指定 | 在固定 runtime 区分冷/热缓存，记录目录量、数据时间、P95、超时和重复请求；不把延长 timeout 当加速。 |
| AI-F05 | P1 | P80 缓冲是逐日预测区间宽度的启发式目标，未做覆盖率/缺货成本校准 | OPEN | 算法 owner 待指定 | 用固定门店/商品样本回测净需求、缺货删失和采购成本，Calibrate target service level 后再决定是否调权；当前不能对外宣称 80% 服务水平保证。 |
| AI-F06 | P1 | 浅层读取建议的线上点击与真实 SKR/SCA 数据验收仍待做 | OPEN | QA/数据 owner 待指定 | 部署后在两个真实门店只读打开补货页与详情，核对 shortReason、缺口、保护期、警告与库存覆盖行；不创建采购草稿、不写业务数据。 |
| AI-F07 | P1 | 在途库存修复尚未在真实 SKR/SCA 上核对 | OPEN | 后端/数据 owner 待指定 | 部署后在两个门店只读核对在途量、已订未收采购单与箱规/单品换算；覆盖原生采购和 Shopfront 导入行，确认不重复下单。 |
| AI-F08 | P1 | 缺交期确认/审批审计仅在 fixture/mock 验证，真实草稿写入与线上迁移后的持久化未验收 | OPEN | QA/后端 owner 待指定 | 在批准的测试环境创建含 coverage-only 行的补货草稿，核对缺确认被拒、显式确认后 SKU/件数/操作人与审计备注正确落库，并复查权限隔离；不写生产业务数据。 |
| AI-F09 | P1 | V2 `retail-data.v1` 契约与 Demo/SKR/SCA 只读质量基线已完成，但真实适配器回放和业务数据缺口修复未完成 | OPEN | 数据/算法 owner 待指定 | SCA 基线（2026-12-31）显示 13 项发现、forecast/replenishment 均为 `SHADOW`；SCA 需优先补齐供应商/价格/税/交期，SKR 需优先处理 451 个推导交期和 MOQ。下一步做最新只读导出的适配器回放、对比发现并按需下单 SKU 修复缺口，不写业务数据。 |
| AI-F10 | P1 | V2 M1 真实 Demo/SKR/SCA 8 窗口滚动基准已运行，但 P50 校准、分群门禁和模型晋升未完成 | OPEN | 算法/数据 owner 待指定 | 8 窗口（2026-11-11 至 12-30）SCA production WAPE 1.5054、P50 pinball 0.1925，零需求 P50 pinball 0.1279；Demo/SKR production WAPE 1.4006、P50 0.2102，零需求 0.1501。production 的 P80/P90 pinball 总体最好，但 P50/WAPE 仍弱。P50 减法不改变固定 P80 的目标/建议量，未采用。下一步定义按门店/分群的 P50 与分位校准、holdout 和晋升门禁，不从单一汇总胜出改生产模型或写业务数据。 |
| AI-F11 | P1 | V2 M2 已完成认证只读线上影子对照（默认前 2,000 SKU 与显式有界全目录），每日只读 worker 已接入摘要记录，worker-run registry 与 SKR/SCA/Demo 首轮持久化报告已只读核验，但运营接受、预测认证和交期确认未完成 | OPEN | 产品/数据 owner 待指定 | 2026-12-31 认证调用公网 `/v1/retail/...` 返回 HTTP 200：显式 `max_skus=50000` 时两店均 `forecastSkuLimit=50000`、跳过预测 0、未覆盖库存 0；SKR 全目录 10,130 个 SKU、canonical REORDER 244、建议 4,927 件、目标 18,082.3004；SCA 5,084 个 SKU、REORDER 159、建议 11,563 件、目标 11,707.5123。`readinessMode=SHADOW`、`draftAllowed=true` 与已确认交期均为 0；默认生产上限仍为 2,000，全目录仅为有界只读影子请求。`0e21790` 已为每日只读 worker 增加紧凑 `shadow_worker_run` 持久化与租户/门店范围读取 API；SKR `swr_ecef78c00624`、SCA `swr_e775d4b8c1ee`、Demo `swr_9b2f68ec1a32` 三店首轮实际报告均为 `OK`。下一步继续观察后续周期报告，并由运营逐项审阅差异、提供可核验 `MANUAL_CONFIRMED` 交期并完成预测认证；在此之前不自动改 POS 补货规则、不建草稿或采购单。 |
| AI-F12 | P1 | V2 补货建议到 POS 采购草稿的交接 POS 端代码已实现（显式批准、摘要校验、审计、幂等草稿 RFQ），但 flag 默认关闭，未部署验收或启用，采购/收据/效果回收仍未实现 | OPEN | 产品/后端 owner 待指定 | V2 的 `execute_recommendation` 已固定拒绝本地采购单，`GET /v1/recommendations/{id}/replenishment-handoff` 返回门禁校验后的只读 handoff（需 `APPROVED`、门店 `EXECUTABLE`、可草稿 `REORDER` 行）。POS `ac58bcd0` 已新增 `origin=AI_V2` 的原生 POS 审批分支（`app.ai.retail.handoff-approval-enabled` 默认 false → 40900，管理员+`stock.replenishment`，重取并校验摘要、只建 `OPEN` 未发送草稿 RFQ、同事务审计、幂等与防重复）；本地 fixture/service 测试 53 通过。尚未在真实数据/批准测试环境端到端验收，生产仍关闭；下一步仅在批准测试环境由 owner 启用并核对真实 READY 映射、审批、草稿写入与审计，不绕过 V2 交期/预测门禁；采购确认/收据/效果回收另立切片，不写生产业务数据。 |

| AI-F13 | P0 | 三店已确认交期覆盖仍为 0，交期确认待办已可只读查看，POS 导出与 AI 适配器已透传来源、补货页已有交期缺口面板，但供应商主数据尚未人工确认 | OPEN | 采购/供应商/数据 owner 待指定 | 使用 `GET /v1/data/lead-time-backlog` 或 POS `ac58bcd0` 的只读代理/补货页“未确认交期供应商”面板审阅 SKR/Demo/SCA 的未解决供应商和条款，优先处理最近 90 天已售条款；由 owner 在 POS 供应商主数据（`/suppliers/{id}/edit`）核验后人工确认，禁止把派生/未知值直接抄成确认。POS `a74880b9` 与 AI `954bf6e` 已让 `lead_time_days`/`lead_time_source` 跨只读导出与适配器保留，但实测仍 0 确认；POS `ac58bcd0` 仅新增只读映射与面板，不写交期。待下一 worker 周期核验显式来源；确认后重跑 readiness/shadow 并核对门禁变化；本项关闭需真实确认证据，不写生产业务数据。 |

## 验证闭环

问题状态默认为 OPEN。先确定输入与复现证据，再冻结修复 SHA，补负向回归并做适用环境验收；缺 runtime/真实数据时只关闭源码或 fixture 子问题。当前事实依据见[validation](validation.md)。

## 迭代策略

先修数据与安全，再改功能正确性，最后按固定对照比较体验、延迟、成本和经营结果。每次更新本页及[测试索引](../../../../TEST_REPORT_INDEX.md)；需要架构取舍时新增 ADR。禁止为了改变状态文字而重写历史证据。
