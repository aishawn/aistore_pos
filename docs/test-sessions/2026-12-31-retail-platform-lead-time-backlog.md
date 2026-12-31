# Test Session: 2026-12-31 Read-only lead-time confirmation backlog

## Session metadata

| Field | Value |
|---|---|
| Session ID | `2026-12-31-retail-platform-lead-time-backlog` |
| Started / timezone | 2026-12-31, Asia/Shanghai |
| Operator | coding agent |
| Repo / branch | `aishawn/orithos-ai-services`, `main` (worktree `orithos-ai-services-v2`) |
| Source SHA | `d8c6b297a7e18726ce062fd2bfd201d0aff867b1` |
| Environment | Local Python tests; Dokploy `orithos` / `production` / `ai-services`; public `https://ai.orithos.com.au` |
| Scope | Read-only lead-time confirmation backlog endpoint; no POS application deployment, supplier edit, model change or business write |
| Business writes | 0 |

## Why this session was run

The daily shadow cycle and readiness checks showed that live stores have no
confirmed supplier lead times, but the existing readiness response only gave
an aggregate blocker. Operators need a scope-checked, read-only way to see
which suppliers and product terms require confirmation, prioritizing
recently-sold unresolved terms, before any lead time can be entered into the
POS supplier master.

## Code and configuration

- `retail_platform/store/repository.py` adds
  `supplier_lead_time_rows(tenant_id, store_id)`: joins the tenant's ACTIVE
  product supplier terms with the latest 90 calendar days of
  `sales_daily.business_date` for the requested store. Supplier terms are
  tenant-wide; recent-sales attribution is store-scoped.
- `retail_platform/onboarding/lead_time_backlog.py` defines
  `lead_time_backlog_v1` and `build_lead_time_backlog(...)`. A product term is
  `CONFIRMED` only when lead days are positive and the source is `MANUAL` or
  `MANUAL_CONFIRMED`; any other positive days are `UNCONFIRMED`; non-positive
  days are `MISSING`. Supplier status is `CONFIRMED`, `PARTIAL`,
  `UNCONFIRMED` or `MISSING`. The report includes summary counts, per-supplier
  source counts, raw positive lead days, up to five sample unresolved SKUs,
  `readOnly=true`, and `suppliersTruncated`. Supplier rows are sorted by
  unresolved terms, recently-sold unresolved terms, total terms, then supplier
  id. `limit` (default 50, max 200) limits supplier rows only; summary counts
  cover all suppliers.
- `RetailPlatform.lead_time_backlog(...)` and
  `GET /v1/data/lead-time-backlog?store_id=...&limit=...` expose the report
  with the same tenant/store scope checks as other platform reads. The route
  is read-only and never writes supplier terms, recommendations, drafts,
  purchase orders or audit rows.
- `retail_platform/README.md` documents the route and status classifications;
  `retail_platform/DESIGN.md` records that confirmation remains a human
  supplier-master action owned by POS and that this endpoint only exposes the
  backlog. Tests live in
  `tests/retail_platform/test_lead_time_backlog.py`.

## Local validation

- Focused:
  `python -m pytest tests/retail_platform/test_lead_time_backlog.py -q`
  → 1 passed.
- Full offline:
  `python -m pytest tests eval/test_report_manifest.py -q` → 192 passed.
- `python -m compileall -q retail_platform tests` and `git diff --check`
  passed.
- Tests cover status classification, supplier ordering, tenant/store
  isolation, store-scoped recent sales, inactive-product exclusion, limit
  truncation and API 401/403/422 responses.

## Deployment and live verification boundary

- Dokploy `orithos` / `production` / `ai-services` deployment
  `Esg17iM22QpcXPDVsR4RA` (created 2026-12-31T08:27:52.392Z) reports `done`
  for the exact title `feat(retail-platform): add read-only lead-time
  confirmation backlog`; its record `commit` field is null and the title maps
  to pushed commit `d8c6b297...`.
- `GET https://ai.orithos.com.au/healthz` returned HTTP 200
  `{"status":"UP","service":"ai-gateway"}`.
- Authenticated read-only calls on 2026-12-31 through
  `GET /v1/retail/data/lead-time-backlog?store_id=main&limit=5` (service token,
  `X-Orithos-Tenant`, `X-Orithos-Store: main`) returned HTTP 200 for all three
  stores. Raw responses remain ignored under
  `orithos-ai-services-v2/.local/lead-time-backlog-{skr,sca,demo}-20261231T083019Z.json`.
  - **SKR** and **Demo** returned identical totals: 108 suppliers / 108
    unresolved, status counts CONFIRMED 0 / PARTIAL 0 / UNCONFIRMED 97 /
    MISSING 11; 13,826 product terms, 0 confirmed, 12,848 unconfirmed and 978
    missing; 4,328 recently-sold terms, all unresolved. Top suppliers have
    2,753 terms (`DERIVED` 2,749, `UNKNOWN` 4, raw positive lead days 7) and
    2,420 terms.
  - **SCA** returned 36 suppliers / 36 unresolved, all `UNCONFIRMED`; 2,114
    product terms, 0 confirmed, 2,114 unconfirmed and 0 missing; 1,091
    recently-sold terms, all unresolved. Top supplier has 1,115 terms
    (`DERIVED` 1,114, `UNKNOWN` 1, raw positive lead days 7); next has 492
    terms.
- All responses had `readOnly=true`, `suppliersTruncated=true` at `limit=5`.

## Result and limitations

- PASS (local tests and deployment health): endpoint code, read-only
  behavior, tenant/store scope and API validation.
- PASS (online read-only): all three authenticated stores return the backlog;
  every term and every recently-sold term is unresolved, matching the
  readiness `lead_time_coverage` blocker.
- Not run / not proven: supplier master edit, `MANUAL_CONFIRMED` confirmation,
  POS consumption, readiness transition out of `SHADOW`, forecast
  certification, model promotion, draft/purchase/receipt workflow, operator
  adoption or any business write.

## Follow-up

1. Operators should review the read-only backlog and confirm real supplier
   lead times in the POS supplier master; do not copy raw derived values into
   confirmed fields.
2. After confirmed terms exist, re-run readiness and shadow checks for each
   store; keep `SHADOW` until all gates pass.
3. Continue P1 worker/PostgreSQL persistence readiness and POS-owned approval
   handoff work without changing production business data.
