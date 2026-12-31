# Test Session: 2026-12-31 AI forecasting P80 propagation and pinball evaluation

## Session metadata

| Field | Value |
|---|---|
| Session ID | `2026-12-31-ai-services-forecast-p80-metrics` |
| Started / timezone | 2026-12-31, Asia/Shanghai |
| Operator | coding agent |
| Branch | `main` (feature repo `orithos-ai-services`, clean worktree `orithos-ai-services-v2`) |
| Source SHA | `b4b7d78c1c2d02f21881b30eae9b1d73b24d9e61` |
| Runtime / deployment identity | Dokploy `ai-services` Compose `1. Done` for `b4b7d78c1c2d02f21881b30eae9b1d73b24d9e61`; no application runtime SHA endpoint was read |
| Environment | Windows workstation; local Python 3.11 tests only; Dokploy deployment inspected through authenticated headless Chrome/Playwright; no POS application build or business write |
| Database | not applicable (offline engine, unit tests, and synthetic/in-memory fixtures) |
| Real business writes | 0 |

## Why this change was made

The V2 replenishment forecast plan requires quantile outputs to be complete and testable before any order target is changed: P50 remains the point forecast, P80 is the uncertainty buffer used by the order target, and P90 remains the upper review bound. The canonical `retail_platform` engine did not expose `daily_p80`, and neither the certification lab nor the multi-model benchmark measured pinball loss. Without those fields, a model could appear to improve WAPE while having poorly calibrated order quantiles, and there was no shared metric for comparing candidate models.

## Implementation summary

- `retail_platform/engines/forecast.py`: `SkuForecast` now carries `daily_p80`; direct forecast output clamps P80 to `[P50, P90]`, cold-start/coarse fallbacks interpolate P80 between the existing P50 and P90 heuristics at the normal-quantile ratio, and seasonal scaling/closure-day transforms preserve it. Serialization includes `daily_p80`.
- `retail_platform/evaluation/lab.py`: the holdout certification path reports `quantileMetrics` with mean pinball loss for P50/P80/P90 and empirical P80/P90 coverage on the same evaluated SKU/day set as the existing metrics. Stockout-flagged days remain excluded. Daily pinball is not mislabeled as period-total service, and WAPE/challenger gates are unchanged. Rolling/challenger aggregates document their averaging rule.
- `eval/run_forecast_backtest.py`: all installed and experimental benchmark models plus the zero-demand baseline now report summed pinball loss for P50/P80/P90 overall, per segment, and per fold; existing `reportVersion` remains `forecast_backtest_v1` as the addition is backward-compatible. `metricDefinition` states that the loss is a sum and must be divided by observations for the mean.
- Tests added in `tests/retail_platform/test_forecast_*` and `eval/test_forecast_backtest.py` cover quantile-weighted pinball math, ordered P80 output, cold-start ordering, seasonality and closure propagation, stockout-day exclusion, rolling-window aggregation, constant quantile intervals, and benchmark aggregation.
- `retail_platform/README.md`, `retail_platform/DESIGN.md`, and root `README.md` were updated to distinguish P80/P90 calibration diagnostics from WAPE release gates and to document the additive benchmark metrics.

## Suites executed

| Suite ID | Test command or workflow | Result | Evidence | Notes/blocker |
|---|---|---|---|---|
| `AI-001` | Focused: `python -m pytest tests/retail_platform/test_forecast_quantile_metrics.py tests/retail_platform/test_forecast_certification.py tests/retail_platform/test_forecast_features.py tests/retail_platform/test_forecast_seasonality.py -q` | PASS, 27 passed in 0.54s | pytest output | Pure CPU, no external services or writes |
| `AI-002` | Multi-model benchmark: `python -m pytest eval/test_forecast_backtest.py -q` | PASS, 5 passed, 1 skipped | pytest output | Skipped tests require optional StatsForecast/LightGBM extras not installed locally |
| `AI-003` | Full CI-command suite with `PYTHONPATH=.`: `python -m pytest -q tests eval/test_report_manifest.py --junitxml=reports/test-runs/ai-services.xml` | PASS, 123 passed in 5.84s | `reports/test-runs/ai-services.xml` | Local JUnit artifact is not committed; remote CI was not queried |
| `DEPLOY-001` | Dokploy `orithos` / `production` / `ai-services` Compose deployments page | PASS: `1. Done` for `b4b7d78c1c2d02f21881b30eae9b1d73b24d9e61`; previous Done `2abde70a...` | `/dashboard/project/ewJIOao2VS7KNdhRg7rzn/environment/9RNFH68veP4p9K47vtMfl/services/compose/n9P_rkiIncyltEzhq6gRP?tab=deployments` (authenticated) | Deployment status is the release identity; no runtime `/version` or authenticated evaluation response was available |
| `ONLINE-001` | External gateway probes: `GET https://ai.orithos.com.au/healthz` and `/openapi.json`; `GET /v1/retail/tools` with local POS env token and tenant header | INFO only | Gateway health returned `UP`; `/v1/retail/tools` returned HTTP 307 to `/platform/stores` (POS Next middleware) | This host/path could not confirm the tenant-scoped retail platform or its runtime SHA; not counted as online acceptance |

## Summary

- Passed: focused retail-platform quantile/feature certification tests (27), benchmark tests (5 passed, 1 skipped), full local CI-command suite (123), and Dokploy deployment `Done` for the exact pushed commit.
- Blocked / not verified: remote CI logs, tenant-scoped retail platform API smoke, live P80 metrics on SKR/Demo, and business-impact validation. The deployment is known from Dokploy; no runtime SHA endpoint was observed.
- Not run: Docker image build locally, production database access, forecast model promotion, replenishment target change, and any POS business write.
- Business impact: none from verification. This slice makes P80 available in the canonical engine, makes quantile calibration visible in certification output, and gives every benchmark model a comparable pinball metric. It does not promote a model, change WAPE gates, or claim improved fill rate or stock-out outcomes.

## Follow-up

1. Verify the deployed `retail_platform` evaluation output on an approved read-only endpoint/tenant once the external gateway path or authenticated access is confirmed.
2. Use real SKR/Demo holdout data to inspect pinball and P80/P90 coverage by segment before changing quantile weights or order targets.
3. Continue the V2 plan with data-contract/quality gates and the next model-comparison slice; do not treat this offline calibration slice as production purchasing acceptance.

## Evidence rules

- These are local fixture tests, a local benchmark run, and a deployment-status observation; they do not prove live model quality, live evaluation API behavior, or business outcomes.
- No secrets, cookies, tokens, connection strings, or customer data are recorded in this session.
