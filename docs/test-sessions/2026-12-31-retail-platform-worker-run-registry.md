# Test Session: 2026-12-31 Persist compact daily shadow-worker reports

## Session metadata

| Field | Value |
|---|---|
| Session ID | `2026-12-31-retail-platform-worker-run-registry` |
| Date / timezone | 2026-12-31, Asia/Shanghai |
| Operator | coding agent |
| Repo / branch | `aishawn/orithos-ai-services`, `main` (worktree `orithos-ai-services-v2`) |
| Source commit | `0e217902e3ac042efae1832cc31f3168c63eacdd` |
| Environment | Local Python tests; Dokploy `orithos` / `production` / `ai-services`; public `https://ai.orithos.com.au` |
| Scope | Persist compact read-only `retail-shadow` cycle reports and expose a tenant/store-scoped read API; no POS app deployment, model change or business write |
| Business writes | 0 |

## Why this session was run

The daily `retail-shadow` worker already recorded a compact `policy_shadow`
summary in its JSON artifact and logs, but the report was not stored in the
platform database or readable through the service API. This slice adds a
durable, scope-checked registry for that compact report and verifies real
worker-written records without storing full per-SKU `lines`.

## Code and configuration

- `retail_platform/store/repository.py` adds the SQLite
  `shadow_worker_run` table and tenant/store/time index, plus save/get/list
  methods. `save_shadow_worker_run(...)` returns the stored row; listing is
  ordered by newest `generated_at`, `received_at`, `run_id` and accepts a
  bounded limit (1..200).
- `retail_platform/platform.py` adds
  `SHADOW_WORKER_REPORT_VERSION = "shadow_worker_run_v1"`,
  `record_shadow_worker_run(...)` and `list_shadow_worker_runs(...)`.
  Recording requires write role, matching tenant and store scope, an existing
  store, `report_version` equal to the constant, no top-level `lines`, and a
  JSON-serializable report of at most 512,000 bytes. Its status is `OK` only
  when `policy_shadow.status` is `OK` or `DISABLED`; otherwise `PARTIAL`.
- `retail_platform/api/app.py` adds `ShadowWorkerRunRequest` and
  `POST /v1/shadow-worker/runs` and `GET /v1/shadow-worker/runs` (`store_id`
  optional, `limit` 1..200). The tenant comes from the credential; the report
  cannot overwrite a body-supplied tenant identity.
- `retail_platform/shadow_worker.py` builds the existing cycle report inside
  the `httpx.Client` context, persists it through `_record_worker_run(...)`,
  then attaches `worker_report` (`STORED`, `run_id`, `platform_status` or
  isolated `FAILED` error) and returns/logs it. The stored report is the
  compact pre-attachment report. Failure to persist does not abort the export,
  sync, recommendation, pricing, backtest or readiness cycle. Policy contents
  and business paths are unchanged.
- `retail_platform/README.md` and `retail_platform/DESIGN.md` document the
  routes, table semantics, size/line constraints and read-only scope.

## Local validation

- Focused:
  `python -m pytest tests/test_shadow_worker.py tests/retail_platform/test_shadow_worker_runs.py -q`
  → 15 passed.
- Full offline:
  `python -m pytest tests eval/test_report_manifest.py -q` → 191 passed.
- `python -m compileall -q retail_platform tests` and `git diff --check`
  passed.
- Added tests cover tenant/store isolation, invalid version or full `lines`,
  analyst write refusal, `PARTIAL` status, a compact report and worker-side
  persistence failure isolation. An initial focused failure was a fixture
  bug (the token was scoped to both stores so a cross-store POST returned
  200); the fixture was corrected to main-only.

## Deployment and live verification boundary

- Dokploy `orithos` / `production` / `ai-services` deployment
  `xr2C6umvbhnQP_nvaseet` reports `done` for the exact commit title
  `feat(retail-platform): persist compact shadow worker runs`; the record's
  `commit` field is null and the title maps to the pushed commit
  `0e217902e3ac042efae1832cc31f3168c63eacdd`.
- `GET https://ai.orithos.com.au/healthz` returned HTTP 200
  `{"status":"UP","service":"ai-gateway"}`.
- The real scheduled startup cycle wrote compact reports observed through the
  authenticated read-only gateway route
  `GET /v1/retail/shadow-worker/runs?store_id=main&limit=3` with
  `Authorization`, `X-Orithos-Tenant` and `X-Orithos-Store: main`:
  - **SKR**: `run_id=swr_ecef78c00624`, `status=OK`,
    `report_version=shadow_worker_run_v1`, generated
    `2026-12-31T07:55:27Z`. `policy_shadow`: `OK`, `SHADOW_ONLY`,
    `readinessMode=SHADOW`, `forecastSkuLimit=50000`,
    `forecastSkippedSkuCount=0`, `inventoryUncoveredSkuCount=0`, 10,130
    compared/changed SKUs; canonical suggested units 5,108 vs legacy 1,907
    (+3,201), canonical target 18,445.9527 vs legacy 15,820.1782
    (+2,625.7744). Replenishment summary: `skus_to_order=164`,
    `units_to_order=2,736`, `draft_ready=0`; forecast certification `BLOCKED`
    (WAPE 0.4413, 103 best sellers, target 0.4); latest data gate `BLOCKED`
    (`recommendations_draft`; warning run drift SKUs +89%, value +148%).
  - **SCA**: `run_id=swr_e775d4b8c1ee`, `status=OK`,
    `report_version=shadow_worker_run_v1`, generated
    `2026-12-31T07:58:04Z`. `policy_shadow`: `OK`, `SHADOW_ONLY`,
    `readinessMode=SHADOW`, limit 50,000, skipped/uncovered 0, 5,084
    compared/changed SKUs; canonical suggested units 13,076 vs legacy 11,095
    (+1,981), canonical target 13,246.0666 vs legacy 11,677.3382
    (+1,568.7284). Replenishment summary: `skus_to_order=181`,
    `units_to_order=9,424`, `draft_ready=0`; forecast certification `BLOCKED`
    (WAPE 0.4804, 11 best sellers, target 0.4); latest data gate `BLOCKED`
    (`recommendations_draft`; warning run drift SKUs +41%, value +80%).
  - **Demo**: the initial read returned `{"runs":[]}`; a subsequent read-only
    check returned `run_id=swr_9b2f68ec1a32`, `status=OK`,
    `report_version=shadow_worker_run_v1`, generated
    `2026-12-31T08:03:46Z`. `policy_shadow`: `OK`, `SHADOW_ONLY`,
    `readinessMode=SHADOW`, limit 50,000, skipped/uncovered 0, 10,130
    compared/changed SKUs; canonical suggested units 5,140 vs legacy 1,970
    (+3,170), canonical target 18,364.254 vs legacy 15,809.495
    (+2,554.7589). Replenishment summary: `skus_to_order=175`,
    `units_to_order=2,826`, `draft_ready=0`, `urgent=62`,
    `order_value_ex_gst=18537.48`; issues include `LEAD_TIME_UNCONFIRMED=129`,
    `LEAD_TIME_UNKNOWN=52`, `SUPPLIER_MISSING=5`, `COST_MISSING=2`,
    `no_supplier=5`, `review_data=1`. Forecast certification `BLOCKED`
    (WAPE 0.4385, 109 best sellers, target 0.4); latest data gate `BLOCKED`
    (`recommendations_draft`; warning run drift SKUs +77%, value +117%).
    All three stores now have a persisted live worker report.
- Ignored evidence responses were saved without tokens under
  `orithos-ai-services-v2/.local/worker-run-skr-live.json` and
  `orithos-ai-services-v2/.local/worker-run-sca-live.json` and
  `orithos-ai-services-v2/.local/worker-run-demo-live.json`.
- Limits: the worker run reports are compact read-only evidence, not operator
  acceptance, forecast certification, approved lead times, a POS draft,
  purchase order, receipt, model promotion or business write. There is no
  independent worker/tenant runtime-SHA endpoint. The live worker readiness
  checks at report time also showed the current `recommendations_draft`
  blocker; they are not comparable to earlier manual shadow snapshots taken
  before a persistence recommendation existed. SQLite remains local/test and
  this service's persistent volume; the PostgreSQL migration has not been
  performed.

## Follow-up

Read back the compact reports after subsequent cycles and keep the registry
free of line-level data and secrets. Continue the V2 sequence: confirm
supplier lead times and forecast certification, address the persisted
draft/readiness blockers, then have POS consume an approved read-only handoff
in an isolated environment. Keep business execution, model promotion and
store acceptance separate until evidenced.
