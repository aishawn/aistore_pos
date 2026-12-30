# Test Session: 2026-12-30 replenishment on-order stock source and units

## Session metadata

| Field | Value |
|---|---|
| Session ID | `2026-12-30-replenishment-on-order` |
| Started / timezone | 2026-12-30, Asia/Shanghai |
| Operator | coding agent |
| Branch | `main` |
| Source SHA | `5ae0ccd3ad03196e19f19e4308d8cd3bc061ea2f` (task code) |
| Runtime SHA observed | Pending post-push `/api/public/version` check. A later docs-only commit may advance the deployed SHA without changing this code. |
| Environment | Windows workstation, JDK 21.0.12.1, Maven 3.9.6; local targeted tests and static checks only |
| Database | None for these tests. Surefire tests use fixtures/mock JDBC; no live PostgreSQL query was executed by this session |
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
| `DEPLOY-002` | Post-push `GET /api/public/version` on Demo/SKR | NOT RUN AT SESSION RECORD TIME | — | Must be recorded after push; runtime identity does not prove API data correctness. |
| `LIVE-ORDER-001` | Authenticated read-only SKR/SCA replenishment comparison against open purchase orders | NOT RUN | — | No session credentials were used and no business write was attempted. |

## Summary

- Passed: 54/54 targeted Java tests and the diff whitespace check.
- Not run: application build/full `mvn -B clean verify` (owner no-local-build preference), live PostgreSQL SQL execution, authenticated SKR/SCA UI/data check, and business writes. This change has no UI modifications.
- Business impact: none from verification. The fix changes read-only on-order quantities and can alter suggested order quantities; no purchase draft or order was created.
- Limits: Shopfront versus native line-unit semantics are based on the current importer/order code contracts. A future importer change must update the shared query. The tests do not prove reduced stock-outs, reduced over-ordering, or live inventory parity.

## Follow-up

1. Deploy the code commit and record Demo/SKR `/api/public/version`. The later docs-only commit can advance runtime SHA without changing behavior.
2. On a read-only session for each store, compare a few suggested SKUs’ `onOrder`/available values against open native purchase orders converted from cases and Shopfront-imported lines already in units; confirm excluded transfer/return documents do not contribute.
3. Continue data owner work on lead-time coverage, snapshot continuity, cost/price completeness, and P80 calibration before considering automatic purchasing.

## Evidence rules

- Local tests prove shared SQL construction and fixture-level decision mappings only; they do not substitute for PostgreSQL execution or authenticated store acceptance.
- `/api/public/version` proves runtime identity only. A later docs-only commit may make the deployed SHA newer than the task code SHA while behavior is unchanged.
- No secrets, cookies, tokens, provider bodies, or customer data are recorded in this session.
