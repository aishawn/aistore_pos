# Test Session: 2026-12-31 Retail platform rolling multi-model forecast benchmark

## Session metadata

| Field | Value |
|---|---|
| Session ID | `2026-12-31-retail-platform-multi-model-benchmark` |
| Date / timezone | 2026-12-31, Asia/Shanghai |
| Operator | coding agent |
| Branch | `main` (AI-services clean worktree `orithos-ai-services-v2`, detached at exact commit) |
| Feature commit | `383abace5ad43b3f07aa7df5e9daeeb133d3ccb5` |
| Environment | Windows workstation, Python local tests, offline fixture data |
| Scope | M1 canonical rolling-origin multi-model forecast benchmark and report-only API |
| Business writes | 0 |

## Why this change was made

V2 still lacked one canonical comparison surface for deterministic baselines and the production forecast engine. Research scripts under `eval/` existed, but the platform contract needed a shared rolling-origin cohort, explicit censoring of closed/stocked-out holdout days, consistent point and quantile metrics, and a report that cannot silently promote a model. This slice adds that comparison as report-only M1 infrastructure; it does not change the production engine, POS ledger, or replenishment gates.

## Implementation summary

- Added `retail_platform/evaluation/model_benchmark.py` with `ForecastModelBenchmark.run(...)` and report schema `forecast_model_benchmark_v1`. It compares `zero_demand_v1`, `naive_last_value_v1`, moving averages 7/14/28, weighted moving average 14, exponential smoothing, weekday seasonal naive and Croston-SBA against `production_engine` over non-overlapping rolling origins and one shared SKU cohort.
- Holdout days flagged closed or stocked out are censored for every model; other zero-demand days remain. P50 metrics are WAPE, horizon WAPE and bias; quantile metrics are pinball loss for P50/P80/P90 and empirical P80/P90 coverage. Baseline P80/P90 bands use training-day residual quantiles and are labeled heuristics, not calibrated service levels.
- Reports include per-window, pooled, per-segment, best-by-segment and challenger-versus-best-baseline views. `productionGate=false`, status is `COMPLETE`/`INCOMPLETE`, and completeness requires every requested window to meet `minSkusPerWindow` and every model to be scored on positive observed demand. An incomplete or winning report never authorizes model promotion.
- Added `POST /v1/evaluation/model-benchmark` (`ModelBenchmarkRequest`, same rolling settings as backtest) and `RetailPlatform.benchmark_models(...)`; stored reports use evaluation kind `forecast_model_benchmark`. Updated `retail_platform/README.md` and the historical `retail_platform/DESIGN.md`; POS application code, database, production forecast output and replenishment workflow were not changed.

## Suites executed

| Suite ID | Test command or workflow | Result | Notes |
|---|---|---|---|
| `AI-001` | `python -m pytest tests/retail_platform/test_model_benchmark.py -q` | PASS: 4 passed | Shared cohort, censoring, metric completeness and report-only contract |
| `AI-002` | `python -m pytest tests/retail_platform/test_model_benchmark.py tests/retail_platform/test_api.py tests/retail_platform/test_end_to_end.py -q` | PASS: 12 passed | Focused benchmark, API and end-to-end tests |
| `AI-003` | `python -m pytest tests eval/test_report_manifest.py -q` | PASS: 145 passed | Full local offline suite; fixture/synthetic data only |
| `AI-004` | `python -m pytest eval/test_forecast_backtest.py -q` | PASS: 5 passed, 1 skipped | Optional LightGBM path skipped where extras are absent; no online provider call |
| `AI-005` | `python -m compileall -q retail_platform eval`; `git diff --check` | PASS | Syntax and whitespace checks only |
| `DEPLOY-001` | Dokploy `orithos` / `production` / `ai-services` Compose deployment page | PASS: `1. Done` for exact commit `383abace5ad43b3f07aa7df5e9daeeb133d3ccb5` | Deployment page shows the matching commit; no tenant runtime SHA endpoint read |
| `HEALTH-001` | `GET https://ai.orithos.com.au/healthz` | PASS: HTTP 200 `{"status":"UP","service":"ai-gateway"}` | Process health only; does not prove tenant evaluation output or model quality |

## Data and results

- Tests used synthetic/offline fixtures only. No live Demo/SKR export, database query, POS API write or model training was executed in this slice.
- The benchmark is deliberately report-only and `productionGate=false`. It does not promote a model or alter WAPE/challenger gates, production forecast weights, replenishment targets or purchasing rules.
- Existing Demo/SKR `retail-data.v1` baselines remain `SHADOW` for both forecast and replenishment because of unconfirmed lead time, missing availability/trading state, negative completed sale lines, limited inventory history, missing receipt lifecycle and commercial data gaps. This slice does not change those gates.
- No real-data accuracy, fill-rate, stockout or holding-cost result is claimed. The next step is to run this canonical benchmark on sanitized historical exports with fixed windows and then assess calibration and operational gates.

## Summary

- Passed: 4 new benchmark tests, 12 focused tests, 145 full local tests, 5 passed/1 skipped eval backtest, compileall and diff checks.
- Deployed: AI-services Compose reports `1. Done` for exact commit `383abace...`; external `/healthz` is HTTP 200 UP.
- Not run / still open: real Demo/SKR rolling benchmark, real-data calibration/promotion, tenant runtime SHA, live evaluation endpoint call, any POS application change, any business write.
- Business impact: no ledger or purchasing data changed; this is evaluation infrastructure only.

## Follow-up

1. Run `ForecastModelBenchmark` against fresh sanitized Demo/SKR exports with fixed rolling windows, shared cohorts and explicit censoring metadata; record source SHA, data-as-of, window boundaries and segment coverage.
2. Compare deterministic baselines, `production_engine` and challenger results using WAPE, horizon WAPE, bias, P50/P80/P90 pinball and empirical coverage; do not promote from a single aggregate win.
3. Calibrate P80/P90 against realized demand and cost/service-level objectives only after real-data results exist; report `INCOMPLETE` honestly when cohorts or positive-demand coverage are insufficient.
4. Continue data-quality remediation (receipt lifecycle, confirmed lead time, availability/trading state, price/tax/supplier completeness) and keep Demo/SKR gates `SHADOW` until fixed-window validation clears.

## Evidence rules

- No credentials, tokens, connection strings or raw customer data are recorded in this session.
- Fixture tests and deployment identity prove code behavior and running revision only, not live model accuracy, service level or business outcomes.
