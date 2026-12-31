# Test Session: 2026-12-31 SCA read-only replenishment baseline and forecast benchmark

## Session metadata

| Field | Value |
|---|---|
| Session ID | `2026-12-31-retail-platform-sca-baseline-benchmark` |
| Started / timezone | 2026-12-31, Asia/Shanghai |
| Operator | coding agent |
| Branch | POS docs on `main`; AI-services source fixed at `c1ab20f658d40b6846e96b8c02fbda51a1e64036` |
| Source SHA | AI-services `c1ab20f658d40b6846e96b8c02fbda51a1e64036`; POS runtime not changed by this session |
| Runtime SHA | Not captured in this data-only session; previous AI-services deployment of `c1ab20f...` was `1. Done` and `/healthz` returned UP |
| Environment | Online read-only PostgreSQL export, authenticated read-only POS plan GET, offline report computation |
| Database | Live Orithos ledger, read-only session only |
| Real business writes | 0 |

## Why this session exists

The earlier verbal resource check incorrectly stated that SCA had no baseline and therefore excluded it from the replenishment analysis. SCA (`sca.orithos.com.au`, vendor 152, outlet 205) is an active store with real Orithos sales, inventory, purchasing and a replenishment plan. This session corrects the scope error with point-in-time read-only SCA evidence and a direct comparison against SKR.

No application code changed. The work uses the already deployed V2 contract baseline, export adapter and rolling multi-model benchmark; it does not promote a model, alter replenishment rules, edit supplier master data or write any business record.

## Suites executed

| Suite ID | Test command or workflow | Result | Evidence | Notes/blocker |
|---|---|---|---|---|
| `DATA-001` | `python eval/export_orithos_postgres_readonly.py --env-file <POS .env> --store sca --inventory-days 180 --output .local/retail-v2-baseline-20261231-sca-pg` | PASS | Export manifest; report rows below | `REPEATABLE READ READ ONLY`; completed 2026-12-31T03:56:29Z to 04:00:44Z; no business write |
| `DATA-002` | Authenticated read-only `GET https://sca.orithos.com.au/api/replenishment/plan?coverageDays=21` | PASS | POS `.local/retail-sca-plan-probe.json`; aggregate summary only | HTTP 200; credentials loaded from local env and never printed; no draft or business write |
| `DATA-003` | Build `retail_data_contract_baseline_v1` for SCA from sanitized export and aggregate plan summary | PASS | AI `.local/retail-v2-baseline-20261231-sca-pg/baseline.json` | First run passed the wrapper `{stores:{sca:{summary}}}` instead of the raw summary and correctly reported `LEAD_TIME_SUMMARY_INCOMPLETE`; rerun with raw `plan-summary.json` produced complete evidence |
| `DATA-004` | `python eval/run_model_benchmark.py --export-dir <SCA export> --tenant 152 --store sca --end-date 2026-12-30 --days 103 --horizon-days 7 --windows 4 --output .local/model-benchmark-sca-20261231-103d.json` | PASS: `COMPLETE`, 4 windows, `productionGate=false` | AI `.local/model-benchmark-sca-20261231-103d.json` | Read-only historical evaluation; no model promotion |
| `DATA-005` | Re-read existing SKR 103-day report for comparison | INFO | `v1/.local/model-benchmark-skr-20261230-103d.json` | Not rerun in this session; report is the same `c1ab20f...` source lineage |
| `DOC-001` | `python scripts/check-project-docs.py`; `git diff --check -- <changed docs>` | PASS | Checker: 95 Markdown files, required layout/local links/headings/evidence assertions verified; diff check exit 0 | Documentation-only check; no runtime or business acceptance claimed |

## Data and results

### SCA export and quality baseline

- Source is the live Orithos ledger read through the documented read-only calibration exception. Export rows: products 5,346; product costs 5,346; current inventory 5,088; inventory history 501,808; sales 93,636; sale items 124,113; purchase orders 627; purchase receipts 0; trading closures 0.
- The baseline is a point-in-time data capability ceiling, not a model-quality or business outcome result. Both `forecast` and `replenishment` gates are `SHADOW`, with `review_executable=false`.
- SCA findings: 13 total (10 HIGH, 2 MEDIUM, 1 LOW). HIGH findings cover unverified cost, missing active-product price, missing supplier, missing tax code, unconfirmed derived lead time, unknown lead time, negative completed-sale lines, unconfirmed on-order, and missing per-line availability/trading state. MEDIUM findings are short inventory history and no verified positive supplier MOQ. The LOW finding records that plan scope (641 products) is narrower than active export scope (5,084).

### SCA versus SKR point-in-time data

| Measure | SKR | SCA |
|---|---:|---:|
| Active / tracked products | Not restated here | 5,084 / 5,083 |
| Active products with supplier | 149 missing (earlier baseline) | 1,789 present; 3,295 missing |
| Active products with verified cost | Not restated here | 5,083 |
| Active products with positive price | 38 missing (earlier baseline) | 4,491 present; 593 missing |
| Active products with verified tax | 9 missing (earlier baseline) | 4,970 present; 114 missing |
| Supplier links with positive MOQ | 13,799 missing (earlier baseline) | 2,113 links; 0 positive MOQ |
| Sales business days / completed sales / lines | 1,066 days; 163,691 sales; 320,439 lines | 1,015 days; 93,131 sales; 123,446 lines |
| Inventory days / history rows | 103 days; 1,113,465 rows | 103 days; 501,808 rows |
| Purchase orders / receipt records | 2,488 / 0 | 627 / 0 |
| On-order rows / units | 312 / 6,664 | 6 / 432 |
| Lead time: confirmed / derived / unknown | 0 / 451 / 230 | 0 / 2 / 639 |
| Plan products / recommended SKUs / units | 681 / 244 / 5,822 | 641 / 378 / 10,590 |
| Baseline findings (HIGH / MEDIUM / LOW) | 12 (9 / 2 / 1) | 13 (10 / 2 / 1) |
| Data-only gates | forecast `SHADOW`; replenishment `SHADOW` | forecast `SHADOW`; replenishment `SHADOW` |

SCA's plan reported 263 data gaps (66 supplier gaps, 64 cost gaps), `DATA_INCOMPLETE`, 15,201.58 units of demand shortfall, 19,799 candidate units and 10,590 suggested units at coverage 21 days. All 10,590 suggested units lacked a confirmed lead time (2 plan products had derived values, 639 had unknown values). SKR likewise had no confirmed lead time anywhere in the plan; 451 of its 681 plan products were derived and 230 unknown.

### SCA 103-day rolling forecast benchmark

The benchmark uses four non-overlapping 7-day horizons ending 2026-12-09, 12-16, 12-23 and 12-30; minimum 28 training days; 1,204 evaluated SKU-windows and 8,308 observed SKU-days; closed or stocked-out holdout days are excluded for every model. The SCA evaluation series SHA-256 is `1050619dbe924cc3125ebb938c5d17433eb6cfcdc3ddbb97303ee765d26964bd`, different from the shared Demo/SKR series (`31ec1c5c...`), so SCA is an independent data sample rather than another copy of the mirrored Demo/SKR series.

| 103-day pooled metric | SKR production | SKR zero-demand | SCA production | SCA zero-demand |
|---|---:|---:|---:|---:|
| WAPE | 1.3655 | 1.0000 | 1.4661 | 1.0000 |
| Horizon WAPE | 0.7484 | 1.0000 | 0.8387 | 1.0000 |
| Bias | -0.0763 | -1.0000 | -0.0136 | -1.0000 |
| P50 pinball | 0.2136 | 0.1564 | 0.1930 | 0.1316 |
| P80 pinball | 0.2062 | 0.2503 | 0.1827 | 0.2106 |
| P90 pinball | 0.1714 | 0.2816 | 0.1622 | 0.2369 |
| P80 coverage | 92.78% | 89.06% | 94.57% | 93.16% |
| P90 coverage | 95.23% | 89.06% | 95.47% | 93.16% |

SCA production units were 2,157.26 against 2,187 actual units over the evaluated observations. Production P50 pinball (0.1930) was worse than zero demand (0.1316) and simple baselines; production WAPE (1.4661) was worse than zero demand and the best deterministic baseline, naive last value (1.2894). Production P80/P90 pinball was the best among the tested models on SCA, as it was on SKR. SCA's cohort was dominated by intermittent demand: 1,134 of 1,204 evaluated SKU-windows and 7,820 of 8,308 observed SKU-days. On SKR, regression to zero was strongest for ordinary and intermittent demand, while production's higher-quantile loss was better.

## Summary

- Passed: SCA read-only export, authenticated read-only plan capture, complete contract baseline, and four-window 103-day benchmark.
- Blocked: Data-quality and lead-time gates keep SCA and SKR at `SHADOW`; no authenticated shadow-policy comparison or tenant-level runtime verification was run.
- Failed: No code/test failure in this session. The first baseline invocation used the wrong summary shape and failed closed with `LEAD_TIME_SUMMARY_INCOMPLETE`; corrected input succeeded.
- Not run: model training/promotion, calibration gate approval, supplier or product master-data edits, draft/PO creation, business writes, online acceptance.
- Business impact: None. Inventory occupancy, candidate order value and model pinball scores are not realized savings or service-level outcomes.

## Follow-up

1. Prioritize SCA supplier, price, tax and lead-time remediation, and SKR MOQ/derived-lead remediation, scoped to SKUs that actually need ordering.
2. Define and validate per-store P50/quantile calibration and promotion gates on holdout periods; do not promote a single pooled winner.
3. Run authenticated read-only shadow-policy comparison in both stores and capture tenant runtime SHA before any workflow rollout.
