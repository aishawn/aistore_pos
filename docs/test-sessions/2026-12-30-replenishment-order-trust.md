# Test Session: 2026-12-30 replenishment order trust and explainability

## Session metadata

| Field | Value |
|---|---|
| Session ID | `2026-12-30-replenishment-order-trust` |
| Started / timezone | 2026-12-30, Asia/Shanghai |
| Operator | coding agent |
| Branch | `main` |
| Source SHA | `fc7ea89948d6139a28861250f9d71b4687160ba8` (task code) |
| Runtime SHA observed | Demo and SKR `/api/public/version`: frontend/backend both `fc7ea89948d6139a28861250f9d71b4687160ba8`; frontend `builtAt=2026-12-30T07:27:20.267Z`, backend `builtAt=2026-12-30T07:27:20Z`. |
| Environment | Windows workstation, JDK 21.0.12.1, Maven 3.9.6, Node 22.22.2, Python 3.13.5; local test/fixture checks and public read-only version probes |
| Database | none for these tests; backend mocks/fixtures use mock JDBC, no live PostgreSQL; no authenticated UI data fetch |
| Real business writes | 0 (no stock, sales, purchase-order, supplier, or price writes) |

## Why this change was made

Read-only analysis of the deployed `/stock/replenishment` behavior showed:

- The total target used `max(coverageDays, leadTimeDays)`, not review coverage plus supplier lead time; a missing lead time silently became the coverage period.
- The target was P50 mean demand only, so forecast uncertainty did not increase the order target.
- Inventory SQL clamped negative on-hand stock to zero, hiding reconciliation errors; missing costs/prices and supplier choices marked rows REVIEW even when no order was needed.
- The UI did not expose why a quantity was recommended; it displayed the main reason on cards but not in the table, and did not show the step-by-step explanation outside the forecast-detail response.

## Suites executed

| Suite ID | Test command or workflow | Result | Evidence | Notes/blocker |
|---|---|---|---|---|
| `BE-001` | `mvn -B -Dtest=ReplenishmentDecisionEngineTest,ReplenishmentWorkspaceControllerTest,ReplenishmentForecastIntegrationTest test` in `pos-api` | PASS, 22/22 | Surefire XML: DecisionEngine 3/3; WorkspaceController 15/15; ForecastIntegration 4/4; 0 failures/errors/skipped | Java 21 source/target; fixture and mock JDBC only. Covers protection period, P80 buffer, case/MOQ rounding, missing lead disclosure, commercial-data gating only for real gaps, negative stock not silently clamped, and draft-block text. |
| `UI-001` | `npm run typecheck` in `pos-ui` | PASS | exit 0 | Final committed source; checks shortReason/warning fields, rationale panel, and new calculation fields. |
| `UI-002` | focused ESLint on the three touched replenishment UI files | PASS (0 errors) with 4 existing warnings | 4 `react-hooks/set-state-in-effect` warnings in pre-existing effect logic in `OdooReplenishmentPage.tsx` | Warnings predate this change; no new lint errors introduced. |
| `DEPLOY-001` | `GET https://demo.orithos.com.au/api/public/version` and `GET https://skr.orithos.com.au/api/public/version` | PASS | Public JSON, 15:29–15:30 Asia/Shanghai probe | Both hosts reported frontend/backend `fc7ea89948d6139a28861250f9d71b4687160ba8` after the code push; one earlier Demo timeout recovered on later poll. This proves runtime identity only. |

## Summary

- Passed: 22/22 targeted backend tests, frontend typecheck, focused ESLint 0 errors, and both SKR/Demo code deployment identities.
- Blocked/not run: full `mvn -B clean verify`; Next.js production build; authenticated SKR/SCA `/stock/replenishment` click-through; real-store numeric cross-check against independent inventory and purchase data; purchase-draft creation/confirmation. No production business write was attempted.
- Business impact: none from the verification. The code changes only read-only recommendations, explanation fields, and draft-block messages; creating a purchase draft remains a separate human-gated action. No automatic ordering was enabled.
- Limits: P80 uncertainty buffer is an uncalibrated heuristic for target service level; supplier lead time, cost, selling price, case quantity, and snapshot completeness still depend on upstream data coverage. Tests do not prove reduced stock-outs, lower holding cost, or improved forecast accuracy.

## Follow-up

1. On an authenticated read-only session for each store, open `/stock/replenishment`, inspect rows with a short reason and warning, and open forecast/why details; cross-check the P80 target and central/buffer arithmetic against a reviewed product snapshot.
2. Separate data-quality work: measure missing supplier lead time/cost/selling price/case quantity and negative stock by store; fix source data before expanding review-required coverage or draft eligibility.
3. Algorithm follow-up: backtest the P80 target buffer against net demand, censored stock-outs, and purchasing/holding costs; do not describe the current buffer as an 80% service-level guarantee.

## Evidence rules

- Local tests prove fixture-level calculation, API mapping, UI compile/static checks, and blocked-draft text only; they do not substitute for authenticated UI acceptance or business-data reconciliation.
- Public `/api/public/version` probes provide the source/runtime identity for the code deployment described here. A later docs-only commit may advance the runtime SHA.
- No secrets, cookies, tokens, provider bodies, or live customer data are recorded in this session.
