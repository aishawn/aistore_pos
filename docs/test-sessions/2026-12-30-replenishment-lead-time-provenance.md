# Test Session: 2026-12-30 replenishment lead-time provenance

## Session metadata

| Field | Value |
|---|---|
| Session ID | `2026-12-30-replenishment-lead-time-provenance` |
| Started / timezone | 2026-12-30, Asia/Shanghai |
| Operator | coding agent |
| Branch | `main` |
| Source SHA | `fece8e24b338e6167830acef2a0d51a0d15d7773` (feature) and `50b9a2098898c68a31d00ecf804d67539bf5c969` (test fixture correction) |
| Runtime SHA observed | Demo and SKR frontend/backend both `50b9a2098898c68a31d00ecf804d67539bf5c969`; builtAt frontend `2026-12-30T11:07:01.439Z`, backend `2026-12-30T11:07:01Z` |
| Environment | Windows workstation; local Java 21.0.12.1 targeted Maven tests, local TypeScript tests/type-check/targeted ESLint, Dokploy Compose build and authenticated read-only headless Chrome/Playwright checks on Demo and SKR. No local application build; no direct database connection |
| Database | PostgreSQL migration path changed in code; local tests use fixtures/mocks. Live verification used the Orithos API and pages only |
| Real business writes | 0 |

## Why this change was made

The prior missing-lead-time banner only appeared when `leadTimeDays` was null. Live inspection found SKR supplier rows with source `DERIVED_PO_DUE_DATE` and the startup backfill had been filling missing supplier lead times from purchase-order dates. Purchase-order dates are not a confirmed fulfilment promise: import/sync timing and backdating can distort the gap, and the estimate was not labelled as an assumption. Shopfront's supplier query exposes no fulfilment lead-time field (`defaultDaysUntilDue` is payment terms, not delivery lead time). The safe treatment is to exclude every non-manual/unconfirmed value from the protection period, show the gap explicitly, and require an explicit supplier-level confirmation.

## Implementation summary

- Replaced the startup PO-date backfill with an idempotent schema migration that adds `supplier.lead_time_source` and `supplier.lead_time_updated_at`; no delivery lead time is auto-derived on boot.
- Added `SupplierLeadTimeSource` (`MANUAL`, `DERIVED_PO_DUE_DATE`). Only `MANUAL` makes a raw supplier lead time usable for replenishment. A null or unconfirmed source returns effective `leadTimeDays = null`; the raw source is exposed as `leadTimeSource` for transparency.
- Recommended lines with missing or unconfirmed lead time carry `LEAD_TIME_MISSING` and `LEAD_TIME_UNCONFIRMED` as applicable, and the protection period uses only the selected review coverage (no invented lead-time days). The UI banner now raises every recommended line whose effective lead time is not confirmed, not only rows whose stored number is null.
- Supplier save marks a provided non-null `leadTimeDays` as `MANUAL`; omitting the field preserves the existing value and source. The supplier edit UI requires an explicit confirmation when a legacy/non-manual value is present before it sends that value, and explains that Shopfront does not provide fulfilment lead time and that PO-date/legacy estimates are not confirmed lead times. This is a UI guard rather than a separate server confirmation token: an API caller that explicitly sends a changed/non-null `leadTimeDays` is treated as asserting a manual value.
- The migration is schema-only and uses `IF NOT EXISTS`; the old auto-backfill is not run on startup. Schema/seed code, service logic, DTOs, UI, and targeted tests were updated together.

## Suites executed

| Suite ID | Test command or workflow | Result | Evidence | Notes/blocker |
|---|---|---|---|---|
| `BE-001` | Targeted Java 21 Maven: `ReplenishmentForecastIntegrationTest`, `ReplenishmentWorkspaceControllerTest`, `SupplierServiceTenantScopeTest` | PASS, 27/27 (4 + 16 + 7) | Surefire reports: 0 failures, 0 errors, 0 skipped | Fixture/mock JDBC only. The first feature commit's integration test fixture omitted `lead_time_source=MANUAL` and failed in the Dokploy full build (2 failures); fixture fix is `50b9a209`. |
| `UI-001` | `npx tsx --test src/lib/replenishment-scenario.test.ts src/lib/supplier-lead-time.test.ts` in `pos-ui` | PASS, 8/8 (5 + 3) | TAP | Pure TypeScript helper tests |
| `STATIC-001` | `npm run typecheck` in `pos-ui` | PASS | `tsc --noEmit` | Final source after UI updates |
| `STATIC-002` | Targeted ESLint on changed replenishment/supplier files | PASS (0 errors) | 7 existing `react-hooks/set-state-in-effect` warnings (5 in `OdooReplenishmentPage.tsx`, 2 in `CreateSupplierPage.tsx`) | No local application build |
| `DEPLOY-001` | Dokploy POS Compose deployment | PASS — `1. Done` | Commit `50b9a2098898c68a31d00ecf804d67539bf5c969`, duration 2m 52s | `pos-api/Dockerfile` build stage runs `mvn -B clean verify`; first feature deployment was Error on the stale test fixture, fixed by `50b9a209` and redeployed Done. |
| `DEPLOY-002` | `GET https://{skr,demo}.orithos.com.au/api/public/version` | PASS | Both stores frontend/backend `50b9a2098898c68a31d00ecf804d67539bf5c969`; builtAt as above | Runtime identity only |
| `UI-LIVE-001` | Authenticated headless Chrome/Playwright read-only GET `/stock/replenishment?coverageDays=42`, plus read-only `/api/replenishment/plan` | PASS | `.tmp-replenishment-leadtime-check.json`, screenshots `.tmp-replenishment-leadtime-{demo,skr}.png` | Read-only API/browser checks; no database connection or business writes |

## Summary

- Passed: targeted backend 27/27, UI helper tests 8/8, type-check, targeted ESLint with 0 errors, Dokploy deployment Done for `50b9a209`, matching runtime identity on both stores, and authenticated read-only API/page checks.
- Not run: local application builds, real supplemental order/fill-rate validation, supplier master-data edits, purchase drafts/orders, or any stock/price writes.
- Business impact: none from verification. This change removes an unconfirmed PO-derived estimate from the order target until a human confirms the supplier lead time; it can reduce or remove suggested quantities for unconfirmed suppliers and is intentionally conservative for service level.

## Authenticated read-only live observations

At `2026-12-30T11:11:40.222Z` (Asia/Shanghai 19:11), coverage 42 days:

- Demo: 1,328 plan products; all supplier lead sources null and effective lead time null. Recommended 10 SKUs / 126 units; 10 missing confirmed lead time; 10 `LEAD_TIME_UNCONFIRMED` warnings (as applicable). Banner: “Supplier lead time is not confirmed for 10 recommended SKUs (126 units).” Expanded detail shows 10 rows and matches API missing count.
- SKR: 874 plan products; all supplier lead sources: 294 null and 580 `DERIVED_PO_DUE_DATE`; no manual. Recommended 447 SKUs / 19,285 units, all 447 lacking confirmed lead time (recommended sources: 157 null + 290 `DERIVED_PO_DUE_DATE`); 447 unconfirmed warnings; `nonManualWithLeadDays = 0`, `manualWithoutLeadDays = 0`. Banner: “Supplier lead time is not confirmed for 447 recommended SKUs (19,285 units).” Expanded detail shows 447 rows and matches API.
- Comparison: before this change SKR's 42-day plan showed 594 SKUs / 33,448 units using unconfirmed/derived lead-time days (157 missing + 437 with a value). After excluding non-manual values and adding no lead days, it reports 447 / 19,285. Demo previously showed no missing banner because it had no numeric lead value; now all 10 recommended lines are explicitly flagged as unconfirmed.
- Interpretation: these are dynamic read-only plan snapshots at the stated time. They demonstrate that non-manual provenance is excluded and that page counts match the API, not that 447 is a fixed demand forecast or that the plan should be purchased without confirming lead times.

## Follow-up

1. Confirm delivery lead times per supplier (preferably with the supplier), then have an authorized owner explicitly save/confirm the value in Orithos. Never copy Shopfront payment terms or free-text order notes into lead time.
2. If a future PO receipt-history suggestion is built, present it as read-only evidence with explicit apply action; do not auto-write it to supplier lead time. Import timestamps are not reliable promise dates.
3. Evaluate supplier-level coverage, order approval gating, and real fill-rate/stock-out outcomes on a bounded sample after confirmed lead-time coverage improves.

## Evidence rules

- These are local targeted tests, build/deployment status, and authenticated read-only observations; they do not prove SQL execution on a new database, procurement fill rate, or business impact.
- No secrets, cookies, tokens, connection strings, or customer data are recorded in this session.
