# Test Session: 2026-12-31 AI-services V2 mainline ADR and Retail Data Contract v1

## Session metadata

| Field | Value |
|---|---|
| Session ID | `2026-12-31-ai-services-v2-adr-contract` |
| Started / timezone | 2026-12-31, Asia/Shanghai |
| Operator | coding agent |
| Branch | `main` (feature repo `orithos-ai-services`, clean worktree `orithos-ai-services-v2`) |
| Source SHA | `51a1da85b09b39e6a13de2530d3a65449b058e9a` |
| Runtime / deployment identity | Dokploy `ai-services` Compose `1. Done` for `51a1da85b09b39e6a13de2530d3a65449b058e9a`; `/healthz` UP; tenant-scoped runtime SHA not available |
| Environment | Windows workstation; documentation-only change; local Markdown link/path validation; Dokploy deployment inspected through authenticated headless Chrome/Playwright; no POS application build |
| Database | not applicable (no database connection or query) |
| Real business writes | 0 |

## Why this change was made

AI forecasting and replenishment had accumulated more than one implementation path: POS V1 rules, a Java forecast service, and the Python `retail_platform` prototype/evaluation code. Their units, data-quality meanings, lead-time treatment, and safety gates were not written into one current contract, so a new V2 kernel could have silently recreated the same ambiguity that caused the earlier lead-time and on-order corrections. The M0 plan therefore requires a single-mainline decision and a versioned data contract before a new decision model is allowed to produce executable recommendations.

## Implementation summary

- Added `docs/decisions/0001-replenishment-v2-mainline.md`: the Python `retail_platform` package is the single V2 intelligent kernel; `eval/` stays research-only; POS `pos-api` remains the sole ledger/workflow/approval/draft/audit plane and receives no new V2 formula; the forecast service remains a V1-compatible quantile service rather than a second V2 kernel. The V1 path stays frozen as fallback. SQLite is local/test only until PostgreSQL and tenant isolation are proven. Immutable decision records must carry dataset/model/policy versions, timezone, quantiles, lead-time state, costs and rounding, demand gap/candidate/final, blockers, manual edits, and purchase/receipt outcomes. V2 has no automatic business write path; gates advance in order from M0 to M4.
- Added `docs/contracts/retail-data-contract-v1.md`: versioned `retail-data.v1` specification for tenant/store/timezone scope, selling units, cost/price tax meaning, decimal currency, event timestamps and data freshness; sales observation states (`OPEN`/`CLOSED`/`UNKNOWN`, complete/partial/unknown, availability); inventory position (`sellable_on_hand = max(0, on_hand - reserved - damaged - quarantine)`, confirmed on-order earns a position, tentative/orphan in-transit does not); supplier terms and lead-time observations (`MANUAL_CONFIRMED`, `RECEIPT_CONFIRMED`, `DERIVED_UNCONFIRMED`, `UNKNOWN`, with explicit null and source evidence); purchase receipt lifecycle; calendar; promotion and campaign attribution; quality classes and capability gates; Demo/SKR baseline fields.
- Set the readability boundary between documents: the original `retail_platform/DESIGN.md` and `retail_platform/PHASE0.md` are historical design/evidence snapshots and now state that the accepted ADR and current contract take precedence. Root `README.md` links both new documents. No runtime code, model, prompt, weight, POS API, database or business data was changed.
- Safety rule captured for the next slice: missing/derived lead time is not silently zero; an unconfirmed lead time may be visible in a shadow/advisory output but must not make a row executable. A `REVIEW_EXECUTABLE` decision still requires human confirmation.

## Suites executed

| Suite ID | Command or observation | Result | Evidence | Notes |
|---|---|---|---|---|
| `DOC-001` | Local existence check for `docs/decisions/0001-replenishment-v2-mainline.md` and `docs/contracts/retail-data-contract-v1.md`; `git diff --check` | PASS | working tree output | No tests run because this commit changes Markdown only |
| `DEPLOY-001` | Dokploy `orithos` / `production` / `ai-services` deployments page | PASS: `1. Done` for `51a1da85b09b39e6a13de2530d3a65449b058e9a`; prior `2abde70a...` and `b4b7d78...` Done | `/dashboard/project/ewJIOao2VS7KNdhRg7rzn/environment/9RNFH68veP4p9K47vtMfl/services/compose/n9P_rkiIncyltEzhq6gRP?tab=deployments` (authenticated Playwright) | Deployment status is release identity; external `/healthz` returned HTTP 200 `{"status":"UP","service":"ai-gateway"}`; no tenant-scoped runtime endpoint |
| `N/A` | Application tests | NOT RUN | n/a | Docs-only commit; next code slice must run its own tests |

## Summary

- Passed: both documents exist, internal relative links resolve, `git diff --check` is clean, commit `51a1da85b09b39e6a13de2530d3a65449b058e9a` is on `origin/main`, Dokploy deployment `1. Done` for that SHA, and AI gateway health is UP.
- Not verified: tenant-scoped retail API output or runtime SHA; live Demo/SKR contract conformance; PostgreSQL-backed decision store; any change in model quality, stockout rate, fill rate, or purchase outcomes.
- Not run: POS application build/tests (no POS app code changed), database queries, business writes, model promotion, or automatic purchasing.
- Business impact: none from this slice. It establishes an implementation boundary and data vocabulary so the next V2 slice can be measured against one contract.

## Follow-up

1. Produce the Demo/SKR `retail-data.v1` quality baseline separately for each store, with source version, cutoff, counts, known gaps, and remaining limitations; do not present one store's sample as the other's result.
2. Implement an adapter/conformance check for the canonical sales, inventory, lead-time, and purchase receipt fields, including unknown-not-zero and idempotence cases, before enabling an executable V2 recommendation path.
3. Continue with the M1 rolling-origin/leakage benchmark and quantile calibration on the same contract; keep V1 approval/workflow serving traffic until the M2 shadow comparison proves better decisions.

## Evidence rules

- This is a documentation-only session plus a deployment-status observation and a public health probe; it is not proof of live model quality, API conformance, database behavior, or business outcomes.
- No secrets, cookies, tokens, credentials, connection strings, or customer data are recorded in this session.
