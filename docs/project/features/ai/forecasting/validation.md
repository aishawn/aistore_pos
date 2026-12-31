# 销量预测与补货：验证与效果

更新日期：2026-12-31。本页区分本地 fixture 验证、部署身份/只读线上核对和历史离线研究；补货页面 authenticated 只读浏览器核对已有记录，线上业务写入仍 NOT RUN。

## 2026-12-31 POS-owned draft handoff boundary (`c378acc`, POS docs only)

- AI-services commit `c378acc95992f13fe6b08b29ee400be2785485b2` removes the V2 `allow_execution` switch and local purchase-order execution. `RetailPlatform.execute_recommendation(...)` now always raises `Conflict` with `execution_owner=pos-api` and the handoff path, creating no purchase orders and leaving recommendation status/time unchanged. It adds read-only `replenishment_draft_handoff(...)` and `GET /v1/recommendations/{recommendation_id}/replenishment-handoff`: only an `APPROVED` replenishment recommendation, `EXECUTABLE` readiness and eligible `REORDER`+`draft_allowed` lines return `replenishment_draft_handoff_v1` with `requires_pos_approval=true` and `transmitted=false`. There is no handoff persistence, POS call, draft, purchase order, receipt or write audit.
- Local validation: focused API+E2E 9 passed; full offline `python -m pytest tests eval/test_report_manifest.py -q` 186 passed; compileall and `git diff --check` passed. Changed tests cover route tenant forwarding, approved handoff lines, executable handoff without local purchase orders, execute-conflict, and stored status/time unchanged; no dedicated test was added for every platform guard.
- Deployment: Dokploy `orithos` / `production` / `ai-services` deployment `hi9hmcJ1eD0Riw8RRh55r` reports `done` for the exact commit title; the record's `commit` field is null and the title maps to the pushed commit. `GET https://ai.orithos.com.au/healthz` returned HTTP 200 UP.
- Live read-only verification on 2026-12-31: authenticated gateway `GET /v1/retail/recommendations` returned HTTP 200 on `skr`/`sca`/`demo` (SKR/SCA latest replenishment suggestions `DRAFT`, Demo `PENDING_APPROVAL`). Calling the new handoff route for an existing replenishment suggestion returned HTTP 409 on all three tenants, not 404: the route is deployed and blocked before approval. No handoff payload, approval, draft, purchase order or business write occurred. Tenant runtime-SHA and POS consumption were not verified. Evidence: [POS draft handoff session](../../../../test-sessions/2026-12-31-retail-platform-pos-draft-handoff.md).

## 2026-12-31 Read-only replenishment recommendation outcomes (`5ffb211`)

- AI-services commit `5ffb211468250737a12dbf36223b52bc0c08c912` adds `retail_platform/evaluation/replenishment_outcomes.py`, repository `list_recommendations(kind=...)`, `RetailPlatform.replenishment_outcomes(...)` and the read-only `GET /v1/evaluation/replenishment-outcomes` endpoint. The report `replenishment_recommendation_outcomes_v1` is always `OBSERVATIONAL_ONLY` and `productionGate=false`; it evaluates only persisted `kind=replenishment` `REORDER` lines with positive suggested units, over sales after `as_of` in 7- and 28-day windows. Missing coverage is an explicit status, never imputed zero; `COMPLETE` only means recorded sales covered the window, not adoption or causality.
- Local validation: focused `python -m pytest tests/retail_platform/test_replenishment_outcomes.py -q` → 5 passed; full `python -m pytest tests eval/test_report_manifest.py -q` → 185 passed; compileall and `git diff --check` passed. Tests cover scope, kind/recommendation exclusion, 7/28-day sums, every window status, read-only behavior and API 422/403 paths.
- Deployment: Dokploy `orithos` / `production` / `ai-services` deployment `kiEgp2PJbgkW7TSrgDxtS` reports `done` for the exact commit title; `GET https://ai.orithos.com.au/healthz` returned HTTP 200 UP. No tenant runtime-SHA endpoint was independently verified.
- Live read-only gateway calls on 2026-12-31 returned HTTP 200 with `store_id=main&limit=5` for `skr`, `sca` and `demo`: 5 recommendations each, actionable REORDER lines 494 / 1,015 / 550; each 7/28-day window is PARTIAL or NOT_STARTED (SKR 331/163, SCA 845/170, Demo 377/173), with no COMPLETE window. The newest recommendation has `as_of=2026-12-31` and is NOT_STARTED; sales coverage was 2024-01-25..2026-12-31 (SKR/Demo) and 2024-03-21..2026-12-31 (SCA). Raw responses remain ignored under `orithos-ai-services-v2/.local/live-outcomes-*.json`.
- Boundary: this is observational coverage, not adoption, execution, forecast accuracy, margin, savings, causality or service-level evidence. No POS application change, operator acceptance, model/policy promotion, supplier edit, lead-time confirmation, recommendation approval/execution, procurement draft/purchase/receipt or business write occurred. Evidence: [outcomes session](../../../../test-sessions/2026-12-31-retail-platform-replenishment-outcomes.md).

## 2026-12-31 Daily shadow worker records read-only V2 policy shadow (`47cb1fe`)

- AI-services commit `47cb1fe55aba32a723b704c3b8490f2563114351` adds `_policy_shadow_config()` and `_record_policy_shadow(client, store_id)` to `retail_platform/shadow_worker.py`, and calls the read-only `/v1/replenishment/shadow-compare` endpoint after the final readiness check in `_run_tenant()`. Only top-level metadata and the aggregate `summary` are retained; per-SKU lines are discarded. `SHADOW_POLICY_COMPARE` defaults true, coverage defaults 21 (1..180), and optional `SHADOW_POLICY_MAX_SKUS` is 1..50,000 (compose default 50,000; omitted by the code when unset). The normal replenishment limit remains 2,000 and the comparison invokes no write endpoint. Failures are isolated as `FAILED` or `UNEXPECTED` and do not abort the rest of the cycle.
- Local validation: `python -m pytest tests/test_shadow_worker.py -q` 10 passed; full offline `python -m pytest tests eval/test_report_manifest.py -q` 180 passed; `python -m compileall -q retail_platform tests` and `git diff --check` passed. A default Python 3.11 collection attempt lacked `redis`; the project conda Python produced the recorded passing run. This is a local environment limitation, not a product failure.
- Deployment: Dokploy `orithos` / `production` / `ai-services` deployment `3zXWaR7wVDHKKPImy1Lff` shows `done` for the exact commit title `feat(retail-platform): record policy shadow in daily worker`; `GET https://ai.orithos.com.au/healthz` returned HTTP 200 `{"status":"UP","service":"ai-gateway"}`.
- Verification boundary: no independent worker runtime-SHA was obtained and no scheduled production worker cycle or resulting `policy_shadow` report was inspected after deployment. Not verified: operator acceptance, forecast certification, confirmed lead times, model promotion, POS draft/purchase order or any business write. Evidence: [worker policy-shadow session](../../../../test-sessions/2026-12-31-retail-platform-worker-policy-shadow.md).

## 2026-12-31 Full-catalogue authenticated SKR/SCA shadow comparison (`0e30dcb`, data/docs only)

- AI-services commit `0e30dcbf33841d049abe0650ed292836123c7bdf` adds an optional bounded `max_skus` (1..50,000) only to read-only `shadow-compare`; the normal 2,000-SKU production limit is unchanged. Local validation: shadow tests 10 passed, full offline `python -m pytest tests eval/test_report_manifest.py -q` 170 passed, compileall and `git diff --check` passed.
- Using the same authenticated public-gateway retail route, tenant/store headers and ignored service token, both `skr` and `sca` returned HTTP 200 for readiness and shadow with `store_id=main`, `coverage_days=21`, `include_unchanged=false`, `max_skus=50000`. Readiness remains `forecast=ADVISORY/PARTIAL`, `replenishment=SHADOW/BLOCKED`, sole blocker `lead_time_coverage`; forecast certification still fails (SKR WAPE 0.435 on 103 best sellers; SCA 0.471 on 11; target 0.4).
- Reports are `replenishment_policy_shadow_v1` / `SHADOW_ONLY` / `productionGate=false`, with `forecastSkuLimit=50000`, `forecastSkippedSkuCount=0`, and `inventoryUncoveredSkuCount=0` for both stores. SKR compared and changed 10,130 SKUs, canonical REORDER 244, suggested 4,927 (legacy 1,772), target 18,082.3004 (legacy 15,375.0385); SCA compared and changed 5,084 SKUs, REORDER 159, suggested 11,563 (legacy 9,294), target 11,707.5123 (legacy 9,919.585). Both have zero canonical `draftAllowed=true` rows and zero confirmed-lead rows.
- Scope comparison: moving from top 2,000 to the full eligible live export changes SKR from 243 to 244 REORDER and from 4,903 to 4,927 suggested units; SCA's 159 REORDER, 11,563 suggested units and 11,707.5123 target are unchanged because its REORDER rows were already inside the top 2,000. The earlier top-2,000 session remains a valid historical snapshot; this run covers all eligible plan inputs in the export, not all future or catalogue completeness.
- Deployment: Dokploy `orithos` / `production` / `ai-services` shows Done for exact commit `0e30dcb`; `GET https://ai.orithos.com.au/healthz` returned HTTP 200 UP. Tenant runtime-SHA was not independently verified. No supplier edit, lead-time confirmation, model promotion, POS draft/purchase order or business write occurred. Evidence: [full-catalogue session](../../../../test-sessions/2026-12-31-retail-platform-full-catalogue-shadow-skr-sca.md).

## 2026-12-31 Authenticated live SKR/SCA shadow comparison (`4416c54`, data/docs only)

- Using the public AI gateway's tenant-scoped retail routes, authenticated read-only calls succeeded for both `skr` and `sca`: `GET /v1/retail/data/readiness?store_id=main` and `POST /v1/retail/replenishment/shadow-compare` with `store_id=main`, `coverage_days=21`, `include_unchanged=false`, service token from ignored POS environment, `X-Orithos-Tenant`, and `X-Orithos-Store: main`. No credentials are recorded.
- Readiness returned `forecast=ADVISORY` / `status=PARTIAL`, `replenishment=SHADOW` / `status=BLOCKED`, sole blocker `lead_time_coverage` for both stores. Forecast certification failed for both (SKR 4-window WAPE 0.435 on 103 best sellers; SCA 0.471 on 11; target 0.4).
- Both shadow reports are `replenishment_policy_shadow_v1` / `SHADOW_ONLY` / `productionGate=false`, `readinessMode=SHADOW`, 21-day coverage, 14-day horizon. Each evaluates the top 2,000 demand-ranked SKUs only; `forecastSkippedSkuCount` is 8,130 for SKR and 3,084 for SCA; inventory-uncovered SKUs are 0. Both have 2,000 changed SKUs, zero canonical `draftAllowed=true` rows and zero canonical confirmed-lead rows. Canonical `REORDER` rows are 243 for SKR and 159 for SCA.
- Suggested units (legacy → canonical): SKR 1,748 → 4,903 (+3,155); SCA 9,294 → 11,563 (+2,269). Target stock: SKR 15,283.42 → 18,036.6632; SCA 9,919.585 → 11,707.5123. Difference reasons and transitions are recorded in the session; these are policy-comparison outputs, not forecast quality or service-level evidence.
- Deployment identity remains Dokploy `orithos` / `production` / `ai-services` deployment `u2gEzTcqSde5SkT0C-rvI` Done for `4416c54`, and external `/healthz` HTTP 200 UP. The live response did not expose a tenant runtime-SHA endpoint, so independent tenant runtime identity was not verified. No operator acceptance, full-catalogue comparison, supplier edit, model promotion or business write occurred. Evidence: [live shadow session](../../../../test-sessions/2026-12-31-retail-platform-live-shadow-skr-sca.md).

## 2026-12-31 Shadow draft gate and 8-window real-export calibration (`4416c54`)

- AI-services commit `4416c54152e050a354aadbb8da3c81353a5e27cd` adds `allow_canonical_draft` to `compare_replenishment_policies(...)`. `RetailPlatform.shadow_compare_replenishment(...)` passes true only when the readiness mode is `EXECUTABLE`; otherwise canonical shadow decisions are replaced with `draft_allowed=false` without changing status, target stock, suggested units, protection period or issues. No forecast, replenishment formula, POS application or business write changed.
- Local validation: `python -m pytest tests/retail_platform/test_policy_shadow.py -q` 8 passed; full offline `python -m pytest tests eval/test_report_manifest.py -q` 168 passed; compileall and `git diff --check` passed.
- Real eight-window calibration (same 103-day read-only exports, non-overlapping 7-day windows 2026-11-11 to 12-30, all reports COMPLETE / REPORT_ONLY / productionGate=false): SCA cohort 966, 284–348 per window, production WAPE 1.5054, P50/P80/P90 pinball 0.1925/0.1805/0.1598, P80/P90 coverage 94.94%/95.93%, zero WAPE 1.0000 and P50 pinball 0.1279; Demo/SKR shared cohort 2,486, 1,983–2,142 per window, production WAPE 1.4006, P50/P80/P90 pinball 0.2102/0.2005/0.1670, P80/P90 coverage 92.50%/94.98%, zero P50 pinball 0.1501. Production P80/P90 pinball is best overall (except SCA intermittent P80 vs zero); production P50 and WAPE remain weak.
- P50 shrinkage diagnostic did not justify a rule change: lowering daily P50 while P80 is fixed does not change the canonical target or suggested quantity because the target is P80 × protection days. No model/policy promotion, no threshold change and no business write.
- A saved pre-fix SCA shadow report (2,000 SKUs; canonical suggested 11,023 vs legacy 8,800 units; 7 REORDER rows with `draftAllowed=true` despite `LEAD_TIME_UNCONFIRMED`) is historical evidence of the inconsistency, not current behavior. Before the subsequent authenticated gateway check, a public-root-path probe had returned HTTP 403; see the live session above for the later HTTP 200 SKR/SCA results. Operator acceptance remains unimplemented.
- Deployment/health at that check: Dokploy `orithos` / `production` / `ai-services` deployment `u2gEzTcqSde5SkT0C-rvI` reports Done for `4416c54`; `GET https://ai.orithos.com.au/healthz` returned HTTP 200 `{"status":"UP","service":"ai-gateway"}`. Process health alone is not tenant output proof; the later live check is recorded separately. Evidence: [shadow gate session](../../../../test-sessions/2026-12-31-retail-platform-shadow-gate-calibration.md).

## 2026-12-31 Retail-platform execution readiness safety gate (`fdb567d`, POS docs only)

- AI-services commit `fdb567d8326805c24167561eff3931e65550959a` changes `retail_platform/onboarding/readiness.py`, `engines/canonical_replenishment.py` and platform supplier-term selection. `replenishment.mode=EXECUTABLE` now requires confirmed `lead_time_coverage > 0`, a passing forecast certification covering the requested horizon, passing required data checks and sufficient inventory days; otherwise the capability is `SHADOW` or `BLOCKED` with the failing check. `MANUAL` and `MANUAL_CONFIRMED` are both treated as confirmed lead-time sources.
- Local validation: focused tests 35 passed (readiness, canonical engine, API and connector); full offline command `python -m pytest tests eval/test_report_manifest.py -q` 167 passed; `python -m compileall -q retail_platform tests` and `git diff --check` passed. No business database or model training was used.
- Deployment: Dokploy `orithos` / `production` / `ai-services` shows Done for exact code commit `fdb567d...` (auto and manual), and Done for docs commit `9f7ed2fe44d9ea9ce0bf69ea682a0efea2c368fd`; `GET https://ai.orithos.com.au/healthz` returned HTTP 200 `{"status":"UP","service":"ai-gateway"}`. No independent tenant runtime-SHA endpoint was used.
- Live read-only check (`GET /v1/retail/data/readiness?store_id=main`, authenticated gateway call with `X-Orithos-Tenant: skr|sca|demo` and `X-Orithos-Store: main`): all three return `forecast.mode=ADVISORY`, `replenishment.status=BLOCKED`, `replenishment.mode=SHADOW`, blocker `lead_time_coverage`. SKR 10,868 products / 1,066 sales days / 0 confirmed leads / 10,426 raw leads / raw coverage 0.972; SCA 5,084 / 1,015 / 0 / 1,790 / 1.0; Demo matches SKR source metrics. This is read-only behavior, not business acceptance.
- Boundary/limitation: the live `orithos_export` omits lead-time provenance, so positive numeric terms normalise to `DERIVED` and the gate deliberately prevents `EXECUTABLE`. No supplier master edit, model promotion, POS draft, purchase order, inventory write or POS application change was made. Evidence: [readiness gate session](../../../../test-sessions/2026-12-31-retail-platform-readiness-gate.md).

## 2026-12-31 SCA read-only baseline and 103-day rolling benchmark (`c1ab20f...`, data only)

- Correction and scope: `sca.orithos.com.au` is an active Orithos store (vendor 152, outlet 205) and has real replenishment data. An earlier verbal check incorrectly excluded SCA; this session records the missing read-only SCA baseline and compares it with SKR. No application code changed; AI-services remained at `c1ab20f658d40b6846e96b8c02fbda51a1e64036`.
- Real read-only SCA baseline: export 5,346 products, 5,088 current inventory rows, 501,808 inventory-history rows, 93,636 sales rows / 93,131 completed sales / 123,446 completed items, 627 POs / 0 receipts, 1,015 sales days and 103 inventory days. Of 5,084 active products, 1,789 have a supplier, 4,491 have a positive price, 4,970 have a verified tax code, 5,083 have verified cost; all 2,113 supplier links lack a positive MOQ. Baseline findings 13 (10 HIGH / 2 MEDIUM / 1 LOW); forecast and replenishment gates both `SHADOW`.
- Read-only SCA plan (coverage 21, snapshot about 2026-12-31T03:45Z): 641 products, 378 suggested SKUs / 10,590 units, `DATA_INCOMPLETE`, 263 data gaps; 15,201.58 demand-shortfall units and 19,799 candidate units. Lead time confirmed 0 / derived 2 / unknown 639; all suggested units lacked a confirmed lead time. Compare SKR: 681 plan products, 244 SKUs / 5,822 units, lead confirmed 0 / derived 451 / unknown 230.
- SCA 103-day rolling benchmark (`eval/run_model_benchmark.py`, four non-overlapping 7-day windows, `COMPLETE`, `productionGate=false`): 1,204 SKU-windows / 8,308 observed SKU-days; `production_engine` WAPE 1.4661, horizon WAPE 0.8387, bias -0.0136, P50/P80/P90 pinball 0.1930/0.1827/0.1622, P80/P90 coverage 94.57%/95.47%. Zero-demand baseline WAPE 1.0000 and P50 pinball 0.1316; production P50 and WAPE are worse than zero demand, while P80/P90 pinball is best among tested models. SCA evaluation-series SHA-256 `1050619d...` differs from the Demo/SKR shared `31ec1c5c...`, so SCA is an independent sample.
- SKR comparison (existing 103-day report, re-read only): `production_engine` WAPE 1.3655, P50/P80/P90 pinball 0.2136/0.2062/0.1714, coverage 92.78%/95.23%; zero-demand P50 pinball 0.1564. Both stores remain `SHADOW`; P80/P90 performance is not a calibrated service-level guarantee.
- Boundaries: no new test suite or code change in this data session; no authenticated shadow-policy comparison, tenant runtime SHA, model calibration/promotion, POS purchase draft or business write. Raw reports are untracked under `v1/.local/model-benchmark-sca-20261231-103d.json` and `.local/retail-v2-baseline-20261231-sca-pg/`. Evidence: [SCA baseline/benchmark session](../../../../test-sessions/2026-12-31-retail-platform-sca-baseline-benchmark.md).

## 2026-12-31 V2 补货策略只读影子比较（`c1ab20f...`）

- AI-services 提交 `c1ab20f658d40b6846e96b8c02fbda51a1e64036` 新增 `retail_platform/evaluation/policy_shadow.py`、平台 `shadow_compare_replenishment(...)` 与 `POST /v1/replenishment/shadow-compare`。比较在同一批输入上运行规范 V2 策略与历史统计原型，报告 `replenishment_policy_shadow_v1` 为 `SHADOW_ONLY`/`productionGate=false`，按 SKU 给出两种策略输出和数量/交期来源/负库存/状态/门禁/草稿许可/问题差异原因；不持久化建议、不建草稿、不写业务数据。
- 本地验证：`tests/retail_platform/test_policy_shadow.py` 7 passed；影子+规范策略定向测试 15 passed；完整离线命令 `python -m pytest tests eval/test_report_manifest.py -q` 163 passed；compileall 与 `git diff --check` 通过。测试仅使用离线夹具，未调用外部模型或业务数据库。
- 部署与边界：Dokploy `orithos` / `production` / `ai-services` Compose 对精确提交显示 `1. Done`；`https://ai.orithos.com.au/healthz` 返回 HTTP 200 `{"status":"UP","service":"ai-gateway"}`。未认证调用线上影子接口、未取得租户级 runtime SHA、未用真实 Demo/SKR 数据运行策略比较或做运营接受，未改 POS 应用、模型、规则或业务数据；两店 data-only gate 保持 `SHADOW`。证据见 [影子 session](../../../../test-sessions/2026-12-31-retail-platform-policy-shadow.md)。

## 2026-12-31 V2 规范补货策略（`9d0decc...`）

- AI-services 提交 `9d0deccb5c89ed97e756ae9225e70abc2516bf8d` 新增 `retail_platform/engines/canonical_replenishment.py`，将 `/v1/replenishment/recommend` 从历史统计原型切换为规范 POS 策略：保护期 `coverage + MANUAL lead`，目标为保护期 P50 加同期 P80−P50，缺失/未确认交期仅使用覆盖期并显式标记，负库存保留且阻断，供应商/成本门禁仅在正需求形成缺口时生效。供应商条款 provenance 进入模型、规范化、映射与 SQLite；旧库启动时幂等补列。
- 本地验证：`tests/retail_platform/test_canonical_replenishment.py` 8 passed（公式、P80 缓冲、交期来源、负库存、商业门禁范围、平台端到端与旧库迁移）；完整离线命令 `python -m pytest tests eval/test_report_manifest.py -q` 156 passed；compileall 与 `git diff --check` 通过。测试仅使用离线夹具/合成数据，未调用外部模型或业务数据库。
- 部署与边界：Dokploy `orithos` / `production` / `ai-services` Compose 对精确提交显示 `1. Done`；`https://ai.orithos.com.au/healthz` 返回 HTTP 200 `{"status":"UP","service":"ai-gateway"}`。未用真实 Demo/SKR 数据重新跑补货、未取得租户级 runtime SHA、未调用线上补货接口，未改 POS 应用、模型、业务数据或 gate；两店 data-only gate 保持 `SHADOW`。这是策略语义对齐，不是预测效果或业务收益证明。证据见 [规范补货 session](../../../../test-sessions/2026-12-31-retail-platform-canonical-replenishment.md)。

## 2026-12-31 真实导出滚动多模型基准（`c3c287f1...`）

- AI-services 提交 `c3c287f1d7e82849830c1ffc369ce26664942e89` 新增真实导出适配器 `retail_platform/onboarding/pos_export_history.py` 与 CLI `eval/run_model_benchmark.py`；只纳入完成销售、保留负数量销售发现、从库存观测标记售罄、null 库存视为未知、所有模型共同删失闭店/缺货 holdout 日，并输出 `evaluationSeriesSha256` 与库存覆盖限制。报告只读（`productionGate=false`、`REPORT_ONLY`），不改变生产引擎、POS 应用、补货规则或业务数据。
- 本地验证：`python -m pytest tests/test_pos_export_history.py -q` 3 passed；`python -m pytest tests eval/test_report_manifest.py -q` 148 passed；compileall 与 `git diff --check` 通过。Dokploy `ai-services` 对精确提交显示 `1. Done`；外部 `/healthz` HTTP 200 UP。未验证租户 runtime SHA 或线上评估接口，无业务写入。
- 真实 Demo/SKR 运行（只读快照，报告在未跟踪的 `v1/.local/model-benchmark-*.json`）：103 天（2026-09-19 至 12-30，2,486 SKU）与 180 天销售窗口（2026-07-04 至 12-30，2,757 SKU）各四个窗口均 `COMPLETE`。103 天输入为 16,086 笔完成销售、31,379 行、253,219 行已售 SKU 库存记录、8 行窗口内 null 库存、10,836 个缺货 SKU-day、1 个闭店日、4 个负单位 SKU-day、55 条负数量完成销售行；180 天输入为 27,459 笔、53,344 行、281,029 行库存、19,861 个缺货 SKU-day、5 个负单位 SKU-day、158 条负数量行。两窗口的库存覆盖均仅 2026-09-19 至 12-30（各店库存历史仅 103 天），180 天在 9-19 前不能识别缺货删失，故 103 天覆盖对齐结果为主。评估 SKU-window 为 8,525 / 8,526，观察 SKU-day 为 57,278 / 57,280。
- 103 天汇总指标：`production_engine` WAPE 1.3655、horizon WAPE 0.7484、P50 pinball 0.2136、P80 0.2062、P90 0.1714、P80 覆盖 92.78%、P90 95.23%；`zero_demand_v1` WAPE 1.0000、P50 pinball 0.1564、P80 0.2503、P90 0.2816；`moving_average_28_v1` WAPE 1.3823、P50 0.2162；`croston_sba_v1` WAPE 1.4428、P50 0.2257。生产引擎 P80/P90 pinball 优于基线，但 P50 差于零需求、WAPE 高于 1；零需求是 best_selling/ordinary/intermittent 评估分段内最佳 P50 基线，cold_start 无评估行。两店评估序列 SHA-256 分别同为 `31ec1c5c...`（103 天）和 `9ab0805b...`（180 天），是镜像数据的同一序列，不能算独立重复样本或合并计数。
- 边界：这些是单次只读、报告式数据结果，不是模型晋升、校准后的服务水平、缺货率或持有成本改善。真实预测仍需处理 P50 过度预测、分位校准与覆盖限制；两店 data-only gate 保持 `SHADOW`。证据见 [真实导出基准 session](../../../../test-sessions/2026-12-31-retail-platform-real-export-benchmark.md)。

## 2026-12-31 规范滚动多模型预测基准（`383abac...`）

- AI-services 提交 `383abace5ad43b3f07aa7df5e9daeeb133d3ccb5` 新增 `retail_platform/evaluation/model_benchmark.py`、`POST /v1/evaluation/model-benchmark` 和 `RetailPlatform.benchmark_models(...)`。基准在同一滚动起点与共享 SKU 队列上比较零需求、最后值、MA 7/14/28、WMA 14、指数平滑、周季节朴素和 Croston-SBA 等基线与 `production_engine`；所有模型统一删失 holdout 闭店/缺货日，报告 WAPE、horizon WAPE、偏差、P50/P80/P90 pinball、经验覆盖率以及窗口/汇总/分群最优/挑战者视图。报告是 `forecast_model_benchmark_v1`，`productionGate=false`，只有每个窗口达到最小 SKU 数且所有模型有正需求观测时才为 `COMPLETE`；规则分位带是训练误差诊断，不是经校准的服务水平。
- 本地验证：`tests/retail_platform/test_model_benchmark.py` 4/4；定向基准/API/端到端 12/12；完整离线命令 `python -m pytest tests eval/test_report_manifest.py -q` 145 passed；`eval/test_forecast_backtest.py` 5 passed、1 skipped（可选模型依赖未安装）；compileall 与 `git diff --check` 通过。测试仅使用离线合成/夹具数据，未调用外部模型或业务数据库。
- 部署与边界：Dokploy `orithos` / `production` / `ai-services` Compose 对精确提交显示 `1. Done`；`https://ai.orithos.com.au/healthz` 返回 HTTP 200 `{"status":"UP","service":"ai-gateway"}`。未运行真实 Demo/SKR 滚动基准、租户级 runtime SHA、线上评估接口、模型校准/晋升、POS 应用变更或业务写入；两店 data-only gate 仍为 `SHADOW`。本变更只提供评估基础设施，不能声称改善预测准确度、缺货率或持有成本。证据见 [多模型基准 session](../../../../test-sessions/2026-12-31-retail-platform-multi-model-benchmark.md)。

## 2026-12-31 Retail data v1 契约适配器符合性（`a34919cb...`）

- AI-services 提交 `a34919cb1c12df00e8b0911dacff9162472ede30` 新增 `retail_platform/contracts/retail_data_v1.py`、`retail_platform/onboarding/v1_contract_adapter.py` 及 9 个适配器测试，并补充 `README.md` 与 `docs/contracts/retail-data-contract-v1.md` 的 M0 映射规则：显式保留 UNKNOWN、当前营业日不可作为完整销售、V1 在途不得当确认在途、未确认交期不得当已确认、所有 finding 带来源/版本/批次证据，跨租户/跨店数据拒绝。
- 本地验证：适配器测试 9/9；`tests/retail_platform` 123/123；完整离线命令 `PYTHONPATH=. python -m pytest -q tests eval/test_report_manifest.py --junitxml=reports/test-runs/ai-services.xml` 140 passed；`eval/test_forecast_backtest.py eval/test_report_manifest.py` 7 passed、1 skipped（本机未装可选 LightGBM/StatsForecast）；compileall、`git diff --check` 通过。以上均为夹具/脱敏测试，不代表真实门店效果。
- 部署：Dokploy `orithos` / `production` / `ai-services` Compose 对精确提交显示 `1. Done`；外部 `/healthz` UP。未运行真实 Demo/SKR 适配器回放、模型训练/晋升、线上评估输出或 POS 应用验收；真实门店 data-only gate 仍为 `SHADOW`。证据见 [适配器 session](../../../../test-sessions/2026-12-31-retail-data-v1-adapter-conformance.md)。

## 2026-12-31 Retail data v1 read-only baselines（Demo / SKR，`359f1f93...`）

- AI-services 提交 `359f1f93a573c8a2071460144723a9bfb3a072b8` 新增只读 PostgreSQL 导出适配器与 `retail_data_contract_baseline_v1` 构造器；两者不写业务数据、不授予 `REVIEW_EXECUTABLE`，只把真实数据发现转成各能力上限。未知保持 `null`；`forecast`/`replenishment` 分别按 `applies_to` 计算 data-only gate。
- 本地验证：基线测试 8/8；完整本地命令 `PYTHONPATH=. python -m pytest -q tests eval/test_report_manifest.py eval/test_forecast_backtest.py` 136 passed、1 skipped（可选 StatsForecast/LightGBM 未安装）；compileall、`git diff --check` 通过。测试仅使用临时/夹具数据。
- 真实导出与基线：由于 API 深分页超时，使用 `POSTGRESQL_URL` 经 `REPEATABLE READ READ ONLY` 会话导出脱敏数据；结果存放在未跟踪的 `.local/retail-v2-baseline-20261231-pg/`。Demo：库存 103 天 / 1,113,465 行 / 当前 10,871 行；销售 164,782 行、完成 163,686 行 / 320,433 条、1,066 个业务日；采购单 2,488、收货记录 0、在途 304 行 / 6,651 件；计划 1,323 个商品、建议 6 SKU / 42 件，交期确认 0 / 推导 0 / 未知 1,323；11 项发现（8 HIGH / 2 MEDIUM / 1 LOW）。SKR：库存同为 103 天 / 1,113,465 行；销售 164,787 / 163,691 行、320,439 条；在途 312 行 / 6,664 件；计划 681 个商品、建议 244 SKU / 5,822 件，交期确认 0 / 推导 451 / 未知 230；12 项发现（9 HIGH / 2 MEDIUM / 1 LOW）。两店销售完成行均有 620 条负数量，均有 38 个活跃商品缺售价、149 缺供应商、9 缺税码、13,799 个供应商关联缺正数 MOQ。
- 两店 `forecast` 与 `replenishment` data-only gate 均为 `SHADOW`（`review_executable=false`）；预测受负数量完成销售行、缺少逐行可得/缺货及营业状态限制；补货还受交期未确认/未知、在途确认状态、采购收货记录缺失、售价/供应商/税码及 MOQ 限制。报告数据截止 `2026-12-30T12:45Z` 左右；不是跨域单事务快照，也不是模型效果或经营结果。
- 部署/在线边界：Dokploy `ai-services` Compose 对 `359f1f93...` 显示 `1. Done`，外部 `https://ai.orithos.com.au/healthz` 返回 HTTP 200 `UP`。本 session 无租户 runtime SHA、无在线模型评估调用、无 POS 应用部署、无业务写入。证据见 [baseline session](../../../../test-sessions/2026-12-31-retail-data-v1-baselines.md)；未完成项包括适配器符合性测试、收敛真实发现和真实数据滚动回测。

## 2026-12-31 AI-services V2 主线 ADR 与零售数据契约（`51a1da85...`，docs-only）

- AI-services 提交 `51a1da85b09b39e6a13de2530d3a65449b058e9a` 新增 ADR-0001（`retail_platform` 唯一 V2 内核；POS 独占账本/工作流/审批/草稿/审计；`forecast_service` 为 V1 兼容分位服务；V1 冻结回退）与 `retail-data.v1` 数据契约（观测状态、可用/在途库存、交期来源与确认状态、采购收货、日历、促销、质量分级和能力模式），并将 `retail_platform/DESIGN.md`、`PHASE0.md` 标为历史快照。规则：未知不静默归零，未确认交期不可成为可执行建议，V2 不自动写业务。
- 验证：两份文档及相对链接存在，`git diff --check` 通过；Docs-only 故无应用测试运行。Dokploy `orithos` / `production` / `ai-services` Compose 对 `51a1da85...` 显示 `1. Done`；`https://ai.orithos.com.au/healthz` 返回 HTTP 200 `{"status":"UP","service":"ai-gateway"}`。
- 未验证/未运行：租户级 runtime SHA、真实 Demo/SKR 对 `retail-data.v1` 的符合性与质量基线、适配器一致性测试、任何 POS 应用变更、数据库查询或业务写入。完整证据见 [V2 ADR/契约 session](../../../../test-sessions/2026-12-31-ai-services-v2-adr-contract.md)。

## 2026-12-31 AI-services 分位数与 pinball 评估（`b4b7d78...`）

- 功能提交 `b4b7d78c1c2d02f21881b30eae9b1d73b24d9e61` 为规范 `retail_platform` 预测增加 P80，并保证序列化、冷启动/粗回退、季节缩放和闭店日转换一致；P80 限制在 P50 与 P90 之间，回退值按既有 P50/P90 启发式插值。holdout 认证评估与多模型基准增加 P50/P80/P90 pinball；认证指标按已评估 SKU/day 汇总，经验 P80/P90 覆盖率同列，库存告缺日继续排除，WAPE/challenger 门禁不变。
- 本地验证：聚焦 `retail_platform` 测试 27/27 PASS；多模型基准 `eval/test_forecast_backtest.py` 5 passed、1 skipped（可选的 StatsForecast/LightGBM 扩展在本机未安装）；完整 CI 命令 `PYTHONPATH=. python -m pytest -q tests eval/test_report_manifest.py` 123/123 PASS（离线合成/夹具数据，无数据库或业务写入）。详见 [2026-12-31 session](../../../../test-sessions/2026-12-31-ai-services-forecast-p80-metrics.md)。
- 部署：Dokploy `orithos` / `production` / `ai-services` Compose 对 `b4b7d78c1c2d02f21881b30eae9b1d73b24d9e61` 显示 `1. Done`（上一版本为 `2abde70a...`）。外部 `https://ai.orithos.com.au/healthz` 返回 `UP`，但 `/v1/retail/tools` 返回 307 到 `/platform/stores`，因此未取得租户级 runtime SHA，也未验证已部署的评估 API 输出；部署身份仅依据 Dokploy 页面，不能算作线上质量或在线验收。
- 边界：这是一项离线校准/评估基础设施增量；未运行真实 SKR/Demo 数据的模型比较、未晋升任何模型、未修改 WAPE 门禁、预测权重、补货目标或采购规则，不能声称改善缺货率或持有成本。真实门店数据上的 P80/P90 校准与模型选模仍需下一步验证。

## 2026-12-30 建议量链条透明化与缺交期确认（`d8365861...` / `aef18e8b...`）

- 功能提交 `d8365861d5c89ab6779eb357345b933de33523d8` 与映射供应商回填修正 `aef18e8bd05d6370f88dbb6b6019f77b2020af02` 暴露 `demandShortfallQuantity`、`candidateOrderQuantity`、`suggestedQuantity` 和快照总计；标记 `coverageOnlyTarget`；采购草稿审批要求 `acknowledgeMissingLeadTime` 并持久化确认标志、policy、时间、行数、件数；UI 显示缺口/候选/最终建议并在草稿弹窗对缺交期批量确认设门禁。缺口为 P80 目标库存减现有库存，候选为箱规/MOQ 取整后、行级数据/商业门禁前的数量，最终仍以 `suggestedQuantity` 为准。
- 本地验证（2026-12-30）：目标 Java 21 定向测试 9 类 64/64 PASS（DecisionEngine 3、ForecastIntegration 4、WorkspaceController 16、AssistantReplenishmentAlignmentContract 4、ApprovalService 3、ChatBrief 21、AiAssistantReadOnlyReportController 7、DecisionShadowController 1、AiReplenishmentDraftService 5；fixture/mock JDBC，不写业务数据）。前端 `npx tsx --test src/lib/replenishment-scenario.test.ts` 5/5 PASS、`npm run typecheck` PASS；目标 ESLint 0 errors，保留 6 条既有 `react-hooks/set-state-in-effect` warning。未做本地应用构建；完整 UI 套件历史结果有重试，不作为本次全量 PASS。
- 部署：`aef18e8b` 首次自动部署 Cancelled；构建日志显示 Maven 已运行到 2275 tests、0 failures、0 errors、4 skipped（打包阶段被取消，非测试失败）。同一提交经 Dokploy 手动重新部署后 `Done`。Demo/SKR `/api/public/version` 均报告前端/后端 `aef18e8bd05d6370f88dbb6b6019f77b2020af02`，builtAt 前端 `2026-12-30T13:12:36.071Z`、后端 `2026-12-30T13:12:34Z`。
- 线上只读（21 天覆盖，`2026-12-30T13:18:30.534Z`）：Demo 1,322 个商品，5 个推荐 SKU / 36 件，均 `coverageOnlyTarget=true`，快照 `demandShortfallUnits=10.4` → `candidateOrderUnits=67`，草稿被 “Resolve 5094 outlet inventory mapping/coverage anomalies...” 阻断；SKR 676 个商品，237 个推荐 SKU / 5,715 件，均 coverage-only，快照缺口 4,208.4 → 候选 6,230，草稿被 “Resolve 0 missing snapshot day(s) and 8 invalid snapshot(s)...” 阻断；两店逐商品合计与快照一致。页面 KPI、行内 “Gap … · candidate …”、详情算式和缺交期说明均与 API 一致；真实计划下草稿复选框因数据质量禁用。
- 仅响应 fixture 把 `draftEnabled=true` 后验证草稿弹窗：Demo “1 SKU / 6 units”、SKR “1 SKU / 105 units”确认文案可见，已映射供应商自动选中，Create draft RFQ 在确认前禁用、勾选后启用、取消后恢复禁用。观测到的 POST 仅认证刷新、RUM 与只读 stockout-loss 预测计算，无业务写入。审批持久化、真实线上数据库迁移和可用草稿创建未运行；确认/审计字段只在 service 单测的 mock 中验证。详见 [session](../../../../test-sessions/2026-12-30-replenishment-order-transparency.md)。
- 限制：这些结果只证明代码、部署身份、只读接口/页面与响应式 UI 门禁，不证明真实缺货率/持有成本改善；数据质量仍以实时快照为准，草稿被阻断时不能绕过门禁上线采购。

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
- [2026-12-30 建议量透明化与缺交期确认 session](../../../../test-sessions/2026-12-30-replenishment-order-transparency.md)：64 项后端定向测试、5 项 UI 辅助测试、部署取消/重部署记录、两店只读 API/页面与响应式确认门禁。
- [2026-12-31 AI-services V2 主线 ADR 与零售数据契约 session](../../../../test-sessions/2026-12-31-ai-services-v2-adr-contract.md)：两份规范文档、部署/健康检查与限制。

## 测试方法

新增 AI-004 对应离线质量与安全（见测试目录）；使用 ai_forecast_segmented_eval.py / ai_forecast_walkforward_eval.py、forecast-service/tests 和快照校验器。验证无泄漏、营业日连续性、负库存、缺成本/交期、零销量、冷启动、箱规及失败不转零；真实采购需 PUR-001 独立验收。

## 效果指标与基线

WAPE=Σ|预测−实际|/Σ实际；Bias 保留评测器定义，不能混用逐日与窗口累计 WAPE。按门店、分群、7/14/28 天报告、固定基线、独立 holdout 和数据排除项。零总需求组单列误报。真实经营指标需缺货天数、fill rate、持有/缺货/过期成本和人工采纳率。

同版本对照数据缺失时先建立基线；BLOCKED 单列，不从分母悄悄排除再宣称全量通过。任何质量/收益阈值需评测前由业务和 QA 确认，本库不追认未记录阈值。

## 验收与限制

provider 真实调用、fixture、离线研究和线上只读分别报告；数据/代码/模型/prompt/config 版本按[登记表](../../../evidence.json)保留，未知为 null。当前源码未重新验收，经营收益未验证。新测试按[测试目录](../../../../TEST_CATALOG.md)和[session 模板](../../../../TEST_SESSION_TEMPLATE.md)归档，不覆盖旧结果。
