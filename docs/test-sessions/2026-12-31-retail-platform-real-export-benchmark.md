# Test Session: 2026-12-31 Retail platform real-export forecast benchmark

## Session metadata

| Field | Value |
|---|---|
| Session ID | `2026-12-31-retail-platform-real-export-benchmark` |
| Date / timezone | 2026-12-31, Asia/Shanghai |
| Operator | coding agent |
| Branch | POS docs on `main`; AI-services commit `c3c287f1d7e82849830c1ffc369ce26664942e89` on `main` |
| Environment | Windows workstation, Python 3.13.5, read-only PostgreSQL exports |
| Scope | Run the canonical V2 M1 rolling multi-model benchmark on real Demo/SKR historical exports |
| Business writes | 0 |

## Why this change was made

The rolling multi-model benchmark was previously verified only with offline fixtures. This slice adds a real-export history adapter and a CLI runner so the canonical engine can be compared with deterministic baselines on the actual Orithos sales and inventory history. The benchmark remains an evaluation report: it does not promote a model, change the production forecast engine, or alter replenishment/purchase rules.

## Implementation summary

- Added `retail_platform/onboarding/pos_export_history.py`, which turns a read-only `orithos_retail_evaluation_v1` export into the benchmark's canonical daily history. It keeps only completed sales, preserves negative completed-sale quantities and produces findings, builds a calendar for the requested window, marks sold-out days from inventory observations, and treats null inventory quantity as unknown rather than as stockout.
- Added `retail_platform/evaluation/model_benchmark.py` CLI runner `eval/run_model_benchmark.py` with report metadata (`exportSource`, coverage dates, censoring semantics, window/cohort counts, `evaluationSeriesSha256`).
- Updated `retail_platform/README.md` and historical `retail_platform/DESIGN.md` with the real-export driver and observed limitations. No POS application code, database, production forecast output or business workflow changed.

## Suites executed

| Suite ID | Test command or workflow | Result | Notes |
|---|---|---|---|
| `AI-001` | `python -m pytest tests/test_pos_export_history.py -q` | PASS: 3 passed | Loader semantics, mixed SKU/calendar cases and null inventory handling |
| `AI-002` | `python -m pytest tests eval/test_report_manifest.py -q` | PASS: 148 passed | Full local offline suite; fixture/synthetic data only |
| `AI-003` | `python -m compileall -q retail_platform eval`; `git diff --check` | PASS | Syntax and whitespace checks only |
| `DATA-001` | `eval/run_model_benchmark.py` against fresh read-only Demo export, requested 103-day and 180-day windows | PASS: both `COMPLETE`, 4 windows, `productionGate=false` | Real read-only data, no write; reports in untracked local evidence |
| `DATA-002` | `eval/run_model_benchmark.py` against fresh read-only SKR export, requested 103-day and 180-day windows | PASS: both `COMPLETE`, 4 windows, `productionGate=false` | Identical evaluation series to Demo (mirrored data), not independent replications |
| `DEPLOY-001` | Dokploy `orithos` / `production` / `ai-services` Compose deployment page | PASS: `1. Done` for exact commit `c3c287f1...` | Deployment page shows the matching commit |
| `HEALTH-001` | `GET https://ai.orithos.com.au/healthz` | PASS: HTTP 200 `{"status":"UP","service":"ai-gateway"}` | Process health only; not a tenant runtime SHA or online evaluation call |

## Data and results

- Source is the existing read-only `orithos_retail_evaluation_v1` snapshot exported through the documented PostgreSQL read-only calibration exception; no business write or source transaction occurred. `data_as_of`/exports are point-in-time captures. Reports are stored outside the repository under `v1/.local/model-benchmark-*.json` and contain no raw credentials.
- Protocol: rolling origins, 7-day horizon, 4 non-overlapping windows, minimum 28 training days, pooled SKU-days; closed and stockout-flagged holdout days are excluded for every model. The 103-day run covers 2026-09-19 through 2026-12-30 (coverage-aligned) and has 2,486 SKUs; the 180-day requested sale window covers 2026-07-04 through 2026-12-30 with 2,757 SKUs. Inventory coverage in both runs is only 2026-09-19 through 2026-12-30, so stockout censoring is unavailable before 2026-09-19; the 103-day run is the primary comparison.
- 103-day inputs: 16,086 completed sales, 31,379 lines, 253,219 inventory rows for sold SKUs, 8 null-quantity inventory rows, 10,836 stockout SKU-days, 1 trading closure, 4 negative-unit SKU-days and 55 negative completed-sale lines. 180-day inputs: 27,459 sales, 53,344 lines, 281,029 inventory rows, 19,861 stockout SKU-days, 1 closure, 5 negative-unit SKU-days and 158 negative completed-sale lines. The 16 null-quantity rows reported by the earlier baseline check are retained as unknown; only 8 fall in the 103-day benchmark window. Evaluated SKU-windows are 8,525 (57,278 observed SKU-days) for 103 days and 8,526 (57,280 observed SKU-days) for 180 days.
- Shared-series evidence: Demo and SKR have identical 103-day and 180-day `evaluationSeriesSha256` values (`31ec1c5c...` and `9ab0805b...`). They are two stores' exports of the same mirrored evaluation series; do not report them as two independent samples or sum their metrics as independent evidence.

| 103-day model | WAPE | Horizon WAPE | P50 pinball | P80 pinball | P90 pinball | P80 coverage | P90 coverage |
|---|---:|---:|---:|---:|---:|---:|---:|
| `production_engine` | 1.3655 | 0.7484 | 0.2136 | 0.2062 | 0.1714 | 0.9278 | 0.9523 |
| `zero_demand_v1` | 1.0000 | 1.0000 | 0.1564 | 0.2503 | 0.2816 | 0.8906 | 0.8906 |
| `moving_average_28_v1` | 1.3823 | 0.7802 | 0.2162 | 0.2435 | 0.1859 | 0.9173 | 0.9299 |
| `croston_sba_v1` | 1.4428 | 0.8037 | 0.2257 | 0.2473 | 0.1877 | 0.9164 | 0.9291 |

- The production engine's P80/P90 pinball losses are lower than the deterministic baselines overall, but its P50 pinball is worse than always-zero and its WAPE is above 1 (meaning forecast total error exceeds actual units in zero-heavy catalogue). The zero-demand model is the best P50 baseline in the evaluated `best_selling`, `ordinary` and `intermittent` segments; `cold_start` had no evaluated rows. The 180-day run shows the same ranking and is not a larger independent sample.
- These are point-in-time, report-only results (`status COMPLETE`, `productionGate=false`, `decision REPORT_ONLY`). No model was trained, promoted, calibrated against operational service levels, or used to change purchase recommendations. Demo/SKR data-only capability gates remain `SHADOW`.

## Summary

- Passed: 3 new loader tests, 148 full local tests, compileall/diff checks, and four real-export benchmark runs (Demo/SKR x 103/180 days).
- Deployed: AI-services Compose shows `1. Done` for exact commit `c3c287f1...`; external `/healthz` is HTTP 200 UP.
- Not run / still open: tenant runtime SHA, live evaluation API call, model promotion, POS application change, online business write, or validated service-level/fill-rate improvement.
- Business impact: no ledger or purchasing data changed; this is real-data evaluation evidence only.

## Follow-up

1. Treat P50 over-forecast as the first model-quality issue: quantify the contribution of zero-heavy/intermittent SKUs and evaluate a zero-demand challenger or shrinkage/selection gate before any promotion.
2. Calibrate P80/P90 empirically only on coverage-complete windows and segment cohorts; report calibration and pinball separately from WAPE. Do not claim a service-level guarantee from the current heuristic bands.
3. Keep Demo/SKR mirrored-series duplication explicit in every experiment report; do not double-count them as independent validation.
4. Continue data-quality remediation (negative completed-sale lines, limited inventory/stockout history, unknown inventory rows, lead-time and receipt lifecycle) before leaving `SHADOW` or enabling business actions.

## Evidence rules

- No credentials, tokens, connection strings or raw customer data are recorded in this session; local exports/reports remain untracked.
- Fixture tests, deployment identity and report-only real-data metrics prove code behavior and observed evaluation results, not production accuracy, service level or business outcomes.
