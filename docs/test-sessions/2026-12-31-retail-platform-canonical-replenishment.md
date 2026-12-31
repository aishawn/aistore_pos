# Test Session: 2026-12-31 Retail platform canonical replenishment policy

## Session metadata

| Field | Value |
|---|---|
| Session ID | `2026-12-31-retail-platform-canonical-replenishment` |
| Date / timezone | 2026-12-31, Asia/Shanghai |
| Operator | coding agent |
| Repo / branch | `aishawn/orithos-ai-services`, `main` (clean worktree `orithos-ai-services-v2`) |
| Feature commit | `9d0deccb5c89ed97e756ae9225e70abc2516bf8d` |
| Environment | Windows workstation, Python local tests, offline fixture data |
| Scope | Align V2 `retail_platform` replenishment target and lead-time provenance with the Orithos POS policy |
| Business writes | 0 |

## Why this change was made

The V2 kernel still used the historical statistical prototype for
`/v1/replenishment/recommend`: protection was `max(coverage, lead)` with a
statistical z-score buffer, missing lead time defaulted to 7 days, negative
on-hand was clamped, and lead-time provenance did not reach the engine. The
approved V2 mainline requires the canonical POS policy inside `retail_platform`
so that V2 output is comparable to the workspace, while keeping POS as the
ledger/workflow/approval owner.

## Implementation summary

- Added `retail_platform/engines/canonical_replenishment.py` with
  `CanonicalReplenishmentEngine`. Protection is `coverage + lead` only when the
  supplier term source is explicitly `MANUAL`; target is P50 units over
  protection days plus `(P80 − P50)` over the same days; available is on-hand
  plus open on-order. Missing/unconfirmed lead time uses coverage only and
  emits `LEAD_TIME_UNKNOWN`/`LEAD_TIME_UNCONFIRMED` with a reason.
- Negative on-hand remains visible in the calculation and blocks the line as
  `REVIEW_DATA` instead of silently clamping. The gap and MOQ/case-rounded
  candidate are exposed before commercial gates; the final suggested quantity
  is zero when the line is blocked. Supplier/cost gates apply only when positive
  demand creates an order gap.
- `RetailPlatform.replenishment_plan` now calls the canonical engine, passes
  forecast `daily_p50`/`daily_p80` and `lead_time_source`, and reports
  `policy_version: canonical_v2`, confirmed-lead protection and P80−P50 buffer
  metadata. `_primary_term` prefers explicitly confirmed `MANUAL` terms.
- Supplier terms gained `lead_time_source`. Existing SQLite databases migrate
  idempotently; the normalizer treats only explicit `MANUAL`/`MANUAL_CONFIRMED`
  as confirmed, preserves `DERIVED`/`UNKNOWN`/`RECEIPT_CONFIRMED`, and does not
  invent a confirmation for a bare historical lead-time number. Mapping
  discovery includes the optional source field.
- The legacy prototype in `engines/replenishment.py` remains for reference but
  is no longer called by the platform. Updated `retail_platform/README.md`.
  No POS application code, POS API, database or business data changed.

## Suites executed

| Suite ID | Test command or workflow | Result | Notes |
|---|---|---|---|
| `AI-001` | `python -m pytest tests/retail_platform/test_canonical_replenishment.py -q` | PASS: 8 passed | Formula, P80 buffer, confirmed/unconfirmed/missing lead, negative stock, commercial-gate scoping, platform integration and legacy DB migration |
| `AI-002` | `python -m pytest tests eval/test_report_manifest.py -q` | PASS: 156 passed | Full local offline suite; fixture/synthetic data only |
| `AI-003` | `python -m compileall -q retail_platform tests/retail_platform/test_canonical_replenishment.py`; `git diff --check` | PASS | Syntax and whitespace checks only |
| `DEPLOY-001` | Dokploy `orithos` / `production` / `ai-services` Compose deployment page | PASS: `1. Done` for exact commit `9d0deccb5c89ed97e756ae9225e70abc2516bf8d` | Deployment page shows the matching commit; no tenant runtime SHA endpoint read |
| `HEALTH-001` | `GET https://ai.orithos.com.au/healthz` | PASS: HTTP 200 `{"status":"UP","service":"ai-gateway"}` | Process health only; does not prove tenant replenishment output |

## Data and results

- Tests used synthetic/offline fixtures only. No live Demo/SKR data was exported
  or re-planned in this slice, and no POS API write or business write occurred.
- The canonical policy is intended to make V2 recommendations match the POS
  calculation semantics, not to improve forecast accuracy. Existing
  real-export forecast benchmark results are unchanged: production P50 remains
  worse than the zero-demand baseline, and no model is promoted.
- Demo/SKR data-only gates remain `SHADOW`; the slice does not clear data
  quality blockers, supplier lead-time verification or tenant runtime checks.
- The engine's P80−P50 term is a policy buffer, not a calibrated service-level
  guarantee. Real-data calibration and operational acceptance remain open.

## Summary

- Passed: 8 new canonical-engine tests, 156 full local tests, compileall and
  diff checks.
- Deployed: AI-services Compose reports Done for exact commit `9d0decc...`;
  external `/healthz` is HTTP 200 UP.
- Not run / still open: live Demo/SKR re-plan, real-data calibration/promotion,
  tenant runtime SHA, live replenishment API verification and any business
  write.
- Business impact: none; this is a deterministic-policy alignment slice.

## Follow-up

1. Verify the deployed AI-services runtime identity through an authenticated
   tenant path and run a read-only plan comparison against Demo/SKR fixtures.
2. Continue real-data calibration and data-quality remediation before removing
   `SHADOW`.
3. Keep the POS workspace as the workflow/approval owner; do not let the V2
   engine create or transmit purchase orders automatically.

## Evidence rules

- No credentials, tokens, connection strings or raw customer data are recorded
  in this session.
- Fixture tests and deployment identity prove code behavior and running revision
  only, not live forecast quality, service level or business outcomes.
