# 2026-12-31 — POS native V1 replenishment fallback read-only drill

- Date / environment: 2026-12-31 Asia/Shanghai; Windows local workspace. Probe at `2026-12-31T12:02:59.962Z`.
- POS source: `032ce96f121f3b74af1d9bf94fd143d779174680` (`main`). No code, AI-services, model, policy, gate, or master-data change in this round.
- Target: existing native POS read path `GET /api/replenishment/plan` on SKR (`skr.orithos.com.au`) and SCA (`sca.orithos.com.au`), with `coverageDays=21` and with `mode=exceptions`.
- Scope: authenticated, read-only `GET` requests using ignored local credentials. No approval, draft RFQ, purchase order, receipt, stock movement, supplier edit, or other business write.
- Probe script and sanitized evidence are local/ignored: `orithopos-master/.local/probe-v1-replenishment-fallback-20261231.mjs` and `orithopos-master/.local/v1-replenishment-fallback-20261231.json`.

## Why this drill

ADR-0001 requires V1 to remain available as a fallback while V2 advances. Earlier rounds recorded V2 gates, shadow comparisons, and worker evidence, but did not record a direct check of the native POS V1 replenishment read path after the V2/POS slices. This drill checked whether that native read path still returns plans and whether draft creation remains blocked.

## Observed results (read-only)

| Store | Company | Version (frontend/backend) | Default plan | READY / REVIEW_DATA | Suggested SKU / units | Lead-time sources | Draft workflow |
|---|---|---|---|---|---|---|---|
| SKR | Cellarbrations at St Kilda Road | `032ce96f121f3b74af1d9bf94fd143d779174680` | HTTP 200, code 0, 667 products | 250 / 417 | 250 / 6,126 | UNKNOWN 223; DERIVED_PO_DUE_DATE 444 | `draftEnabled=false`, `READ_ONLY_PREVIEW` — 8 invalid inventory snapshots |
| SCA | Savvy Cellars Altona | `032ce96f121f3b74af1d9bf94fd143d779174680` | HTTP 200, code 0, 644 products | 383 / 261 | 383 / 10,714 | UNKNOWN 642; DERIVED 2 | `draftEnabled=false`, `READ_ONLY_PREVIEW` — draft RFQ disabled in environment |

- Both stores logged in with HTTP 200 and `/api/public/version` returned the same frontend/backend commit `032ce96f…` (`builtAt` 2026-12-31T11:56:58Z / 11:56:57Z). Plan timestamps were `2026-12-31T12:03:25.938Z` (SKR) and `2026-12-31T12:03:40.534Z` (SCA).
- Both plans had `historyDays=56`, `periodDays=21`, `coverageDays=21`, `forecast.enabled=true`, `forecast.status=AVAILABLE`, `forecast.modelSelection=per_product_selected`, `forecast.modelVersion=8`, and `inventoryHistory.status=FRESH` (SKR: 36 observed days, 8 invalid snapshots, 10,862 expected/captured; SCA: 16 observed days, 0 invalid snapshots, 5,083 expected/captured).
- SKR warnings/coverage: `coverageOnlyTarget` 259 products, `warningProductCount` 259. SCA: `coverageOnlyTarget` 497, `warningProductCount` 497. SKR workflow disable reason is the inventory snapshot quality message; SCA's is `Draft RFQ creation is disabled in this environment.`
- `mode=exceptions` returned HTTP 200 and the same product count/status totals for both stores (667 SKR, 644 SCA).

## Interpretation and limits

- This confirms the native POS V1 replenishment read path still serves SKR/SCA plans in a read-only preview while draft creation is blocked for environment/data reasons. It does **not** prove that V2 can be switched off, that AI-services can fail over, or that a production data rollback/cutover was exercised.
- `forecast.enabled=true` shows the native path still uses POS's local forecast service (model version 8). This is a recurring V1 path check, not a controlled outage, dependency-isolation, or runtime rollback test.
- No UI/operator acceptance, no approved handoff consumption, no draft/purchase/receipt or supplier confirmation, and no Demo call was made. All V2 gates remain unchanged (`forecast=ADVISORY`, `replenishment=SHADOW/BLOCKED` on live stores as recorded in the V2 evidence).
