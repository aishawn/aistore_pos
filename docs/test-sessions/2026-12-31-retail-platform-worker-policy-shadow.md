# Test Session: 2026-12-31 Daily shadow worker records read-only V2 policy shadow

## Session metadata

| Field | Value |
|---|---|
| Session ID | `2026-12-31-retail-platform-worker-policy-shadow` |
| Date / timezone | 2026-12-31, Asia/Shanghai |
| Operator | coding agent |
| Repo / branch | `aishawn/orithos-ai-services`, `main` (worktree `orithos-ai-services-v2`) |
| Source commit | `47cb1fe55aba32a723b704c3b8490f2563114351` |
| Environment | Local Python/retail_platform tests; Dokploy `orithos` / `production` / `ai-services`; public `https://ai.orithos.com.au/healthz` |
| Scope | Record a compact, read-only V1/V2 policy shadow report in the daily `retail-shadow` worker; no POS deployment, model change or business write |
| Business writes | 0 |

## Why this session was run

The authenticated SKR/SCA shadow comparisons on 2026-12-31 proved that the
read-only `shadow-compare` endpoint works, but those calls were manual. The
daily `retail-shadow` worker already runs export, sync, replenishment,
pricing, backtest and readiness; it did not yet call the V2 policy-shadow
comparison. This slice connects the daily read-only cycle to that comparison
and records only a small summary so a recurring evidence trail does not copy
the full per-SKU response into its report.

## Code and configuration

- `retail_platform/shadow_worker.py` adds `_policy_shadow_config()` and
  `_record_policy_shadow(client, store_id)`. After the final readiness call,
  `_run_tenant()` calls `_record_policy_shadow()` and adds `policy_shadow` to
  its report; `run_once()` logs the status. Export, sync, replenishment,
  pricing and backtest behavior is otherwise unchanged.
- The request is `POST /v1/replenishment/shadow-compare` with
  `store_id`, `coverage_days`, `include_unchanged=false` and optional
  `max_skus`; the HTTP timeout is 900 seconds.
- Only top-level metadata and the report's aggregate `summary` are retained
  (report version, decision, production gate, readiness mode, coverage/horizon,
  forecast limit/skipped count and inventory uncovered count). Per-SKU lines
  and decisions are discarded.
- Configuration:
  - `SHADOW_POLICY_COMPARE`: default `true`; `0/false/no/off` disables the
    call and reports `status=DISABLED`. It accepts no other explicit disable
    meanings.
  - `SHADOW_POLICY_COVERAGE_DAYS`: default `21`; must be 1..180.
  - `SHADOW_POLICY_MAX_SKUS`: optional 1..50,000. The code omits the field when
    unset; `.env.example` and `docker-compose.yml` default it to `50000` so the
    daily read-only shadow request asks for the eligible catalogue. The normal
    production plan's 2,000-SKU limit is unchanged.
- The comparison is diagnostic: HTTP/config/unexpected-decision errors become
  a `FAILED` or `UNEXPECTED` `policy_shadow` record and do not abort the rest
  of the daily cycle. A normal report uses `status=OK` only when
  `decision=SHADOW_ONLY`. No write endpoint is called.
- Documentation in the AI-services repository was updated in
  `retail_platform/README.md` and `retail_platform/DESIGN.md`.

## Local validation

- Focused: `python -m pytest tests/test_shadow_worker.py -q` → 10 passed.
- Full offline: `python -m pytest tests eval/test_report_manifest.py -q`
  → 180 passed.
- `python -m compileall -q retail_platform tests` and
  `git diff --check` passed.
- Test coverage added: configuration defaults/validation/disable; payload and
  per-SKU line stripping; disabled, HTTP-error and configuration-error
  isolation; unexpected decision handling; and `_run_tenant()` ordering after
  the final readiness call.

An initial full-suite attempt with the workstation's default Python 3.11
failed during collection because `redis` was absent; the project environment
at `C:\Users\ai_sh\miniconda3\python.exe` produced the 180-pass run above.
That collection error is an environment limitation, not a product failure.

## Deployment and verification boundary

- Dokploy `orithos` / `production` / `ai-services` deployment
  `3zXWaR7wVDHKKPImy1Lff` reports `done` for the exact commit title
  `feat(retail-platform): record policy shadow in daily worker`
  (`47cb1fe55aba32a723b704c3b8490f2563114351`).
- `GET https://ai.orithos.com.au/healthz` returned HTTP 200
  `{"status":"UP","service":"ai-gateway"}`.
- No runtime-SHA endpoint for the worker was used, and no scheduled worker
  cycle or resulting `policy_shadow` report was inspected after deployment.
  The evidence proves the code/tests and the Dokploy deployment status, not
  that a recurring worker report has already run or is complete.
- No POS application change, model promotion, supplier master edit,
  lead-time confirmation, POS draft/purchase order or other business write
  occurred. No operator acceptance or forecast certification is claimed.

## Follow-up

Observe the first scheduled read-only `retail-shadow` cycle and confirm the
persisted report contains a `policy_shadow` status and compact summary; retain
the same SHADOW/read-only limitations until operator review, confirmed
supplier lead times and forecast certification are completed. The earlier
manual full-catalogue evidence remains at
[2026-12-31 full-catalogue shadow session](2026-12-31-retail-platform-full-catalogue-shadow-skr-sca.md).
