# Test Session: 2026-12-30 replenishment on-order stock source and units

## Session metadata

| Field | Value |
|---|---|
| Session ID | `2026-12-30-replenishment-on-order` |
| Started / timezone | 2026-12-30, Asia/Shanghai |
| Operator | coding agent |
| Branch | `main` |
| Source SHA | `5ae0ccd3ad03196e19f19e4308d8cd3bc061ea2f` (task code) |
| Runtime SHA observed | `edda40e1` (docs commit; frontend and backend on Demo and SKR) at 2026-12-30 15:53 Asia/Shanghai; code commit included is `5ae0ccd3` |
| Environment | Windows workstation, JDK 21.0.12.1, Maven 3.9.6; local targeted tests/static checks plus authenticated read-only API probes against Demo/SKR |
| Database | Surefire tests use fixtures/mock JDBC. Live verification used production HTTP read-only endpoints only; no direct PostgreSQL query or write was executed |
| Real business writes | 0 |

## Why this change was made

The read-only replenishment path had no trustworthy on-order quantity:

- The workspace, forecast risk, and shadow reads used `product_inventory.on_order`, which purchasing does not maintain. Recommendations therefore behaved as if nothing was on the way and could re-suggest already ordered stock.
- The daily snapshot had moved to open purchase orders, but summed `ordered_quantity - received_quantity` without distinguishing line units. Native Orithos purchase lines store cases and convert on receipt; Shopfront-imported purchase lines store stocking units. One formula either understated native incoming units or overstated Shopfront incoming units.
- The snapshot/retail shadow variants also did not restrict the roll-up to supplier purchase orders (`po.type='ORDER'`), so other order document types could contaminate the total.

## Implementation summary

- Added shared `OpenOrderStockQuery.CTE`. It joins purchase-order lines to headers by `order_id` and `outlet_id`, includes only `type='ORDER'` and statuses `OPEN`, `SENT`, `PARTIALLY_RECEIVED`, excludes null product ids, and groups by outlet/product.
- Remaining quantity is `GREATEST(ordered_quantity - received_quantity, 0)`. Native lines multiply by the line pack size when positive (fallback 1); `entered_as='SHOPFRONT'` lines remain in stocking units. The result is `on_order` in product units.
- Replenishment workspace, daily snapshot, forecast risk, decision shadow, and retail shadow now consume the shared CTE. Inventory available remains `on_hand + on_order`, where negative on-hand is not silently clamped by the recommendation path.
- Added `OpenOrderStockQueryTest` and extended the workspace SQL assertion to require the shared CTE/join and forbid the stale `COALESCE(pi.on_order, 0)` read.

## Suites executed

| Suite ID | Test command or workflow | Result | Evidence | Notes/blocker |
|---|---|---|---|---|
| `BE-002` | `mvn -q "-Dtest=OpenOrderStockQueryTest,ReplenishmentWorkspaceControllerTest,ReplenishmentForecastIntegrationTest,ReplenishmentDecisionEngineTest,InventoryDailySnapshotServiceTest,ForecastRiskServiceTest,ReplenishmentDecisionShadowControllerTest,RetailShadowServiceTest,RetailShadowMapperTest" test` in `pos-api` | PASS, 54/54 | Surefire XML: OpenOrderStockQueryTest 2; ReplenishmentWorkspaceControllerTest 15; ReplenishmentForecastIntegrationTest 4; ReplenishmentDecisionEngineTest 3; InventoryDailySnapshotServiceTest 2; ForecastRiskServiceTest 5; ReplenishmentDecisionShadowControllerTest 1; RetailShadowServiceTest 11; RetailShadowMapperTest 11; 0 failures/errors/skipped | Java 21 source/target; fixture and mock JDBC only. `OpenOrderStockQueryTest` is a SQL-contract assertion, not a PostgreSQL execution test. |
| `STATIC-002` | `git diff --check` on the eight task files before commit | PASS | No whitespace errors; LF→CRLF warnings only | Source hygiene check. |
| `DEPLOY-002` | Post-push `GET /api/public/version` on Demo/SKR | PASS | Demo/SKR frontend and backend reported `edda40e1`; first observed 2026-12-30 15:53 Asia/Shanghai | Includes code commit `5ae0ccd3`; docs commit may advance runtime SHA without changing code. Runtime identity alone does not prove API data correctness. |
| `LIVE-ORDER-001` | Authenticated read-only SKR/SCA replenishment parity plus open purchase-order comparison | PASS (limited) | Demo/SKR `/api/replenishment/plan`, report and brief HTTP 200; workspace/report/brief parity true; page KPIs matched plan; SKR open-order comparison found 0 mismatches among plan products | Read-only; no business write. The only outstanding OPEN purchase line belongs to a product outside the current replenishment plan, so no positive in-scope `onOrder` row was available. |

## Online read-only verification

- Probe time: 2026-12-30 15:53 Asia/Shanghai (07:53 UTC). Runtime `/api/public/version` reported frontend/backend `edda40e1` on both stores.
- Demo (`coverageDays=21`): 6 READY SKUs / 42 units; 1,318 review-required; report and brief returned 6 items / 42 units and matching data-gap/coverage counts. Workspace, report, brief and page KPI (6 SKUs / 42 units) agreed. No plan product had positive `onOrder`.
- SKR (`coverageDays=21`): 359 READY SKUs / 17,269 units; 427 review-required; report and brief returned matching counts. Workspace, report, brief and page KPI (359 SKUs / 17,269 units) agreed. No plan product had positive `onOrder`.
- SKR open purchase orders read through `/api/orders` and `/api/orders/{id}`: 1 OPEN, 4 SENT, 0 PARTIALLY_RECEIVED, 2,438 RECEIVED, 47 CANCELLED. All four SENT orders' lines had received quantity equal to ordered quantity. The single OPEN order's one outstanding case (pack size 6) belongs to product id 2619, which was not present in the replenishment plan response. Demo had no purchase orders.
- SKR comparison: among open-order product ids that also appeared in the plan, computed open-order units and `plan.onOrder` matched (0 mismatches; all computed values 0). The probe did not exercise a positive in-scope `onOrder` row, so the live reduction of a suggested quantity by incoming stock is not demonstrated by this sample.
- The probes issued login `POST` requests and authenticated `GET` requests only. No purchase draft, order, stock, sale or other business write was made.

## Summary

- Passed: 54/54 targeted Java tests, the diff whitespace check, Demo/SKR runtime identity, and limited authenticated read-only parity/open-order checks.
- Not run: application build/full `mvn -B clean verify` (owner no-local-build preference), direct PostgreSQL SQL execution, authenticated browser click-through, and business writes. This change has no UI modifications.
- Business impact: none from verification. The fix changes read-only on-order quantities and can alter suggested order quantities; no purchase draft or order was created.
- Limits: Shopfront versus native line-unit semantics are based on the current importer/order code contracts. A future importer change must update the shared query. The tests do not prove reduced stock-outs, reduced over-ordering, or live inventory parity. The live sample had no positive in-scope `onOrder` row; the reduction of an order quantity by incoming stock remains fixture/SQL-unit verified.

## Follow-up

1. Re-run the read-only open-order comparison when at least one in-scope product has an OPEN/SENT/partially received line with remaining quantity; verify a positive `onOrder` reduces the suggested quantity as expected.
2. Continue data owner work on lead-time coverage, snapshot continuity, cost/price completeness, and P80 calibration before considering automatic purchasing.

## Evidence rules

- Local tests prove shared SQL construction and fixture-level decision mappings only; they do not substitute for PostgreSQL execution or authenticated store acceptance.
- `/api/public/version` proves runtime identity only. A later docs-only commit may make the deployed SHA newer than the task code SHA while behavior is unchanged.
- The read-only parity probe proves response/KPI consistency and that the scoped open-order lines matched, not positive on-order behavior, browser interaction, or business acceptance.
- No secrets, cookies, tokens, provider bodies, or customer data are recorded in this session.
