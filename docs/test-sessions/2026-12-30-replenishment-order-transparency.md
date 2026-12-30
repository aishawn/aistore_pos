# Test Session: 2026-12-30 replenishment order transparency and lead-time acknowledgement

## Session metadata

| Field | Value |
|---|---|
| Session ID | `2026-12-30-replenishment-order-transparency` |
| Started / timezone | 2026-12-30, Asia/Shanghai |
| Operator | coding agent |
| Branch | `main` |
| Source SHA | `d8365861d5c89ab6779eb357345b933de33523d8` (transparency + acknowledgement) and `aef18e8bd05d6370f88dbb6b6019f77b2020af02` (supplier lookup fix for the draft RFQ UI) |
| Runtime SHA observed | Demo and SKR frontend/backend both `aef18e8bd05d6370f88dbb6b6019f77b2020af02`; builtAt frontend `2026-12-30T13:12:36.071Z`, backend `2026-12-30T13:12:34Z` |
| Environment | Windows workstation; local Java 21.0.12.1 targeted Maven tests, local TypeScript tests/type-check/targeted ESLint, Dokploy Compose build, and authenticated headless Chrome/Playwright read-only checks on Demo and SKR. No local application build; no direct database connection |
| Database | A migration adds acknowledgement columns; local tests use fixtures/mocks. Live verification used the Orithos API and pages only |
| Real business writes | 0 |

## Why this change was made

The suggested quantity alone did not show whether it covered the full protected demand gap, whether MOQ/case rounding raised it, or whether a data check reduced the final order. For a row with missing or unconfirmed supplier lead time, the operator could approve a purchase draft without explicitly seeing and accepting the coverage-only assumption. The change exposes the full quantity chain and turns that assumption into an explicit, per-draft acknowledgement that is recorded for audit.

## Implementation summary

- Replenishment products now return `demandShortfallQuantity`, `candidateOrderQuantity`, and `coverageOnlyTarget`. The plan snapshot returns `demandShortfallUnits` and `candidateOrderUnits`. Demand gap is the remaining P80 target gap before case/MOQ rounding; the candidate is the rounded order quantity before row-level data/commercial blocks; `suggestedQuantity` remains the final approved recommendation. Plan totals and per-product values use the same calculation.
- Rows with a structural demand gap (demand > 0, shortfall > 0, non-negative stock, recent demand present) whose effective lead time is null because supplier lead time is missing or unconfirmed expose `coverageOnlyTarget=true`; this is computed before commercial blockers may reduce the final suggested quantity to zero. Rows with confirmed/manual lead time or no structural gap remain false. Existing `warnings` and detail calculation fields continue to explain the assumption.
- The approval request DTO accepts `acknowledgeMissingLeadTime`; the approval service counts submitted lines whose plan product has `coverageOnlyTarget=true`, requires the acknowledgement when any exist (HTTP 40900 otherwise), appends an explicit missing-lead acknowledgement note to the draft internal notes, and persists `lead_time_acknowledged`, `lead_time_policy`, `lead_time_acknowledged_at`, `lead_time_acknowledged_lines`, and `lead_time_acknowledged_units`. The migration adds those columns idempotently; existing rows default to not acknowledged. Approval history read-back exposes a `leadTimeAcknowledgment` object (`acknowledged`, line count, units, policy, timestamp).
- The replenishment page shows `Gap`, `candidate`, and final suggestion, updates KPI totals, and in the RFQ modal shows the missing-lead batch acknowledgement with SKU/unit counts. The Create-draft button stays disabled until the supplier and acknowledgement requirements are met, and the acknowledgement resets on new selections. Supplier options for mapped supplier IDs are loaded through the retail supplier-by-id endpoint (`aef18e8b`), so the UI can preselect a mapped supplier before enabling creation.
- Details: `ForecastDetailDrawer` adds the quantity chain rows and explains that the P80 target gap is the basis of the candidate. README/code docs and API bindings were updated with the new fields.

## Suites executed

| Suite ID | Test command or workflow | Result | Evidence | Notes/blocker |
|---|---|---|---|---|
| `BE-001` | Targeted Java 21 Maven: `ReplenishmentDecisionEngineTest,ReplenishmentForecastIntegrationTest,ReplenishmentWorkspaceControllerTest,AssistantReplenishmentAlignmentContractTest,ReplenishmentApprovalServiceTest,ReplenishmentChatBriefTest,AiAssistantReadOnlyReportControllerTest,ReplenishmentDecisionShadowControllerTest,AiReplenishmentDraftServiceTest` | PASS, 64/64 (3 + 4 + 16 + 4 + 3 + 21 + 7 + 1 + 5; 0 failures/errors/skipped) | Surefire output; fixture/mock JDBC only | Production write and live PostgreSQL execution not run |
| `UI-001` | `npm run typecheck` in `pos-ui` | PASS | `tsc --noEmit` | Final source including supplier lookup fix |
| `UI-002` | `npx tsx --test src/lib/replenishment-scenario.test.ts` in `pos-ui` | PASS, 5/5 | TAP | Pure helper tests; approval UI validation covered by live fixture below |
| `STATIC-001` | Targeted ESLint on changed replenishment files | PASS, 0 errors | 6 existing `react-hooks/set-state-in-effect` warnings | Owner no-local-build preference; no Next production build run locally |
| `DEPLOY-001` | Dokploy POS Compose deployment for `aef18e8b` | PASS after manual redeploy: `1. Done` | First auto deployment for `aef18e8b` was `Cancelled`; build log showed Maven reached 2275 tests with 0 failures / 0 errors / 4 skipped while packaging, not a code/test failure. A manual redeploy of the same commit completed `Done`. | The prior `d8365861` deployment was `Done` before `aef18e8b`; final runtime confirms the newer commit |
| `DEPLOY-002` | `GET https://{skr,demo}.orithos.com.au/api/public/version` | PASS | Both stores frontend/backend `aef18e8bd05d6370f88dbb6b6019f77b2020af02`; builtAt as above | Runtime identity only |
| `UI-LIVE-001` | Authenticated headless Chrome/Playwright read-only checks on `/stock/replenishment` and `/api/replenishment/plan`; read-only response-only fixture enabling draft gate for acknowledgement interaction | PASS | `.tmp-replenishment-transparency-check.json`, `.tmp-replenishment-transparency-*.png` | No business writes; fixture only altered `draftEnabled` in intercepted plan JSON |

## Summary

- Passed: targeted backend 64/64, UI type-check, replenishment helper 5/5, targeted ESLint with 0 errors, manual Dokploy deployment Done for `aef18e8b`, matching runtime identity on both stores, and authenticated read-only API/page checks including response-only acknowledgement gating.
- Not run: local application builds, real supplemental order/fill-rate validation, live supplier master-data edits, live draft RFQ creation or approval persistence against the production database. Supplier acknowledgement persistence and required/acknowledged audit fields are covered by mocked/fixture service tests, not by a live write.
- Business impact: none from verification. The change makes quantity reductions from data checks explicit and prevents a draft containing coverage-only lead-time assumption lines from being created without a recorded acknowledgement. It does not invent lead-time data or change the planning formula.

## Authenticated read-only live observations

At `2026-12-30T13:18:30.534Z` (Asia/Shanghai 21:18), with the live plan at 21-day coverage:

- **Demo:** 1,322 products; 5 recommended SKUs / 36 units; all 5 recommended lines have missing confirmed lead time and `coverageOnlyTarget=true`; 1,317 `REVIEW_DATA` rows. API snapshot `demandShortfallUnits=10.4`, `candidateOrderUnits=67`; recomputed product sums match. UI KPI line: “1,322 lines · Gap 10.4 → candidate 67 across all lines before data checks”. Draft is disabled by live data quality: “Resolve 5094 outlet inventory mapping/coverage anomalies before creating a draft.” A selected sample row shows “Lead time not recorded”, “Gap 1.6 · candidate 6”, and detail contains the P80 target, gap, candidate, final suggested quantity, and coverage-only explanation.
- **SKR:** 676 products; 237 recommended SKUs / 5,715 units; all 237 recommended lines have missing confirmed lead time and `coverageOnlyTarget=true`; 439 `REVIEW_DATA` rows. API snapshot `demandShortfallUnits=4208.4`, `candidateOrderUnits=6230`; recomputed product sums match. UI KPI line: “676 lines · Gap 4,208.4 → candidate 6,230 across all lines before data checks”. Draft is disabled by live snapshot quality: “Resolve 0 missing snapshot day(s) and 8 invalid snapshot(s) before creating a replenishment draft.” A selected sample row shows “Lead time not recorded”, “Gap 104.1 · candidate 105”, and detail contains the same quantity-chain labels and coverage-only explanation.
- In both stores the live table checkboxes were disabled by the draft data-quality gate, so the acknowledgement modal was exercised with a **response-only UI fixture** that set `draftEnabled=true` on the otherwise live plan response. Demo showed “I understand 1 SKU in this draft (6 units) have no confirmed supplier lead time.”; SKR showed “I understand 1 SKU in this draft (105 units) have no confirmed supplier lead time.” In both, the mapped supplier was preselected, Create draft RFQ was disabled before acknowledgement, enabled after checking, and disabled again after unchecking. The fixture path issued no business POST; observed POST requests were session refresh, RUM telemetry, and the read-only stockout-loss forecast endpoint.
- These are dynamic snapshots at the stated time, not fixed demand or purchasing promises. Counts differ from earlier same-day reads because the plan is recomputed from live sales/inventory data.

## Follow-up

1. Exercise acknowledgement persistence and audit fields with an approved test-environment draft RFQ write (not done here).
2. Resolve live inventory mapping/snapshot quality blockers before any real draft creation; missing or unconfirmed lead time remains explicit and must be accepted per draft.
3. Evaluate real fill-rate, stock-out, and holding-cost outcomes only after confirmed lead-time coverage and trustworthy cost/inventory data improve.

## Evidence rules

- These are local targeted tests, build/deployment status, authenticated read-only API/browser observations, and a response-only UI fixture for the acknowledgement gating; they do not prove live PostgreSQL migration execution, production draft persistence, or business impact.
- No secrets, cookies, tokens, connection strings, or customer data are recorded in this session.
