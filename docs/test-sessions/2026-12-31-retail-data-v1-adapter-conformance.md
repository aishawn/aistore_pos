# Test Session: 2026-12-31 Retail data v1 contract and V1 adapter conformance

## Session metadata

| Field | Value |
|---|---|
| Session ID | `2026-12-31-retail-data-v1-adapter-conformance` |
| Date / timezone | 2026-12-31, Asia/Shanghai |
| Operator | coding agent |
| Branch | `main` (AI-services clean worktree `orithos-ai-services-v2`) |
| Feature commit | `a34919cb1c12df00e8b0911dacff9162472ede30` |
| Environment | Windows workstation, Python local tests, offline fixture data |
| Scope | M0 contract conformance adapter from V1 POS outputs to `retail-data.v1` |
| Business writes | 0 |

## Why this change was made

The approved V2 roadmap puts `retail_platform` on one data contract before any model or replenishment promotion. The prior baseline proved that real Demo/SKR V1 data cannot be treated as executable, but it did not define how V1 quantities, unknown states, provenance and findings map into the canonical contract. This slice adds that boundary so V2 evaluation can use explicit observations instead of silently inventing complete sales, confirmed stock or supplier lead times.

## Implementation summary

- Added `retail_platform/contracts/retail_data_v1.py`: immutable scoped observations for sales, inventory, supplier terms, lead-time observations, zero-demand classes, findings and a small in-memory reference ledger for idempotent upsert and revision evidence. `INVENTORY_POSITION` separates sellable on-hand and confirmed on-order from tentative on-order; UNKNOWN stays null.
- Added `retail_platform/onboarding/v1_contract_adapter.py`: pure mapping functions for `DailySales`, `InventorySnapshot` and `SupplierTerms`. The adapter keeps all V1 gaps explicit instead of filling defaults: missing trading/availability/observation states become UNKNOWN with HIGH findings; the current business day is downgraded from COMPLETE to PARTIAL; negative sales/counts become findings; V1 on-order is never promoted to confirmed; 0 or positive supplier lead-time numbers without explicit MANUAL_CONFIRMED/RECEIPT_CONFIRMED evidence become UNKNOWN/DERIVED_UNCONFIRMED. Scope mismatch is rejected. Every finding carries the source record, version and batch provenance.
- Added `tests/retail_platform/test_v1_contract_adapter.py` with 9 tests covering required units/tax basis, UNKNOWN vs zero, idempotency and revision history, tenant/store scope rejection, raw-to-normalized-to-finding evidence, and the four zero-demand classifications.
- Updated `README.md` with the adapter path and `docs/contracts/retail-data-contract-v1.md` with the M0 mapping rules and V1/V2 boundary. V1 application code, production forecast output and POS remain unchanged.

## Suites executed

| Suite ID | Test command or workflow | Result | Notes |
|---|---|---|---|
| `AI-001` | `python -m pytest tests/retail_platform/test_v1_contract_adapter.py -q` | PASS: 9 passed | Fixture-only contract mapping tests |
| `AI-002` | `python -m pytest tests/retail_platform -q` | PASS: 123 passed | Includes existing forecast, lab and baseline tests |
| `AI-003` | `PYTHONPATH=. python -m pytest -q tests eval/test_report_manifest.py --junitxml=reports/test-runs/ai-services.xml` | PASS: 140 passed | Offline tests; optional model extras may be skipped by their own markers |
| `AI-004` | `python -m pytest eval/test_forecast_backtest.py eval/test_report_manifest.py -q` | PASS: 7 passed, 1 skipped | Optional LightGBM/StatsForecast extras absent locally; no online model call |
| `AI-005` | `python -m compileall -q retail_platform eval`; `git diff --check` | PASS | Syntax and whitespace checks only |
| `DEPLOY-001` | Dokploy `orithos` / `production` / `ai-services` Compose deployment page | PASS: `1. Done` for exact commit `a34919cb...` | Deployment status plus external `/healthz` UP; no tenant runtime SHA endpoint read |

## Data and results

- Test data were synthetic fixtures and existing sanitised/local test exports only. No live PostgreSQL query, no POS API write and no model training were executed in this slice.
- The real Demo/SKR baseline from the preceding session remains the current data evidence: both forecast and replenishment data-only gates are `SHADOW`, because of unconfirmed lead time, missing availability/trading fields, negative completed sale lines, limited inventory history, missing receipt lifecycle and commercial data gaps. The new adapter makes these gaps explicit and testable; it does not resolve them and does not change the gate.
- Unknown values (tentative on-order, unknown lead time, unknown trading state, missing MOQ/case pack, missing tax basis) remain null/UNKNOWN with a finding. They are never treated as zero stock, confirmed supply, full availability or zero lead time.
- The only success path to a confirmed lead time is an explicit confirmed observation with source evidence, confirmation state, reason/method and sample coverage. Supplier text, order notes, PO dates or payment terms are not silently promoted.

## Summary

- Passed: 9 new adapter tests, 123 retail-platform tests, 140 full local tests, benchmark/manifest tests with one optional skip, compileall and diff checks.
- Deployed: AI-services Compose reports Done for the exact push commit `a34919cb...`; `/healthz` returned UP.
- Not run / still open: live adapter conformance against a fresh read-only export, M1 multi-model rolling benchmark, model calibration/promotion, any POS application change, any business write. Real store outcomes and production accuracy are not inferred from fixture tests.
- Business impact: no business data was changed; the adapter is a contract boundary for future evaluation, not an automatic purchasing path.

## Follow-up

1. Re-run the read-only baseline through the V1 adapter and persist contract-level findings; compare the result with the existing `retail_data_contract_baseline_v1` counts.
2. Start M1 rolling benchmarks on historical windows with identical folds, quantile losses (P50/P80/P90), bias/coverage and operational gates; do not promote from an aggregate win alone.
3. Continue data-quality remediation (receipt lifecycle, confirmed lead time, trading/availability state, price/tax/supplier completeness) and keep `SHADOW` until fixed-window validation clears.
4. Record source SHA, data-as-of, train/cutoff windows, fixture vs real scope, and limitations in every subsequent session; never merge retries into a fictitious all-pass run.

## Evidence rules

- No credentials, tokens, connection strings or raw customer data are recorded in this session.
- Fixture tests establish contract behavior, not model accuracy or business outcomes. Deployment identity proves the running revision, not live quality.
