# Test Session: 2026-12-31 Authenticated live SKR/SCA replenishment shadow comparison

## Session metadata

| Field | Value |
|---|---|
| Session ID | `2026-12-31-retail-platform-live-shadow-skr-sca` |
| Date / timezone | 2026-12-31, Asia/Shanghai |
| Operator | coding agent |
| Repo / branch | `aishawn/orithos-ai-services`, `main` (worktree `orithos-ai-services-v2`) |
| Source commit | `4416c54152e050a354aadbb8da3c81353a5e27cd` |
| Environment | Public AI gateway `https://ai.orithos.com.au`; Dokploy `orithos` / `production` / `ai-services` |
| Scope | Authenticated read-only readiness and policy-shadow comparison for `skr` and `sca`; no code, model, POS, supplier or business-data change |
| Business writes | 0 |

## Why this session was run

Earlier probes used the public gateway root path
`/v1/replenishment/shadow-compare`; those probes returned HTTP 403 (and a
Python urllib probe was blocked by Cloudflare with error 1010). Those results
did not establish that an authenticated tenant-scoped shadow comparison was
unavailable. This session calls the supported gateway route with the
preconfigured service token and explicit tenant/store headers, and records
the live read-only evidence.

## Calls made

The gateway exposes tenant-scoped retail routes under `/v1/retail/{path}` and
forwards them to the retail platform's `/v1/{path}` routes.

- Readiness: `GET https://ai.orithos.com.au/v1/retail/data/readiness?store_id=main`
- Shadow: `POST https://ai.orithos.com.au/v1/retail/replenishment/shadow-compare`
  with JSON `{"store_id":"main","coverage_days":21,"include_unchanged":false}`
- Headers: `Authorization` using `AI_SERVICE_TOKEN` from the ignored POS
  environment, `X-Orithos-Tenant: skr|sca`, and `X-Orithos-Store: main`.
  No credential value is recorded here.
- `curl.exe` was used for the probes; Python urllib hit Cloudflare 1010.
- Both readiness and shadow returned HTTP 200 for both tenants.

## Readiness result

| Tenant | Forecast | Forecast status | Replenishment | Status | Blocker | Forecast certificate detail |
|---|---|---|---|---|---|---|
| `skr` | `ADVISORY` | `PARTIAL` | `SHADOW` | `BLOCKED` | `lead_time_coverage` | 4-window rolling horizon-total WAPE 0.435 on 103 best sellers (target 0.4) |
| `sca` | `ADVISORY` | `PARTIAL` | `SHADOW` | `BLOCKED` | `lead_time_coverage` | 4-window rolling horizon-total WAPE 0.471 on 11 best sellers (target 0.4) |

The two stores are not eligible for executable replenishment; this is the
expected safety-gate behavior with no confirmed live supplier lead time and
uncertified forecasts.

## Shadow result

Both reports identify the report version `replenishment_policy_shadow_v1`,
`readinessMode=SHADOW`, `decision=SHADOW_ONLY`, and
`productionGate=false`. Coverage is 21 days and the forecast horizon is 14
days. The platform evaluates the top 2,000 demand-ranked SKUs for the
run; the rest are not part of this comparison.

| Metric | SKR | SCA |
|---|---:|---:|
| Evaluated SKUs | 2,000 | 2,000 |
| Changed SKUs | 2,000 | 2,000 |
| Forecast-skipped SKUs | 8,130 | 3,084 |
| Inventory-uncovered SKUs | 0 | 0 |
| Canonical `REORDER` rows | 243 | 159 |
| Canonical rows with `draftAllowed=true` | 0 | 0 |
| Canonical rows with `leadTimeConfirmed=true` | 0 | 0 |
| Legacy suggested units | 1,748 | 9,294 |
| Canonical suggested units | 4,903 | 11,563 |
| Suggested units delta | +3,155 | +2,269 |
| Legacy target stock | 15,283.42 | 9,919.585 |
| Canonical target stock | 18,036.6632 | 11,707.5123 |
| Target stock delta | +2,753.2433 | +1,787.9273 |

### Status transitions

- SKR: `STOCK_SUFFICIENT->STOCK_SUFFICIENT` 1,752;
  `STOCK_SUFFICIENT->REORDER` 137; `REORDER->REORDER` 106;
  `NO_SUPPLIER->STOCK_SUFFICIENT` 2; `NO_SUPPLIER->NO_SUPPLIER` 2;
  `REORDER->STOCK_SUFFICIENT` 1.
- SCA: `NO_DEMAND->NO_DEMAND` 205; `NO_SUPPLIER->NO_DEMAND` 1,371;
  `STOCK_SUFFICIENT->STOCK_SUFFICIENT` 238; `REORDER->REORDER` 155;
  `NO_SUPPLIER->NO_SUPPLIER` 14; `NO_SUPPLIER->STOCK_SUFFICIENT` 12;
  `STOCK_SUFFICIENT->REORDER` 4; `REVIEW_DATA->STOCK_SUFFICIENT` 1.

### Deterministic difference reasons

- SKR: `ISSUE_SET_DIFFERENCE` 2,000; `TARGET_STOCK_DIFFERENCE` 1,648;
  `SUGGESTED_UNITS_DIFFERENCE` 174; `STATUS_DIFFERENCE` 140;
  `DRAFT_ALLOWANCE_DIFFERENCE` 107; `LEAD_TIME_PROVENANCE_DIFFERENCE` 91;
  `COMMERCIAL_OR_DATA_GATE_DIFFERENCE` 2.
- SCA: `ISSUE_SET_DIFFERENCE` 2,000; `STATUS_DIFFERENCE` 1,388;
  `COMMERCIAL_OR_DATA_GATE_DIFFERENCE` 1,384; `TARGET_STOCK_DIFFERENCE` 424;
  `DRAFT_ALLOWANCE_DIFFERENCE` 155; `SUGGESTED_UNITS_DIFFERENCE` 79;
  `LEAD_TIME_PROVENANCE_DIFFERENCE` 4.

Example canonical `REORDER` rows:

- SKR `11eeaa99e95c31d68be40261eda38a85`: legacy
  `STOCK_SUFFICIENT` to canonical `REORDER`, suggested units 0 to 12, target
  stock 21, protection 21 days, with `LEAD_TIME_UNCONFIRMED` and
  `FORECAST_HORIZON_SHORTER_THAN_PROTECTION`.
- SCA `11eee66f71b3673cb5830636865404f1`: legacy to canonical `REORDER`,
  suggested units 360 to 504, target stock 486.6418, same issue set.

## Evidence

- Untracked raw reports in the AI-services worktree `.local/`:
  `live-shadow-skr-21d-20261231T055959Z.json` and
  `live-shadow-sca-21d-20261231T060136Z.json`.
- Untracked readiness responses:
  `live-readiness-skr-21-20261231T055959Z.json` and
  `live-readiness-sca-21-20261231T060136Z.json`.
- Reproducible probe script (ignored, untracked):
  `orithos-ai-services-v2/.local/live-shadow-probe.ps1`.
- Deployment: Dokploy `orithos` / `production` / `ai-services` deployment
  `u2gEzTcqSde5SkT0C-rvI` reported Done for `4416c54`; external
  `GET https://ai.orithos.com.au/healthz` returned HTTP 200 UP.

## Scope and limitations

- This is a read-only policy comparison on the same inputs, not a forecast
  accuracy result, fill-rate, service-level, cost-saving or operator
  acceptance claim.
- Only the top 2,000 demand-ranked SKUs are compared because
  `max_skus_per_run` is 2,000. The SCA live 159 canonical `REORDER` rows must
  not be compared directly with the 378 SKUs in the earlier wider plan
  snapshot; the scopes differ.
- The live response does not expose a tenant runtime-SHA endpoint. Deployment
  identity is the Dokploy record plus `/healthz`; tenant runtime SHA was not
  independently verified.
- No supplier master data, lead-time confirmation, POS draft, purchase order,
  inventory, model weights, policy thresholds or POS application code was
  written or changed.

## Follow-up

1. Give operators a reviewable export of the changed top-2,000 rows and obtain
   explicit acceptance before any canonical-policy promotion.
2. Address confirmed supplier lead-time provenance and forecast certification;
   the current `SHADOW`/`BLOCKED` gates are intentional.
3. Evaluate a complete-catalogue path or a justified cohort beyond the
   top-2,000 demand cap before claiming full-store coverage.

## Evidence rules

- No tokens, cookies, connection strings or raw customer data are recorded in
  this session.
- `.local/` raw responses are untracked working evidence and must not be
  committed.
