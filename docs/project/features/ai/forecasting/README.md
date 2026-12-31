# 销量预测与补货

更新日期：2026-12-31。功能 ID：CAP-AI-FORECAST。负责人：forecasting 模块 owner 待指定。

## 目标与入口

识别未来供需风险，给出带原因、置信度和数据缺口的补货审阅清单。

技术类型：统计时序预测 + 规则决策 + 数据质量门禁。用户/接口入口：/stock/replenishment；`GET /api/replenishment/plan`（`coverageDays`、`mode`、`scope`、`detailProductId`）。`/api/ai/forecast/sales`、`/risks` 是同域其他预测接口。

## 当前能力与状态

只读销售/库存采集、每日快照、Python 多候选模型、逐商品选模、滚动/分群回测、风险与建议、紧急风险筛选均有实现。当前补货工作区的读取与建议路径使用 Orithos 数据，不读取 Odoo；Odoo 仅作为已弃用域的历史文档出现。只读快照与模拟成本不能作为真实缺货或经营收益。

2026-12-30 候选 `fc7ea89948d6139a28861250f9d71b4687160ba8` 增加：可解释的保护期（复核覆盖 + 已记录交期）建议、P80 不确定区间缓冲、商业数据阻断仅作用于真正需要下单的行、负库存不再静默归零，以及卡片简略原因和详情抽屉“Why this recommendation”。已实现并有本地 fixture 验证；生产线上验收与真实单据核对待后续，自动采购仍未放开。

2026-12-30 后续代码提交 `5ae0ccd3ad03196e19f19e4308d8cd3bc061ea2f` 统一在途库存口径：不再读取未维护的 `product_inventory.on_order`，改为汇总未完成供应商采购单的剩余数量；原生采购行从箱换算为单品单位，Shopfront 导入行保持单品单位，并排除非采购单和已收货/取消单据。工作区、快照、预测风险与 shadow 读取共用该口径。本地 9 个定向测试类 54/54 通过；真实 PostgreSQL 执行、SKR/SCA 只读核验和业务写入均未在本轮进行。

2026-12-30 后续提交 `b6c41a299bcd77113c1538645b0e90875f5e166a`（UI 规范对齐 `ed982d65bc6a27ff1b2ee32c1d81cbb4e4e5b587`）把缺交期横幅扩展为可展开的受影响 SKU 明细表（商品、供应商、当前建议件数），并明确 Shopfront 供应商记录没有履约交期字段，缺失值保持空白而不是猜测。两店只读浏览器检查确认 SKR 42 天计划显示 157 个缺交期 SKU / 5,898 件、明细 157 行，Demo 无缺交期提醒；本轮未改后端、模型或采购门禁。

2026-12-30 后续提交 `fece8e24b338e6167830acef2a0d51a0d15d7773`（fixture 修正 `50b9a2098898c68a31d00ecf804d67539bf5c969`）要求只有人工确认的 `MANUAL` 供应商交期才计入保护期：删除启动时按采购日期回填，新增来源字段和幂等仅加列迁移；未确认/推导值有效交期返回 null 并显示在缺交期横幅与明细中，供应商编辑页需显式确认后才把旧值作为人工交期发送。定向 Java 21 测试 27/27、UI 辅助测试 8/8、Dokploy 部署 Done；Demo/SKR 运行版本均为 `50b9a209`，42 天只读核对中 Demo 10/126 件、SKR 447/19,285 件全部缺确认交期，横幅/明细与 API 一致。未做供应商编辑或业务写入。

2026-12-31 补充 SCA 真实只读基线（AI-services 源码 `c1ab20f...`，仅数据与文档）：`sca.orithos.com.au` 是活跃门店，此前口头检查漏掉。SCA 21 天计划建议 378 SKU / 10,590 件、263 个数据缺口，交期确认 0 / 推导 2 / 未知 639；5,084 活跃商品中 3,295 缺供应商、593 缺正售价。103 天滚动基准 WAPE 1.4661、P50 pinball 0.1930，差于零需求基线；P80/P90 pinball 较好但非校准服务水平。SCA、SKR、Demo 的 forecast/replenishment 均为 `SHADOW`，不自动采购。详见[进展与问题](progress.md)与[验证](validation.md)。

2026-12-31 认证只读线上 shadow（AI-services 源码 `4416c54...`，无应用代码变更）：通过公网网关 `/v1/retail/replenishment/shadow-compare`（服务令牌、`X-Orithos-Tenant`、`X-Orithos-Store: main`）对 SKR/SCA 各评估需求排序前 2,000 个 SKU，HTTP 200；readiness 两店均为 `forecast=ADVISORY`、`replenishment=SHADOW/BLOCKED`（`lead_time_coverage`），报告为 `SHADOW_ONLY`/`productionGate=false`，canonical `draftAllowed=true` 为 0。SKR/SCA 的 canonical REORDER 为 243/159、建议件数 4,903/11,563、目标库存 18,036.6632/11,707.5123，legacy 建议件数为 1,748/9,294；跳过预测 SKU 为 8,130/3,084。这里只比较前 2,000 SKU，不是完整目录、预测质量或运营接受，没有业务写入。详见[认证线上 shadow session](../../../../test-sessions/2026-12-31-retail-platform-live-shadow-skr-sca.md)。

2026-12-31 SQLite 迁移前经验证备份（AI-services 源码 `70c09a4...`，POS 仅文档）：`retail_platform/store/migrate_sqlite_to_postgres.py` 新增 `backup_sqlite_database(source_path, backup_path)` 与 CLI `--backup-to PATH`，无需目标 URL、互斥 `--preflight`/`--verify`；源库只读并记录完整性/版本/表列/行数/顺序无关摘要，拒绝覆盖已有路径或与源同路径，经 SQLite backup API 新建备份后只读重开并要求与源快照完全一致，成功返回 `BACKUP_VERIFIED`，失败仅清理本次新建备份。它是备份原语，不是原地恢复、轮换或切库。一次性 PostgreSQL 17.11 下定向仓储测试 21 passed、完整离线 214 passed；Dokploy 精确提交部署 Done、`/healthz` 200 UP。线上环境未改动，仍使用 SQLite；没有真实数据卷备份、恢复/切换/回滚演练或业务写入。详见[进展与问题](progress.md)、[验证](validation.md)与[备份 session](../../../../test-sessions/2026-12-31-retail-platform-verified-sqlite-backup.md)。

2026-12-31 SQLite 经验证的恢复原语（AI-services 源码 `aa189d6...`，POS 仅文档）：`retail_platform/store/migrate_sqlite_to_postgres.py` 新增 `restore_sqlite_backup(backup_path, target_path)` 与 CLI `--restore-to PATH`，无需目标 URL、互斥 `--backup-to`/`--preflight`/`--verify`；备份库只读并记录完整性/版本/表列/行数/顺序无关摘要，拒绝同路径或任何已存在目标，以独占新建文件通过 SQLite backup API 恢复后只读重开要求与源备份快照完全一致，成功返回 `RESTORE_VERIFIED`，失败仅清理本次新建目标。它是恢复到新路径的原语，不是原地恢复、线上数据卷替换、轮换或切库。一次性 PostgreSQL 17.11 下定向仓储测试 25 passed、完整离线 203 passed / 15 skipped；Dokploy 精确提交部署 Done、`/healthz` 200 UP。线上环境未改动，仍使用 SQLite；没有真实数据卷备份/恢复、切换/回滚演练或业务写入。详见[进展与问题](progress.md)、[验证](validation.md)与[恢复 session](../../../../test-sessions/2026-12-31-retail-platform-verified-sqlite-restore.md)。

2026-12-31 SQLite→PostgreSQL 迁移后只读对账校验（AI-services 源码 `e94015b...`，POS 仅文档）：`verify_sqlite_to_postgres(source_path, database_url)` 独立重读源 SQLite 完整性/版本/表列/行数/摘要，并以 PostgreSQL `REPEATABLE READ READ ONLY` 快照比较表列集合、逐表行数和顺序无关 SHA-256 行摘要，返回 `VERIFIED_MATCH` 或 `VERIFIED_MISMATCH`（不复制、不修复）；CLI `--verify` 与 `--preflight` 互斥，差异/结构错误退出 1，错误脱敏。一次性 PostgreSQL 17.11 仓储测试 16 passed，完整离线 209 passed；`e94015b` 已部署 Done 且 `/healthz` HTTP 200 UP。部署仍为 SQLite，未执行生产迁移、切换/回滚或真实数据复制对账，也没有公共 HTTP 路由。详见[迁移后对账 session](../../../../test-sessions/2026-12-31-retail-platform-migration-postcopy-verify.md)。

2026-12-31 SQLite→PostgreSQL 迁移前源库完整性预检（AI-services 源码 `440e754...`，POS 仅文档）：`preflight_sqlite_migration(source_path)` 只读检查 `PRAGMA integrity_check`、`user_version=1` 和各表行数，无需目标 URL、不写数据；CLI `--preflight` 可先做源库预检，损坏/不可读源库返回脱敏错误并退出 1。真正复制前也执行同一完整性检查并在报告中记录 `source_integrity_check=ok`。本地离线预检 3 passed、一次性 PostgreSQL 17.11 仓库测试 12 passed、完整离线 205 passed；`440e754` 已部署 Done，外部 `/healthz` HTTP 200 UP。实际部署仍为 SQLite，未运行生产迁移/切换/回滚或真实数据复制演练，也没有新增 HTTP 路由。详见[迁移预检 session](../../../../test-sessions/2026-12-31-retail-platform-migration-preflight.md)。
2026-12-31 认证线上 shadow 全目录（AI-services 源码 `0e30dcbf...`，有界只读覆盖）：shadow 接口新增可选 `max_skus`（1..50,000），本次显式传入 50,000 并报告 `forecastSkuLimit=50000`、`forecastSkippedSkuCount=0`、`inventoryUncoveredSkuCount=0`；SKR/SCA 分别比较并变更 10,130/5,084 个 SKU，canonical REORDER 为 244/159、建议件数 4,927/11,563、目标库存 18,082.3004/11,707.5123。readiness 仍为 `forecast=ADVISORY/PARTIAL`、`replenishment=SHADOW/BLOCKED`（`lead_time_coverage`），`draftAllowed=true` 与已确认交期均为 0；没有模型晋升或业务写入，租户 runtime-SHA 未核验。默认生产上限仍为 2,000；全目录是本次显式有界的只读请求，前 2,000 快照保留为历史证据。详见[全目录 shadow session](../../../../test-sessions/2026-12-31-retail-platform-full-catalogue-shadow-skr-sca.md)。

2026-12-31 每日只读 shadow worker 记录 V2 策略对照摘要（AI-services 源码 `47cb1fe55aba32a723b704c3b8490f2563114351`，POS 仅文档）：`retail-shadow` 在最终 readiness 后调用只读 `/v1/replenishment/shadow-compare`，只保留 top-level 元数据与 aggregate `summary`，不保留逐 SKU 明细；配置 `SHADOW_POLICY_COMPARE`（默认 true）、`SHADOW_POLICY_COVERAGE_DAYS`（默认 21）、可选 `SHADOW_POLICY_MAX_SKUS`（compose 默认 50000），失败隔离为 `FAILED`/`UNEXPECTED` 不影响当日导出等步骤，不调用任何写入接口。定向 10 passed、完整离线 180 passed、compileall 与 diff 检查通过；Dokploy `orithos`/`production`/`ai-services` 对精确提交显示 Done，外部 `/healthz` HTTP 200 UP。尚未核验计划 worker 实际产生的 report 或租户 runtime-SHA，也没有模型晋升、供应商/交期编辑、草稿、采购单或业务写入。详见[每日 worker shadow session](../../../../test-sessions/2026-12-31-retail-platform-worker-policy-shadow.md)。

2026-12-31 只读补货建议后销售观察（M4，SKR / SCA / Demo，AI-services 源码 `5ffb211468250737a12dbf36223b52bc0c08c912`，POS 仅文档）：新增只读 `GET /v1/evaluation/replenishment-outcomes?store_id=...&limit=...`，仅统计持久化的补货 `REORDER` 且建议件数为正的行，在建议 `as_of` 后的 7/28 天观察有记录的销售；无覆盖或未开始的时间窗保持 `PARTIAL` / `NOT_STARTED` 等明确状态，不把缺失销售当零。报告 `replenishment_recommendation_outcomes_v1` 固定 `OBSERVATIONAL_ONLY` / `productionGate=false`，不代表采纳、因果、毛利、节省或服务率。本地 5 个定向测试、完整离线 185 passed；Dokploy 对精确提交部署 `kiEgp2PJbgkW7TSrgDxtS` Done，`/healthz` 200 UP。认证只读线上调用三店 HTTP 200，返回最新 5 条建议共 494 / 1,015 / 550 个可观察行，暂无完整 7/28 天窗口；无业务写入。详见[建议后观察 session](../../../../test-sessions/2026-12-31-retail-platform-replenishment-outcomes.md)。

2026-12-31 V2 采购执行归属边界与只读 POS 草稿交接（AI-services 源码 `c378acc95992f13fe6b08b29ee400be2785485b2`，POS 仅文档）：删除 V2 本地创建采购单的 `execute_recommendation` 旁路与 `RETAIL_PLATFORM_ALLOW_EXECUTION` 开关，执行调用始终返回 `Conflict` 并指向 POS ownership；新增只读 `GET /v1/recommendations/{recommendation_id}/replenishment-handoff`，仅对已批准、门店 `EXECUTABLE` 且存在可草稿 `REORDER` 行的补货建议返回 `replenishment_draft_handoff_v1`（`execution_owner=pos-api`、`requires_pos_approval=true`、`transmitted=false` 和明细），不持久化草稿、不调用 POS、不写采购单/收据/审计。本地定向 9 passed、完整离线 186 passed；Dokploy 对精确提交 Done，`/healthz` UP；认证只读线上查询建议 HTTP 200，对现有补货建议调用新交接路由三店均 HTTP 409（批准前被门禁拒绝，证明路由已部署）。POS 尚未消费该合同，未核验租户 runtime-SHA，无批准/草稿/采购或业务写入。详见[POS 草稿交接 session](../../../../test-sessions/2026-12-31-retail-platform-pos-draft-handoff.md)。

2026-12-31 每日只读 shadow worker 运行报告注册表（AI-services 源码 `0e217902e3ac042efae1832cc31f3168c63eacdd`，POS 仅文档）：新增 `shadow_worker_run` 持久化表和 `POST/GET /v1/shadow-worker/runs`。记录要求凭据租户/门店范围、写角色、版本精确匹配、无顶层 `lines`、JSON 可序列化且不超过 512,000 字节；`policy_shadow.status` 为 `OK`/`DISABLED` 时为 `OK`，其余为 `PARTIAL`。worker 只持久化紧凑报告，失败隔离为 `worker_report.status=FAILED`，不影响每日导出/同步/建议周期。本地定向 15 passed、完整离线 191 passed；Dokploy 对精确提交 Done，`/healthz` HTTP 200 UP。认证只读 `GET /v1/retail/shadow-worker/runs?store_id=main&limit=3` 读到 SKR 实际启动周期 `swr_ecef78c00624`（10,130 个比较 SKU，canonical 建议 5,108 vs legacy 1,907 件）与 SCA `swr_e775d4b8c1ee`（5,084 个，13,076 vs 11,095 件），均为 `OK`、`SHADOW_ONLY`、`readinessMode=SHADOW`、`draft_ready=0`；Demo 随后读到实际启动周期 `swr_9b2f68ec1a32`（10,130 个比较 SKU，canonical 建议 5,140 vs legacy 1,970 件，`draft_ready=0`）。这已证明三店持久化读取链路，但预测认证/数据 gate 仍阻断，且无运营接受、POS 草稿/采购、租户 runtime-SHA 或业务写入。详见[worker 运行报告 session](../../../../test-sessions/2026-12-31-retail-platform-worker-run-registry.md)。

2026-12-31 只读供应商交期确认待办（AI-services 源码 `d8c6b297a7e18726ce062fd2bfd201d0aff867b1`，POS 仅文档）：新增只读 `GET /v1/data/lead-time-backlog?store_id=...&limit=...`，按租户/门店列出仅 ACTIVE 商品的供应商条款、未解决条款数、最近 90 个门店销售日的已售未确认条款和每供应商最多 5 个示例 SKU；只有正值且来源为 `MANUAL`/`MANUAL_CONFIRMED` 才算 `CONFIRMED`，其他正值为 `UNCONFIRMED`，非正值为 `MISSING`，不会自动确认或写供应商主数据。本地定向 1 passed、完整离线 192 passed；Dokploy `orithos`/`production`/`ai-services` 部署 `Esg17iM22QpcXPDVsR4RA` 对精确提交 Done，`/healthz` HTTP 200 UP。认证只读三店 HTTP 200：SKR/Demo 各 108 个供应商/108 未解决（97 `UNCONFIRMED`、11 `MISSING`；13,826 条款、0 已确认、4,328 已售条款均未解决），SCA 36 个供应商/36 未解决（2,114 条款、0 已确认、1,091 已售条款均未解决）。无交期确认、供应商编辑、POS 草稿/采购/收据、预测认证、模型晋升或业务写入。详见[交期确认待办 session](../../../../test-sessions/2026-12-31-retail-platform-lead-time-backlog.md)。

2026-12-31 POS → AI 供应商交期来源透传（POS 源码 `a74880b961d0e7b9067ec914d5c8a2fb32f8033e`，AI-services 源码 `954bf6e4751a54687af83e23b7890b5e616db375`）：POS native-data 商品导出新增 `lead_time_days` 与 `lead_time_source`，AI `orithos_export` 在原始供应商条款中保留显式来源（显式 unknown/null 不回退默认或 PO 推导）。本地 POS 定向 95 tests 通过、AI 定向 10 passed、完整离线 193 passed；Dokploy AI 对精确提交 Done，POS 三店前后端 runtime SHA 均为 `a74880b9`。只读导出 SKR 前三页 1,607 个 / SCA 357 个供应商关联均含两个字段，但已确认交期仍为 0，readiness 仍 `SHADOW/BLOCKED`；AI 重部署后下一 worker 周期尚未核验，无交期确认或业务写入。详见[provenance session](../../../../test-sessions/2026-12-31-retail-platform-lead-time-provenance.md)。

已实现（主分支基线）；E-RO / E-URGENT 有旧 runtime 线上只读验证；E-FC730 为研究回测，生产模型质量与自动采购准入未通过。

2026-12-31 retail-platform 可选 PostgreSQL 持久化后端（AI-services 源码 `0cadd7215a67be985e46de835891562755adaf63`，POS 仅文档）：`Repository` 支持可选 `database_url`，`RETAIL_PLATFORM_DATABASE_URL` 选择 PostgreSQL，未设置保留 SQLite；Compose 透传可选变量。部署栈仍使用 SQLite，未进行生产 PostgreSQL 切换或数据迁移；RLS、按租户分库、连接池、备份/恢复演练及对账回滚仍未实现。一次性本地 PostgreSQL 17.11 定向 5 passed；设置测试 URL 的完整离线 `pytest tests eval/test_report_manifest.py` 198 passed（未设置为 193 passed / 5 skipped），compileall 与 diff 检查通过。Dokploy `ai-services` 部署 `QXJnM9rHK6tE2knIZS0NW` 对精确提交 Done，`/healthz` 200 UP；未核验租户/worker 实际后端或 runtime-SHA，无业务写入。详见[PostgreSQL 后端 session](../../../../test-sessions/2026-12-31-retail-platform-postgresql-repository.md)。

2026-12-31 retail-platform 经验证的 SQLite → PostgreSQL 数据迁移工具（AI-services 源码 `eee4d52aa8c0e68a5553ae2917bbcce69b83106b`，POS 仅文档）：新增 `retail_platform/store/migrate_sqlite_to_postgres.py` 函数与 CLI，操作者需停写并备份，源库只读且要求 `user_version=1`，目标表必须为空且列匹配，源表加锁后单事务复制除 `schema_meta` 外的全部表，校验行数和不依赖顺序的 SHA-256 行摘要，结果 `COPIED_AND_VERIFIED`，失败回滚；不自动切换或回退，错误不泄露数据库 URL。本地 PostgreSQL 17.11 定向 9 passed，完整离线 202 passed，compileall 与 diff 检查通过。Dokploy `ai-services` 部署 `qVhCZyzLL1mMqswJIuMJ_` 对精确提交 Done，`/healthz` 200 UP；部署环境未设置 `RETAIL_PLATFORM_DATABASE_URL`，仍为 SQLite，没有生产迁移/切换或业务写入，也没有核验租户 runtime-SHA。详见[PostgreSQL 迁移 session](../../../../test-sessions/2026-12-31-retail-platform-postgres-migration.md)。

## 验证与效果

E-FC730：730 天、500 个高销量商品，7/14/28 天回测，间歇需求 TSB 相对基线改善 11.6%/11.3%/10.3%，但 WAPE 为 1.404/1.408/1.442，全部绝对门失败。研究未接可信缺货、原生库存、交期和实际采购成本。E-RO 原生快照仅 Demo 2 天、SKR 3 天，交期覆盖均为 0%。E-URGENT 已记录风险筛选 UI 的历史部署验证，但不开放自动采购。

## 阅读路径

[设计与实现](design.md) · [验证方法与证据](validation.md) · [进展与问题](progress.md) · [AI 全景](../README.md)
