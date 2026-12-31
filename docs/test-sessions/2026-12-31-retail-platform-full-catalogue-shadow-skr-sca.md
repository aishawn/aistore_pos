# Test Session: 2026-12-31 Full-catalogue authenticated SKR/SCA replenishment shadow comparison

## Session metadata

| Field | Value |
|---|---|
| Session ID | `2026-12-31-retail-platform-full-catalogue-shadow-skr-sca` |
| Date / timezone | 2026-12-31, Asia/Shanghai |
| Operator | coding agent |
| Repo / branch | `aishawn/orithos-ai-services`, `main` (worktree `orithos-ai-services-v2`) |
| Source commit | `0e30dcbf33841d049abe0650ed292836123c7bdf` |
| Environment | Public AI gateway `https://ai.orithos.com.au`; Dokploy `orithos` / `production` / `ai-services` |
| Scope | Authenticated read-only readiness and full-catalogue policy-shadow comparison for `skr` and `sca`; no model, POS, supplier or business-data change |
| Business writes | 0 |

## Why this session was run

The earlier authenticated shadow run on 2026-12-31 used the default
`forecast.max_skus_per_run=2,000`, so it evaluated only the top 2,000
demand-ranked SKUs. This session uses the bounded `max_skus` override added in
commit `0e30dcb` to request up to 50,000 SKUs for a read-only shadow
comparison, so all eligible plan inputs in the live export can be compared
without changing the normal plan limit or policy.

## Code and local validation

- `POST /v1/retail/replenishment/shadow-compare` now accepts optional
  `max_skus` from 1 to 50,000. Only shadow comparison uses this override;
  `forecast.max_skus_per_run` and the normal replenishment path are unchanged.
- The report adds `forecastSkuLimit` to make the effective scope explicit.
- Focused `tests/retail_platform/test_policy_shadow.py`: 10 passed.
- Full offline `python -m pytest tests eval/test_report_manifest.py -q`:
  170 passed.
- `python -m compileall -q retail_platform tests` and `git diff --check`
  passed.

## Calls made

The gateway exposes tenant-scoped retail routes under `/v1/retail/{path}` and
forwards them to the retail platform's `/v1/{path}` routes.

- Readiness: `GET https://ai.orithos.com.au/v1/retail/data/readiness?store_id=main`
- Shadow: `POST https://ai.orithos.com.au/v1/retail/replenishment/shadow-compare`
  with JSON `{"store_id":"main","coverage_days":21,"include_unchanged":false,"max_skus":50000}`
- Headers: `Authorization` using `AI_SERVICE_TOKEN` from the ignored POS
  environment, `X-Orithos-Tenant: skr|sca`, and `X-Orithos-Store: main`.
  No credential value is recorded here.
- `GET` and `POST` returned HTTP 200 for both tenants.
- Probe: ignored `.local/live-shadow-probe.ps1` run with `-MaxSkus 50000`.

## Readiness result

| Tenant | Forecast | Forecast status | Replenishment | Status | Blocker | Forecast certificate detail |
|---|---|---|---|---|---|---|
| `skr` | `ADVISORY` | `PARTIAL` | `SHADOW` | `BLOCKED` | `lead_time_coverage` | 4-window rolling horizon-total WAPE 0.435 on 103 best sellers (target 0.4) |
| `sca` | `ADVISORY` | `PARTIAL` | `SHADOW` | `BLOCKED` | `lead_time_coverage` | 4-window rolling horizon-total WAPE 0.471 on 11 best sellers (target 0.4) |

Readiness and replenishment modes are unchanged from the earlier run. The
stores are not eligible for executable replenishment; no confirmed live
supplier lead times exist and forecast certification fails.

## Shadow result

Both reports identify `replenishment_policy_shadow_v1`,
`readinessMode=SHADOW`, `decision=SHADOW_ONLY`, and
`productionGate=false`. Coverage is 21 days and the forecast horizon is 14
days. The request asks for up to 50,000 SKUs; both stores report
`forecastSkuLimit=50000`, `forecastSkippedSkuCount=0`, and
`inventoryUncoveredSkuCount=0`.

| Metric | SKR | SCA |
|---|---:|---:|
| Evaluated SKUs / changed lines | 10,130 | 5,084 |
| Forecast-skipped SKUs | 0 | 0 |
| Inventory-uncovered SKUs | 0 | 0 |
| Canonical `REORDER` rows | 244 | 159 |
| Canonical rows with `draftAllowed=true` | 0 | 0 |
| Canonical rows with `leadTimeConfirmed=true` | 0 | 0 |
| Legacy suggested units | 1,772 | 9,294 |
| Canonical suggested units | 4,927 | 11,563 |
| Suggested units delta | +3,155 | +2,269 |
| Legacy target stock | 15,375.0385 | 9,919.585 |
| Canonical target stock | 18,082.3004 | 11,707.5123 |
| Target stock delta | +2,707.2619 | +1,787.9273 |

### Status transitions

- SKR: `REVIEW_DATA->NO_DEMAND` 800; `NO_DEMAND->NO_DEMAND` 7,044;
  `STOCK_SUFFICIENT->STOCK_SUFFICIENT` 1,906;
  `STOCK_SUFFICIENT->REORDER` 137; `REORDER->REORDER` 107;
  `NO_SUPPLIER->NO_DEMAND` 130;
  `NO_SUPPLIER->STOCK_SUFFICIENT` 3; `NO_SUPPLIER->NO_SUPPLIER` 2;
  `REORDER->STOCK_SUFFICIENT` 1.
- SCA: `NO_DEMAND->NO_DEMAND` 1,368;
  `NO_SUPPLIER->NO_DEMAND` 3,268;
  `STOCK_SUFFICIENT->STOCK_SUFFICIENT` 238; `REORDER->REORDER` 155;
  `NO_SUPPLIER->NO_SUPPLIER` 14;
  `NO_SUPPLIER->STOCK_SUFFICIENT` 12; `REVIEW_DATA->NO_DEMAND` 24;
  `STOCK_SUFFICIENT->REORDER` 4; `REVIEW_DATA->STOCK_SUFFICIENT` 1.
- Canonical REORDER count is `STOCK_SUFFICIENT->REORDER` plus
  `REORDER->REORDER`: SKR 137 + 107 = 244; SCA 4 + 155 = 159.

### Deterministic difference reasons

- SKR: `ISSUE_SET_DIFFERENCE` 10,130; `TARGET_STOCK_DIFFERENCE` 1,786;
  `STATUS_DIFFERENCE` 1,071;
  `COMMERCIAL_OR_DATA_GATE_DIFFERENCE` 933;
  `LEAD_TIME_PROVENANCE_DIFFERENCE` 288;
  `SUGGESTED_UNITS_DIFFERENCE` 174;
  `DRAFT_ALLOWANCE_DIFFERENCE` 108.
- SCA: `ISSUE_SET_DIFFERENCE` 5,084; `STATUS_DIFFERENCE` 3,309;
  `COMMERCIAL_OR_DATA_GATE_DIFFERENCE` 3,305;
  `LEAD_TIME_PROVENANCE_DIFFERENCE` 432;
  `TARGET_STOCK_DIFFERENCE` 424;
  `DRAFT_ALLOWANCE_DIFFERENCE` 155;
  `SUGGESTED_UNITS_DIFFERENCE` 79.

## Comparison with the earlier top-2,000 run

The earlier run remains valid as a top-2,000 snapshot, not as full-store
evidence. With the bounded override:

| Metric | SKR: top 2,000 → full | SCA: top 2,000 → full |
|---|---:|---:|
| Evaluated / changed SKUs | 2,000 → 10,130 | 2,000 → 5,084 |
| Forecast-skipped SKUs | 8,130 → 0 | 3,084 → 0 |
| Canonical `REORDER` rows | 243 → 244 | 159 → 159 |
| Canonical suggested units | 4,903 → 4,927 | 11,563 → 11,563 |
| Canonical target stock | 18,036.6632 → 18,082.3004 | 11,707.5123 → 11,707.5123 |

The fuller scope adds one SKR REORDER row and 24 SKR suggested units relative
to the capped sample. SCA's canonical REORDER, suggested units, and target
stock are unchanged by the cap because all of its REORDER rows were already
inside the top 2,000; its non-REORDER status and issue-set counts expand.
This comparison is still a policy comparison on the same inputs, not forecast
quality, fill-rate, service-level, cost or operator acceptance evidence.

## Evidence

- Untracked raw reports in the AI-services worktree `.local/`:
  `live-shadow-skr-21d-max50000-20261231T062221Z.json` and
  `live-shadow-sca-21d-max50000-20261231T062347Z.json`.
- Reproducible probe script (ignored, untracked):
  `orithos-ai-services-v2/.local/live-shadow-probe.ps1`.
- Deployment: Dokploy `orithos` / `production` / `ai-services` latest
  deployment reports Done for exact commit
  `0e30dcbf33841d049abe0650ed292836123c7bdf`; external
  `GET https://ai.orithos.com.au/healthz` returned HTTP 200 UP.

## Scope and limitations

- `SHADOW`/`BLOCKED` is intentional: confirmed lead-time coverage is zero and
  forecast certification fails for both stores. The report cannot create a
  draft or purchase order.
- Full means all eligible plan inputs in this live export were evaluated
  (`forecastSkippedSkuCount=0`), not that every catalogue product is in scope
  or that future data completeness/sync is guaranteed.
- The live response does not expose a tenant runtime-SHA endpoint. Deployment
  identity is the Dokploy record plus `/healthz`; independent tenant runtime
  SHA was not verified.
- No supplier master data, lead-time confirmation, POS draft, purchase order,
  inventory, model weight, policy threshold or POS application code was
  written or changed.

## Follow-up

1. Give operators a reviewable export of the full-catalogue changed rows and
   obtain explicit acceptance before any canonical-policy promotion.
2. Address confirmed supplier lead-time provenance and forecast certification;
   preserve `SHADOW` until those gates pass.
3. Keep the default 2,000-SKU production limit unchanged; any wider future
   run must remain a bounded, explicit, read-only shadow request.

## Evidence rules

- No tokens, cookies, connection strings or raw customer data are recorded in
  this session.
- `.local/` raw responses are untracked working evidence and must not be
  committed.
