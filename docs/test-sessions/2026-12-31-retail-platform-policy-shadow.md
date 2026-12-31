# Test Session: 2026-12-31 Retail platform read-only replenishment policy shadow

## Session metadata

| Field | Value |
|---|---|
| Session ID | `2026-12-31-retail-platform-policy-shadow` |
| Date / timezone | 2026-12-31, Asia/Shanghai |
| Operator | coding agent |
| Repo / branch | `aishawn/orithos-ai-services`, `main` (clean worktree `orithos-ai-services-v2`) |
| Feature commit | `c1ab20f658d40b6846e96b8c02fbda51a1e64036` |
| Environment | Windows workstation, Python local tests, offline fixture data |
| Scope | Add a read-only comparison of the canonical V2 policy and the legacy statistical prototype on identical inputs |
| Business writes | 0 |

## Why this change was made

The V2 platform now uses the canonical POS replenishment policy, while the
legacy statistical prototype remains in the tree. Before any user-facing
policy change or `SHADOW` removal, M2 needs a way to compare both policies on
exactly the same inputs and explain every changed recommendation. This slice
adds that evaluation only; POS remains the ledger, workflow, approval and
audit owner.

## Implementation summary

- Added `retail_platform/evaluation/policy_shadow.py` with
  `compare_replenishment_policies(...)`. It sorts the shared input set by SKU,
  runs the canonical and legacy engines with the same `ReplenishmentPolicy`
  by default, and returns report `replenishment_policy_shadow_v1` with
  `decision=SHADOW_ONLY` and `productionGate=false`.
- Each line carries both engine outputs plus deterministic change reasons:
  protection/lead-time provenance, negative-stock block, status, commercial or
  data gate, target stock, suggested units, draft allowance and issue-set
  differences. Rows without a reported difference are omitted unless
  `include_unchanged=true`.
- Added `RetailPlatform.shadow_compare_replenishment(...)` and
  `POST /v1/replenishment/shadow-compare` with `tenant_id` and `store_id`.
  The endpoint returns `kind=replenishment_policy_shadow`, the comparison and
  readiness mode. It never persists a recommendation, creates a draft or
  transmits a purchase order.
- Updated `retail_platform/README.md` and `retail_platform/DESIGN.md` with the
  report-only boundary. No POS application code, POS API, schema, model or
  business data changed on this slice.

## Suites executed

| Suite ID | Test command or workflow | Result | Notes |
|---|---|---|---|
| `AI-001` | `python -m pytest tests/retail_platform/test_policy_shadow.py -q` | PASS: 7 passed | Quantity/target reasons, unconfirmed lead time, negative stock, commercial gate scope, unchanged-row filter, platform no-write check and HTTP endpoint |
| `AI-002` | `python -m pytest tests/retail_platform/test_policy_shadow.py tests/retail_platform/test_canonical_replenishment.py -q` | PASS: 15 passed | Shadow + canonical policy fixtures |
| `AI-003` | `python -m pytest tests eval/test_report_manifest.py -q` | PASS: 163 passed | Full local offline suite; fixture/synthetic data only |
| `AI-004` | `python -m compileall -q retail_platform tests/retail_platform/test_policy_shadow.py`; `git diff --check` | PASS | Syntax and whitespace checks only |
| `DEPLOY-001` | Dokploy `orithos` / `production` / `ai-services` Compose deployment page | PASS: `1. Done` for exact commit `c1ab20f658d40b6846e96b8c02fbda51a1e64036` | Deployment page shows the matching commit |
| `HEALTH-001` | `GET https://ai.orithos.com.au/healthz` | PASS: HTTP 200 `{"status":"UP","service":"ai-gateway"}` | Process health only; does not prove tenant output |

## Data and results

- Tests used synthetic/offline fixtures only. No live Demo/SKR export, real-data
  shadow comparison, authenticated online endpoint call, tenant runtime SHA or
  business write occurred in this slice.
- Existing real-export forecast results are unchanged: production P50 remains
  worse than the zero-demand baseline and no model is promoted. This slice
  measures policy differences, not forecast accuracy, fill rate, cost savings
  or service level.
- Demo/SKR data-only gates remain `SHADOW`; the slice does not clear data
  quality blockers, supplier lead-time confirmation or the M2 acceptance gate.

## Summary

- Passed: 7 new shadow tests, 15 focused tests, 163 full local tests,
  compileall and diff checks.
- Deployed: AI-services Compose reports Done for exact commit `c1ab20f...`;
  external `/healthz` is HTTP 200 UP.
- Not run / still open: authenticated online shadow call, real Demo/SKR policy
  comparison, tenant runtime SHA, operator acceptance of changed
  recommendations, model calibration/promotion and any business write.
- Business impact: none; this is a read-only comparison endpoint and report.

## Follow-up

1. Authenticate to the internal retail platform through the gateway and run a
   read-only shadow comparison for Demo and SKR; review changed SKUs and reason
   codes with the store operator before any recommendation change.
2. Continue real-data P50 calibration and data-quality remediation before
   removing `SHADOW`.
3. Keep POS as the sole workflow/approval owner; no automatic purchase-order
   creation or transmission from this evaluation path.

## Evidence rules

- No credentials, tokens, connection strings or raw customer data are recorded
  in this session.
- Fixture tests and deployment identity prove code behavior and running revision
  only, not live forecast quality, service level or business outcomes.
