# Test Session: 2026-12-31 Read-only replenishment recommendation outcomes

## Session metadata

| Field | Value |
|---|---|
| Session ID | `2026-12-31-retail-platform-replenishment-outcomes` |
| Date / timezone | 2026-12-31, Asia/Shanghai |
| Operator | coding agent |
| Repo / branch | `aishawn/orithos-ai-services`, `main` |
| Source commit | `5ffb211468250737a12dbf36223b52bc0c08c912` |
| Environment | Local Python/retail_platform tests; Dokploy `orithos` / `production` / `ai-services`; public `https://ai.orithos.com.au` |
| Scope | Read-only M4 observation of recorded sales after persisted replenishment recommendations; no POS application change, promotion or business write |
| Business writes | 0 |

## Why this session was run

The V2 roadmap has an M4 effect-loop gap: the platform can produce and
shadow-compare replenishment recommendations, but it had no read-only way to
show what recorded sales happened after a persisted recommendation's business
date. This is a limited observational surface, not an adoption or causal
effect model. It deliberately does not derive margin, savings, purchase-order
linkage or service-level claims.

## Implementation

- `retail_platform/evaluation/replenishment_outcomes.py` adds
  `build_replenishment_outcome_report(...)` and report version
  `replenishment_recommendation_outcomes_v1`, decision `OBSERVATIONAL_ONLY`,
  `productionGate=false`.
- It selects only persisted `kind="replenishment"` recommendations and only
  `REORDER` lines with positive numeric `suggested_units`; non-REORDER lines
  and non-positive suggestions are not actionable observations.
- For each actionable line it reports 7-day and 28-day windows starting on
  `as_of + 1 day` and ending on `as_of + horizon days`. `observedUnits` and
  `recordedNetSales` are sums of stored daily sales rows for that tenant/store
  and SKU inside the observed overlap. `recordedNetSales` is the stored
  GST-inclusive net sales amount; no margin or profit is calculated.
- Window statuses are `COMPLETE`, `PARTIAL`, `NOT_STARTED`, `NOT_COVERED`,
  `NO_DATA` and `UNOBSERVABLE`. Incomplete coverage leaves observed values
  null (or exposes only the covered overlap with the explicit status); missing
  sales are never imputed as zero. `COMPLETE` means only that sales were
  recorded for the full window, not that the recommendation was adopted or
  caused those sales.
- `Repository.list_recommendations(...)` accepts an optional `kind` filter.
  `RetailPlatform.replenishment_outcomes(...)` enforces tenant/store scope via
  `Principal`, requires store existence, caps `limit` at 1..200 (default 50),
  fetches sales only for the relevant SKU/date window and does not write.
- `GET /v1/evaluation/replenishment-outcomes?store_id=...&limit=...` is the
  thin API wrapper. README documents the endpoint and its limits.

## Local validation

- Focused: `python -m pytest tests/retail_platform/test_replenishment_outcomes.py -q` → 5 passed.
- Full offline: `python -m pytest tests eval/test_report_manifest.py -q` → 185 passed.
- `python -m compileall -q` on the changed modules and `git diff --check` passed.
- Coverage: scoped tenant/store filtering, non-replenishment exclusion,
  non-REORDER/zero suggestion exclusion, 7/28-day sums, `PARTIAL` coverage,
  `NOT_STARTED`, `NOT_COVERED`, `NO_DATA`, `UNOBSERVABLE`, latest kind filter,
  read-only before/after equality, scope errors and HTTP 422/403 behavior.

## Deployment and live read-only verification

- Dokploy `orithos` / `production` / `ai-services` deployment
  `kiEgp2PJbgkW7TSrgDxtS` reports `done` for the exact commit title
  `feat(retail-platform): report observational replenishment outcomes`.
- `GET https://ai.orithos.com.au/healthz` returned HTTP 200
  `{"status":"UP","service":"ai-gateway"}`.
- Authenticated read-only gateway calls (ignored POS service token,
  `X-Orithos-Tenant: skr|sca|demo`, `X-Orithos-Store: main`) at
  `2026-12-31T07:08:37Z` / `07:08:43Z` / `07:08:49Z` returned HTTP 200 for
  `/v1/retail/evaluation/replenishment-outcomes?store_id=main&limit=5`:
  - SKR: 5 latest replenishment recommendations, 494 actionable REORDER lines;
    per 7-day and 28-day window, 331 PARTIAL / 163 NOT_STARTED.
  - SCA: 5 recommendations, 1,015 actionable lines; 845 PARTIAL / 170
    NOT_STARTED per window.
  - Demo: 5 recommendations, 550 actionable lines; 377 PARTIAL / 173
    NOT_STARTED per window.
  - All three returned `reportVersion=replenishment_recommendation_outcomes_v1`,
    `decision=OBSERVATIONAL_ONLY`, `productionGate=false`. Sales coverage read
    as 2024-01-25..2026-12-31 (SKR/Demo) and 2024-03-21..2026-12-31 (SCA).
    The newest recommendation in each response has `asOf=2026-12-31` and is
    `NOT_STARTED` for both windows; older recommendations are partially
    observed. No window was `COMPLETE` at the read time.
  - Raw responses are ignored under
    `orithos-ai-services-v2/.local/live-outcomes-*.json`; no credentials or
    business writes were stored.
- The report's counts are observation coverage, not adoption, forecast
  accuracy, margin, savings or business acceptance. No tenant runtime-SHA
  endpoint was independently verified.

## Follow-up and boundaries

- Wait for complete 7/28-day windows (sales after each recommendation's
  `as_of`) before drawing any observation about recorded sell-through.
- M4 still lacks approved/executed workflow and purchase/receipt linkage,
  causality, cost/margin and operator acceptance. Those require separate,
  gated work; this slice must not be presented as any of them.
- No POS application code, model or policy promotion, supplier master edit,
  lead-time confirmation, recommendation approval/execution, draft purchase
  order, receipt or other business write occurred.
