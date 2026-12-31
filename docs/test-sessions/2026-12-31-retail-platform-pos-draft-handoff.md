# Test Session: 2026-12-31 Keep replenishment execution in POS and add a read-only draft handoff

## Session metadata

| Field | Value |
|---|---|
| Session ID | `2026-12-31-retail-platform-pos-draft-handoff` |
| Date / timezone | 2026-12-31, Asia/Shanghai |
| Operator | coding agent |
| Repo / branch | `aishawn/orithos-ai-services`, `main` |
| Source commit | `c378acc95992f13fe6b08b29ee400be2785485b2` |
| Environment | Local Python/retail_platform tests; Dokploy `orithos` / `production` / `ai-services`; public `https://ai.orithos.com.au` |
| Scope | Remove the V2-side purchase execution path and expose a gate-checked read-only replenishment draft handoff for POS; no POS application change, recommendation approval, draft or purchase-order write |
| Business writes | 0 |

## Why this session was run

ADR-0001 makes POS `pos-api` the owner of procurement workflow, approval,
draft, audit and execution, while `retail_platform` is the intelligent kernel.
The V2 code still had an `execute_recommendation` path that could create local
SQLite purchase orders when `RETAIL_PLATFORM_ALLOW_EXECUTION` was enabled.
That contradicted the documented ownership boundary and risked producing a
second, non-POS purchase record. This slice removes that execution path and
replaces it with a read-only handoff contract that POS may later consume after
an approved recommendation satisfies the execution gates.

## Implementation

- `retail_platform/platform.py` removes `PlatformSettings.allow_execution` and
  the environment switch. `RetailPlatform.execute_recommendation(...)` now
  scopes the recommendation lookup, then always raises `Conflict` with
  `execution_owner=pos-api` and the read-only handoff path. It does not create
  purchase orders, change recommendation status, save the recommendation or
  write an execution audit record.
- The same module adds `replenishment_draft_handoff(...)`. It requires an
  `APPROVED` recommendation whose kind is `replenishment`, an `EXECUTABLE`
  replenishment readiness mode, and at least one `REORDER` line with
  `draft_allowed=true`. Scope is enforced by tenant/store checks from the
  authenticated principal.
- The handoff is a pure read. It returns
  `schema_version=replenishment_draft_handoff_v1`, tenant/store and source
  recommendation identifiers, `as_of`, coverage/horizon metadata,
  `readiness_mode`, `execution_owner=pos-api`, `requires_pos_approval=true`,
  `transmitted=false`, `line_count` and eligible lines. Each line carries SKU,
  supplier and product identity fields, suggested units, cost and order value,
  purchase pack, lead-time days/source/confirmation, forecast model, data
  quality, risk, policy version and issues. The handoff does not persist a
  draft, call POS, transmit an order or mutate business data.
- `retail_platform/api/app.py` exposes
  `GET /v1/recommendations/{recommendation_id}/replenishment-handoff` as a thin
  authenticated wrapper. `retail_platform/tools/registry.py` updates the
  approval tool description to state that POS owns purchase-draft execution.
- `docker-compose.yml` removes the `RETAIL_PLATFORM_ALLOW_EXECUTION`
  environment variable. README, DESIGN and PHASE1 documentation describe the
  POS handoff boundary. No POS application code, schema, model, forecast or
  replenishment policy was changed.

## Local validation

- Focused: `python -m pytest tests/retail_platform/test_api.py tests/retail_platform/test_end_to_end.py -q` → 9 passed.
- Full offline: `python -m pytest tests eval/test_report_manifest.py -q` → 186 passed.
- Changed-module `python -m compileall -q retail_platform tests` and `git diff --check` passed.
- Changed tests cover the new route forwarding the authenticated tenant and
  recommendation id, an approved replenishment handoff returning eligible
  lines, `EXECUTABLE` readiness producing a handoff without a V2 purchase
  order, `execute_recommendation` always raising `Conflict` with
  `execution_owner=pos-api`, and the stored recommendation remaining `APPROVED`
  with no `executed_at` or local purchase orders. Other approval, kind,
  readiness-mode and empty-line guards remain in platform code; this slice did
  not add a dedicated test for each guard.

## Deployment and live read-only verification

- Dokploy `orithos` / `production` / `ai-services` deployment
  `hi9hmcJ1eD0Riw8RRh55r` reports `done` for the exact commit title
  `fix(retail-platform): keep purchase execution in POS` (created
  `2026-12-31T07:21:41.386Z`). The Dokploy deployment record's `commit` field
  was null; the title maps to local/pushed commit `c378acc95992f13fe6b08b29ee400be2785485b2`.
- `GET https://ai.orithos.com.au/healthz` returned HTTP 200
  `{"status":"UP","service":"ai-gateway"}`.
- Authenticated read-only gateway checks used the ignored POS
  `AI_SERVICE_TOKEN` with `X-Orithos-Tenant: skr|sca|demo` and
  `X-Orithos-Store: main`:
  - `GET /v1/retail/recommendations` returned HTTP 200 and persisted
    recommendations with `recommendation_id`, `kind` and `status`.
  - `GET /v1/retail/recommendations/{recommendation_id}/replenishment-handoff`
    returned HTTP 409 (not 404) for existing replenishment recommendations on
    all three tenants: SKR and SCA recommendations are `DRAFT`, Demo is
    `PENDING_APPROVAL`. The route exists and is blocked before approval; no
    handoff payload, draft or business write was produced.
- No credentials were printed or committed; raw probe responses remain in the
  ignored AI-services `.local/` area. No tenant runtime-SHA endpoint was
  independently verified.

## Follow-up and boundaries

- POS has not yet been wired to consume the handoff. A future gated slice must
  create and approve a POS draft through POS-owned workflow, persist audit and
  approval evidence, and only then optionally execute and link a purchase
  order and receipt under an approved test environment.
- This slice does not approve recommendations, confirm supplier lead times,
  certify forecasts, promote models, or change customer-facing replenishment
  quantities. All three stores remain in the earlier `SHADOW` / `BLOCKED`
  readiness state and no business data was written.
- The read-only handoff is a contract, not evidence that POS draft or purchase
  workflow acceptance has happened. Complete M3/M4 workflow, receipt linkage,
  operator acceptance and tenant runtime-SHA verification remain open.
