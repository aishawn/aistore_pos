# 销量预测与补货：验证与效果

更新日期：2026-12-30。本页区分本地 fixture 验证、部署身份/只读线上核对和历史离线研究；补货页面 authenticated 只读浏览器核对已有记录，线上业务写入仍 NOT RUN。

## 2026-12-30 供应商交期来源与确认（`fece8e24...` / `50b9a209...`）

- 功能提交 `fece8e24b338e6167830acef2a0d51a0d15d7773` 与 fixture-only 修正 `50b9a2098898c68a31d00ecf804d67539bf5c969`：删除启动时按采购日期推导交期的回填，改为幂等仅加列迁移（`lead_time_source`、`lead_time_updated_at`）；补货只接受 `MANUAL` 来源，非人工/旧值有效交期为 null，同时保留原始 `leadTimeSource` 并返回 `LEAD_TIME_MISSING`/`LEAD_TIME_UNCONFIRMED`。供应商编辑 UI 要求显式确认后才把旧/推导值作为人工输入发送；API 将显式提供的非空值视为人工输入。Shopfront 无履约交期字段，账期天数和备注不映射为交期。
- 本地定向验证（2026-12-30，Java 21.0.12.1、Maven 3.9.6）：`ReplenishmentForecastIntegrationTest`、`ReplenishmentWorkspaceControllerTest`、`SupplierServiceTenantScopeTest` 共 27/27 PASS（4 + 16 + 7；0 failure/error/skipped）；测试为 fixture/mock JDBC，不访问生产库、不写业务数据。`fece8e24` 首次部署时全量构建因两处 fixture 漏 `lead_time_source=MANUAL` 失败，`50b9a209` 仅修测试 fixture；随后 Dokploy `1. Done`（`pos-api/Dockerfile` 镜像构建阶段执行完整 `mvn -B clean verify`）。
- UI 定向：`npx tsx --test src/lib/replenishment-scenario.test.ts src/lib/supplier-lead-time.test.ts` 8/8 PASS；`npm run typecheck` PASS；目标 ESLint 0 errors、保留既有 `react-hooks/set-state-in-effect` warnings。未运行本地应用构建（owner 无本地构建约束）。
- 部署/线上只读核对：Demo/SKR `/api/public/version` 在检查时均报告 frontend/backend `50b9a2098898c68a31d00ecf804d67539bf5c969`（builtAt 前端 `2026-12-30T11:07:01.439Z`、后端 `2026-12-30T11:07:01Z`）。Authenticated headless Chrome/Playwright 以 GET 只读打开 `/stock/replenishment?coverageDays=42` 并核对 `/api/replenishment/plan`（`2026-12-30T11:11:40.222Z`）：Demo 1,328 个计划商品中来源全为 null，10 个推荐 SKU / 126 件全部缺确认交期，横幅显示 “Supplier lead time is not confirmed for 10 recommended SKUs (126 units).”，展开 10 行且与 API 一致。SKR 874 个商品来源 580 个 `DERIVED_PO_DUE_DATE`、294 个 null，推荐 447 SKU / 19,285 件全部缺确认交期，横幅显示 447 SKU / 19,285 件，展开 447 行且与 API 一致；`nonManualWithLeadDays=0`、`manualWithoutLeadDays=0`。此前 SKR 42 天 594 SKU / 33,448 件依赖未确认/推导交期；排除后为 447 / 19,285，证明此变更移除了未确认的额外交期天数，而非固定推荐承诺。
- 适用边界：只证明了当时快照的 API/页面一致性、非人工交期被排除和确认 UI/回归；未编辑供应商主数据、未创建采购草稿/采购单、未写库存，未验证真实补货服务水平、缺货率或采购收益。完整证据见 [lead-time provenance session](../../../../test-sessions/2026-12-30-replenishment-lead-time-provenance.md)。

## 2026-12-30 缺交期 SKU 明细与 Shopfront 字段说明（`b6c41a29...` / `ed982d65...`）

- 功能提交 `b6c41a299bcd77113c1538645b0e90875f5e166a` 与 UI token 对齐提交 `ed982d65bc6a27ff1b2ee32c1d81cbb4e4e5b587` 只改补货页/情景辅助函数/其测试：缺交期横幅可展开受影响 SKU 明细（商品、供应商、建议件数），说明 Shopfront 供应商记录没有履约交期字段，缺失值不猜测；同时按 UI 语义 token 和可访问表头整理样式。没有后端/API/数据库/预测模型/采购门禁改动。
- 本地验证（2026-12-30）：`npx tsx --test src/lib/replenishment-scenario.test.ts` 5/5 PASS（新增第 5 项：记录为 0 的交期视为已知；库存覆盖行不触发缺交期审查）；`npm run typecheck` PASS；目标 ESLint 检查 `OdooReplenishmentPage.tsx`、`replenishment-scenario.ts`、`replenishment-scenario.test.ts` 为 0 errors、5 条既有 `react-hooks/set-state-in-effect` warning（effect 行 278/407/456/482/520）。未运行 Next 生产构建（owner 无本地构建约束）。
- 部署/线上只读核对：Demo/SKR `/api/public/version` 在代码部署探针均报告 frontend/backend `ed982d65bc6a27ff1b2ee32c1d81cbb4e4e5b587`；builtAt 前端 `2026-12-30T10:23:17.854Z`、后端 `2026-12-30T10:23:17Z`。Authenticated headless Chrome/Playwright 以 GET 只读打开 `/stock/replenishment?coverageDays=42`：两店均加载到 KPI；SKR 显示缺交期横幅“Supplier lead time is missing for 157 recommended SKUs (5,898 units).”，展开 `View affected SKUs (157)` 后 `details.open=true`、表格 157 行，表头 Product / Supplier / Suggested units，横幅文案包含 “Shopfront's supplier record has no fulfilment lead-time field”；Demo 42 天计划无缺交期横幅；两店无页面错误。只读检查不创建草稿、采购单或预留，不写库存。
- 适用范围与限制：SKR 的计数是本次读取时点的动态计划值（同日早先读取为 5,880 件，本次为 5,898 件），证明的是当时页面/API 快照，不是固定库存或采购承诺；Shopfront 供应商查询没有履约交期字段，账期 `defaultDaysUntilDue` 不能当交期，缺失值继续按覆盖期计算且不添加交期天数。未做业务写入、供应商主数据修改或真实补货效果/服务水平评估；完整 session 见 [lead-time detail session](../../../../test-sessions/2026-12-30-replenishment-lead-time-detail.md)。

## 2026-12-30 覆盖情景对比与交期缺口 UI（`c778e39f...`）

- 前端定向测试 `npx tsx --test src/lib/replenishment-scenario.test.ts`：4/4 PASS，覆盖已有 SKU 的件数/成本差、新增/不再需要 SKU 的拆分、缺成本行不编造成本，以及缺失交期汇总只统计正数建议与唯一供应商。
- `npm run typecheck` PASS；目标 ESLint 0 error，保留 4 条原有 `react-hooks/set-state-in-effect` warning，并新增 1 条同规则的辅助情景请求 effect warning。未运行 Next 生产构建（owner 无本地构建约束）。
- 部署/线上只读核对：Demo/SKR 前端/后端运行版本均为 `c778e39fa6345b76228bcf2a753bd1f0e5b1c1a5`（builtAt `2026-12-30T08:18:18Z` / `08:18:17Z`）。Authenticated headless Chrome/Playwright 以 GET 只读打开 `/stock/replenishment?coverageDays=42`，两店均显示“Coverage impact: 42 days vs 21 days”和 KPI 标签，42/21 天 API 均 HTTP 200、无失败响应。Demo：42 天 10 READY SKU / 126 件，对 21 天 6 / 42 件（+84 件，新增需求 4 SKU / +84 件，已记录成本估算 +AUD 537.59，跨 4 条变更行；缺失交期 0，无横幅）。SKR：42 天 594 / 33,448 件，对 360 / 17,301 件（+16,147 件，新增需求 234 SKU / +4,216 件，已有 271 SKU 增加 / +11,931 件，已记录成本估算 +AUD 90,048.72，跨 505 条变更行；缺失交期 157 SKU / 5,880 件，对基线 85 / 1,982 件）；缺失交期横幅文案与 `/suppliers` 链接可见。只读核对未创建草稿、采购单或预留，也未写库存。
- 该提交只改 4 个 UI 文件，不改后端、数据库、预测模型或采购草稿门禁；未运行 `mvn -B clean verify`（本提交无后端改动），未运行本地生产构建，未做业务写入。详见 [coverage scenario session](../../../../test-sessions/2026-12-30-replenishment-coverage-scenarios.md)。
- 适用范围：情景对比只是所选覆盖的建议量与已记录成本参照，不是供应报价、到岸毛利、缺货收益或采购承诺；21 天是固定比较基线，不是系统重新推荐的门店策略。

## 2026-12-30 在途库存口径候选（`5ae0ccd3...`）

- 后端定向 Maven（Java 21.0.12.1、Maven 3.9.6）：`OpenOrderStockQueryTest`、`ReplenishmentWorkspaceControllerTest`、`ReplenishmentForecastIntegrationTest`、`ReplenishmentDecisionEngineTest`、`InventoryDailySnapshotServiceTest`、`ForecastRiskServiceTest`、`ReplenishmentDecisionShadowControllerTest`、`RetailShadowServiceTest`、`RetailShadowMapperTest` 共 54/54 PASS，0 failure/error/skipped。覆盖共享 CTE/join、禁止旧 `product_inventory.on_order` 读取、工作区 SQL 映射及既有补货/风险/shadow 行为；新增 SQL 测试是字符串契约断言，未在 PostgreSQL 执行。
- `git diff --check` PASS（仅 LF→CRLF 提示）。本轮无前端改动，因此复用了上一轮 `npm run typecheck`/ESLint 结果，不把其算作本提交的 UI 验证。
- 部署/线上读取身份与实际门店数据：Demo/SKR 前端/后端运行版本为 `edda40e1`（包含代码提交 `5ae0ccd3`）。authenticated 只读核对通过：两店 `/api/replenishment/plan`、报告、简版摘要与页面 KPI 一致（Demo 6 个 READY SKU/42 件、SKR 359/17,269 件）。SKR 的 1 张 OPEN 采购单有 1 箱未收，但其商品不在当前补货计划内；4 张 SENT 采购单均已收齐，计划内商品的在途值与采购单核对无差异（均为 0），因此本样本没有验证到正数在途减少建议数量。
- 适用范围与限制：判定依赖采购写入和 Shopfront 导入的单位契约；测试未证明 PostgreSQL 语法/权限、正数在途线上场景、缺货率或采购成本改善。authenticated 浏览器点击验收、完整构建和业务写入仍 NOT RUN；详见 [on-order session](../../../../test-sessions/2026-12-30-replenishment-on-order.md)。

## 2026-12-30 补货建议可信度候选（`fc7ea899...`）

- 后端定向 Maven（Java 21.0.12.1、Maven 3.9.6）：`ReplenishmentDecisionEngineTest`、`ReplenishmentWorkspaceControllerTest`、`ReplenishmentForecastIntegrationTest` 共 22/22 PASS；覆盖保护期公式（7+2）、P80 缓冲（3/day P50、4/day P80 → 9 天目标 36）、箱规/MOQ 正数取整、缺失交期披露且不阻断、缺失成本/售价/负毛利的加价门禁只作用于有缺口行、零需求/库存覆盖行不进入 REVIEW、负库存不 silent clamp、草稿阻断文案。测试使用 fixture/mock JDBC，不访问生产数据库、不写销售/库存/采购。
- 前端 `npm run typecheck` PASS；目标 ESLint 0 error、4 条仅存在于原有 `OdooReplenishmentPage.tsx` effect 的 warning（275/399/448/466 行）。未运行 Next 生产 build（owner 无本地构建约束）；因此卡片/详情交互的浏览器像素级验收仍 NOT RUN。
- 部署/线上读取身份与 authenticated UI：以 `docs/test-sessions/2026-12-30-replenishment-order-trust.md` 的推送后 `/api/public/version` 记录为准；该记录只证明版本身份，不能替代真实 SKR/SCA 补货页面验收。
- 适用的测试范围与限制：建议公式变化属本地 fixture 正确性验证；P80 缓冲尚未证明覆盖率、缺货率或持有成本改善；交期、成本和库存快照的底层数据覆盖率仍是外部数据质量问题，不由本次代码修复宣称关闭。

## 最近适用结果

E-FC730：730 天、500 个高销量商品，7/14/28 天回测，间歇需求 TSB 相对基线改善 11.6%/11.3%/10.3%，但 WAPE 为 1.404/1.408/1.442，全部绝对门失败。研究未接可信缺货、原生库存、交期和实际采购成本。E-RO 原生快照仅 Demo 2 天、SKR 3 天，交期覆盖均为 0%。E-URGENT 已记录风险筛选 UI 的历史部署验证，但不开放自动采购。

2026-11-04 复跑 365 天、2,000 SKU 的 SKR 分群研究：新闭店日文件及优化后的评测器与既有主报告在所有指标/配置字段上差异 0；评测器显式模型快捷路径与引擎 18/18 预测区间一致。WAPE 发布门槛仍失败，stockout-aware 与 fill-rate 评估仍因原生库存标签不足而 BLOCKED。结果未触发线上/业务写入，也未改变模型策略。

## 证据与适用范围

- [E-RO](../../../../UAT_AI_READONLY_VALIDATION_2026-11-03.json)：元数据与限制见[证据登记](../../../evidence.md)。
- [E-FC730](../../../../UAT_AI_730D_SEGMENTED_BACKTEST_2026-11-03.json)：元数据与限制见[证据登记](../../../evidence.md)。
- [E-FC365](../../../../UAT_AI_365D_SEGMENTED_BACKTEST_2026-11-03.json)：元数据与限制见[证据登记](../../../evidence.md)。
- [E-SUPPLIER](../../../../UAT_AI_SUPPLIER_COST_AUDIT_2026-11-03.md)：元数据与限制见[证据登记](../../../evidence.md)。
- [E-LEAD](../../../../AI_LEAD_TIME_SOURCE_RECHECK_2026-11-03.md)：元数据与限制见[证据登记](../../../evidence.md)。
- [E-URGENT](../../../../UAT_AI_URGENT_RISK_DEPLOYMENT_2026-11-03.md)：元数据与限制见[证据登记](../../../evidence.md)。
- [2026-11-04 评测器优化与复跑 session](../../../../test-sessions/2026-11-04-forecast-evaluator-fast-path.md)：脚本 SHA、日历 SHA、结果一致性与限制。
- [2026-12-30 补货建议可信度 session](../../../../test-sessions/2026-12-30-replenishment-order-trust.md)：source SHA、测试命令、fixture 结果、部署身份与限制。
- [2026-12-30 在途库存 session](../../../../test-sessions/2026-12-30-replenishment-on-order.md)：共享在途 CTE、单位契约、54 项定向测试、两店只读核对与限制。
- [2026-12-30 覆盖情景与交期缺口 session](../../../../test-sessions/2026-12-30-replenishment-coverage-scenarios.md)：4 项前端定向测试、静态检查与限制。
- [2026-12-30 缺交期 SKU 明细 session](../../../../test-sessions/2026-12-30-replenishment-lead-time-detail.md)：5 项前端定向测试、两店只读浏览器明细与限制。
- [2026-12-30 供应商交期来源与确认 session](../../../../test-sessions/2026-12-30-replenishment-lead-time-provenance.md)：27 项后端定向测试、8 项 UI 辅助测试、Dokploy 构建状态、两店只读 API/浏览器结果与限制。

## 测试方法

新增 AI-004 对应离线质量与安全（见测试目录）；使用 ai_forecast_segmented_eval.py / ai_forecast_walkforward_eval.py、forecast-service/tests 和快照校验器。验证无泄漏、营业日连续性、负库存、缺成本/交期、零销量、冷启动、箱规及失败不转零；真实采购需 PUR-001 独立验收。

## 效果指标与基线

WAPE=Σ|预测−实际|/Σ实际；Bias 保留评测器定义，不能混用逐日与窗口累计 WAPE。按门店、分群、7/14/28 天报告、固定基线、独立 holdout 和数据排除项。零总需求组单列误报。真实经营指标需缺货天数、fill rate、持有/缺货/过期成本和人工采纳率。

同版本对照数据缺失时先建立基线；BLOCKED 单列，不从分母悄悄排除再宣称全量通过。任何质量/收益阈值需评测前由业务和 QA 确认，本库不追认未记录阈值。

## 验收与限制

provider 真实调用、fixture、离线研究和线上只读分别报告；数据/代码/模型/prompt/config 版本按[登记表](../../../evidence.json)保留，未知为 null。当前源码未重新验收，经营收益未验证。新测试按[测试目录](../../../../TEST_CATALOG.md)和[session 模板](../../../../TEST_SESSION_TEMPLATE.md)归档，不覆盖旧结果。
