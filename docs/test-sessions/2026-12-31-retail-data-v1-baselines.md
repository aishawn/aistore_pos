# Test Session: 2026-12-31 Retail data v1 read-only baseline (Demo and SKR)

## Session metadata

| Field | Value |
|---|---|
| Session ID | `2026-12-31-retail-data-v1-baselines` |
| Started / timezone | 2026-12-31, Asia/Shanghai |
| Operator | coding agent |
| Branch | `main` (feature repo `orithos-ai-services`, clean worktree `orithos-ai-services-v2`) |
| Source SHA | `359f1f93a573c8a2071460144723a9bfb3a072b8` |
| Runtime / deployment identity | Dokploy `ai-services` Compose `1. Done` for `359f1f93a573c8a2071460144723a9bfb3a072b8`; `/healthz` HTTP 200 `UP`; no tenant runtime SHA endpoint read |
| Environment | Windows workstation, local Python tests, direct read-only PostgreSQL export, authenticated headless-Chrome deployment check |
| Database | Live Orithos ledger `postgres` for read-only export; no writes, DDL, or locks requested |
| Real business writes | 0 |

## Why this change was made

V2 needs a reproducible, store-level view of whether the real Orithos data can support evaluation and replenishment decisions, not just a policy document. The existing API exporter could not finish deep pagination within the timeout, while the live ledger already contained the records needed for a M0 baseline. The slice therefore adds two explicit M0 tools: a sanitised, read-only PostgreSQL export adapter for this failure mode and a `retail-data.v1` baseline builder that turns an export plus an aggregate plan summary into coverage, quality findings, and capability ceilings.

## Implementation summary

- `eval/export_orithos_postgres_readonly.py` opens a `REPEATABLE READ READ ONLY` PostgreSQL session and streams sanitised domains to the existing export layout. It excludes customer data and integration raw payloads, refuses write statements, and is not a runtime data source. It is an exception for calibration when API pagination is not viable; fixing API keyset pagination remains the preferred path.
- `retail_platform/onboarding/contract_baseline.py` builds `retail_data_contract_baseline_v1` from products, sales, inventory history, purchase orders/receipts, trading closures, optional plan summary, and source limitations. Unknown values stay `null`; duplicate/scope/invalid records become findings; the report never grants `REVIEW_EXECUTABLE`. Only findings whose `applies_to` includes the capability affect its gate. The baseline includes `completed_item_count` and streams `.jsonl` domains.
- `tests/retail_platform/test_contract_baseline.py` adds 8 tests for report shape, unknown preservation, anomaly findings, history gaps, stale snapshots, manifest handling, scope isolation, incomplete plan summaries, and streamed JSONL parity.
- `README.md` documents the baseline commands, data boundary, and why a direct read-only adapter is not a production data source. No POS application code, POS API, database schema, model weights, purchase workflow, or business data changed.

## Suites executed

| Suite ID | Test command or workflow | Result | Evidence | Notes/blocker |
|---|---|---|---|---|
| `AI-001` | Focused: `python -m pytest tests/retail_platform/test_contract_baseline.py -q` | PASS, 8 passed | pytest output | Fixture/temp-directory data only |
| `AI-002` | `PYTHONPATH=. python -m pytest -q tests eval/test_report_manifest.py eval/test_forecast_backtest.py` | PASS, 136 passed, 1 skipped | pytest output | Optional StatsForecast/LightGBM extras not installed; no remote CI queried |
| `AI-003` | `python -m compileall -q retail_platform/onboarding/contract_baseline.py eval/export_orithos_postgres_readonly.py`; `git diff --check` | PASS | command output | Static syntax/whitespace checks only |
| `DATA-001` | Direct read-only PostgreSQL export for Demo and SKR, inventory window 180 days, then `python -m retail_platform.onboarding.contract_baseline` | PASS: both baseline JSON files produced | `.local/retail-v2-baseline-20261231-pg/demo/baseline.json`, `.local/retail-v2-baseline-20261231-pg/skr/baseline.json` (untracked) | API exporter had timed out at deep pages; direct adapter was used. Data were not a single API-transaction snapshot; data-as-of and age recorded in each report. |
| `DEPLOY-001` | Dokploy `orithos` / `production` / `ai-services` Compose deployments page | PASS: `1. Done` for `359f1f93a573c8a2071460144723a9bfb3a072b8` | authenticated deployment page | Deployment status is the release identity; health returned HTTP 200 `UP`; live evaluation output was not called |

## Baseline results

Both stores returned `SHADOW` for `forecast` and `replenishment`; `review_executable=false`. The data-only ceiling never grants `REVIEW_EXECUTABLE`.

| Metric | Demo | SKR |
|---|---:|---:|
| Products / active / tracked active | 11,536 / 10,868 / 10,862 | 11,536 / 10,868 / 10,862 |
| Active with supplier / price / tax / cost / valid case | 10,719 / 10,830 / 10,859 / 10,868 / 10,868 | 10,719 / 10,830 / 10,859 / 10,868 / 10,868 |
| Sales rows / completed rows / completed items | 164,782 / 163,686 / 320,433 | 164,787 / 163,691 / 320,439 |
| Sales business days / span | 1,066 / 1,072 | 1,066 / 1,072 |
| Inventory business days / rows / current rows | 103 / 1,113,465 / 10,871 | 103 / 1,113,465 / 10,871 |
| On-order rows / units | 304 / 6,651 | 312 / 6,664 |
| Purchase orders / receipts | 2,488 / 0 | 2,488 / 0 |
| Plan products / recommended SKUs / recommended units | 1,323 / 6 / 42 | 681 / 244 / 5,822 |
| Plan lead source: confirmed / derived / unknown | 0 / 0 / 1,323 | 0 / 451 / 230 |
| Recommended SKUs missing confirmed lead time | 6 | 244 |
| Inventory snapshot age at generation | 13.1 h | 13.1 h |
| Findings: critical / high / medium / low | 0 / 8 / 2 / 1 | 0 / 9 / 2 / 1 |

Key findings:

- Neither store has any confirmed `MANUAL` lead time in the plan scope. SKR also has 451 derived (`DERIVED_PO_DUE_DATE`) plan-scope values and 230 unknown; Demo has 1,323 unknown. These are unconfirmed and cannot become executable lead-time assumptions.
- Both stores have only 103 distinct inventory snapshot days (below the 180-day baseline target), 620 completed sale lines with negative quantities, 38 active products missing a selling price, 149 active products missing a supplier term, and 9 active products missing product/cost tax codes.
- Both stores have 320,433 (Demo) / 320,439 (SKR) completed sale items without per-line availability/stockout or explicit trading-state fields. On-order rows have no confirmed/tentative or expected-receipt state. Purchase orders exist but no receipt records were exported, so actual receipt lead time cannot be measured.
- 13,799 supplier links lack a positive MOQ; case/MOQ rounding is not fully verified. Plan summary product counts differ from the active-product export scope (LOW), so the plan summary is not treated as a full-store denominator.
- `forecast` is `SHADOW` due to negative completed sale lines and missing availability/trading state; `replenishment` is additionally limited by price/supplier/tax gaps, unconfirmed lead time, on-order confirmation, and the same sales-state findings.

## Summary

- Passed: 8 baseline tests, 136 full local AI-services tests (1 optional skip), compile/static checks, and generation of real Demo and SKR baseline reports.
- Blocked / not verified at session creation: adapter conformance tests beyond fixture coverage, live model accuracy/calibration on real data, actual purchase receipt lead times, and any upgrade from `SHADOW` to executable decisions.
- Not run: business writes, POS application build/deploy, model promotion, forecast/evaluation API calls against a tenant runtime, or supplier master-data edits.
- Business impact: none from verification. The baseline converts the V2 contract requirements into concrete, reproducible data findings and blocks over-claiming from incomplete source data.

## Follow-up

1. Fix the remaining contract adapter gaps and add conformance tests for availability/trading state, on-order confirmation, purchase receipt lifecycle, and keyset pagination.
2. Use the baseline findings to sequence data-quality remediation: actual receipt timestamps and confirmed lead times, tax/price/supplier completeness, negative-return traceability, and availability/trading observations.
3. Keep forecast and replenishment at `SHADOW` until the blocking findings are resolved and a real-data rolling benchmark validates pinball, bias, and target calibration.
4. Re-run the baseline after data remediation and after any exporter/schema change; report source SHA, data-as-of, and snapshot age each time.

## Deployment record

- Source `359f1f93a573c8a2071460144723a9bfb3a072b8` was pushed to `aishawn/orithos-ai-services` `main`.
- At the initial Dokploy check, deployment `1` was `Running` for that hash. A subsequent authenticated check showed `1. Done` with `feat(retail-platform): add retail-data v1 baselines` and commit `359f1f93a573c8a2071460144723a9bfb3a072b8`.
- External `GET https://ai.orithos.com.au/healthz` returned HTTP 200 `{"status":"UP","service":"ai-gateway"}`. This confirms gateway health only; no tenant-scoped runtime SHA or deployed evaluation response was read.

## Evidence rules

- Raw exports and baseline JSON files are untracked local evidence containing only sanitised/aggregate data; they are not committed. No secrets, cookies, tokens, connection strings, or customer data are recorded here.
- Local tests prove code and fixture behavior only. The real-store findings prove data at the recorded `data_as_of` time, not a stable business outcome or a single cross-domain snapshot.
- Deployment status is not online model or business acceptance.
