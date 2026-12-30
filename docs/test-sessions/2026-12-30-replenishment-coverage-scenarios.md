# Test Session: 2026-12-30 replenishment coverage scenarios and lead-time gaps

## Session metadata

| Field | Value |
|---|---|
| Session ID | `2026-12-30-replenishment-coverage-scenarios` |
| Started / timezone | 2026-12-30, Asia/Shanghai |
| Operator | coding agent |
| Branch | `main` |
| Source SHA | `c778e39fa6345b76228bcf2a753bd1f0e5b1c1a5` (task code commit; 4 UI files) |
| Runtime SHA observed | Demo and SKR frontend/backend both `c778e39fa6345b76228bcf2a753bd1f0e5b1c1a5`; builtAt `2026-12-30T08:18:18Z` (frontend) / `08:18:17Z` (backend) |
| Environment | Windows workstation; local TypeScript tests/type-checks, targeted ESLint, and authenticated headless Chrome/Playwright read-only checks on Demo and SKR. No local application build and no database connection |
| Database | Not applicable — no backend/database changes in this task commit |
| Real business writes | 0 |

## Why this change was made

The replenishment page could show a plan for a selected coverage period, but it did not show what changing the coverage would do before approving an order. An operator selecting 42 days had to infer the difference from a single list. The default 21-day plan is the current baseline, so silently treating 42 days as “more protection” could increase order units without a visible cost or stock comparison. A second gap was that missing supplier lead time was visible in aggregate forecast inputs but not promoted as an actionable warning next to the plan; affected rows use only the selected coverage period and add no lead-time buffer.

## Implementation summary

- Added `pos-ui/src/lib/replenishment-scenario.ts`. `compareReplenishmentScenarios` compares current versus 21-day products by id and reports READY unit counts, unit delta, newly needed and no-longer-needed SKUs, SKU increases/decreases, changed lines with recorded unit cost, lines without recorded cost, and estimated delta at recorded unit cost. Cost deltas are explicitly limited to lines with positive recorded unit cost; no price is invented for unpriced lines. `summarizeMissingLeadTime` counts recommended SKUs (positive suggested quantity) with missing/invalid lead time, their units, and unique suppliers.
- Added `pos-ui/src/components/replenishment/CoverageScenarioPanel.tsx`. When a coverage other than 21 days is selected, it shows the selected-plan versus 21-day scenario, separating quantity movement from estimated recorded-cost impact and missing-lead-time count. It exposes retry on supplementary-request failure; failure here cannot replace or block the primary plan.
- Updated `pos-ui/src/components/OdooReplenishmentPage.tsx`. The supplementary 21-day request uses the same store, alcohol scope and exception mode as the primary plan. The comparison is recomputed only when the selected coverage/scope/mode and returned baseline agree. The page also shows an amber lead-time banner when any READY SKU has suggested quantity but missing/invalid lead time, with a direct link to the single affected supplier edit page or the supplier list. The banner explains that those lines use only the coverage period and no extra lead-time days are added.
- No backend/API contract, database, forecast model, purchase-draft/reservation or business data was changed. The comparison is a read-only supporting view; it does not recalculate P80 buffers, GST/landed cost, supplier rounding or MOQ.

## Suites executed

| Suite ID | Test command or workflow | Result | Evidence | Notes/blocker |
|---|---|---|---|---|
| `UI-002` | `npx tsx --test src/lib/replenishment-scenario.test.ts` in `pos-ui` | PASS, 4/4 | TAP: existing-SKU quantity/cost delta; newly/no-longer-needed shift; unpriced change without invented cost; missing-lead summary only positive recommendations and unique suppliers | Pure TypeScript helper tests; no live API/browser |
| `STATIC-002` | `npm run typecheck` in `pos-ui` | PASS | `tsc --noEmit` | Window was clean after the final helper/banner changes |
| `STATIC-003` | `npx eslint src/components/OdooReplenishmentPage.tsx src/components/replenishment/CoverageScenarioPanel.tsx src/lib/replenishment-scenario.ts src/lib/replenishment-scenario.test.ts` | INFO | 0 errors; 4 pre-existing `react-hooks/set-state-in-effect` warnings plus 1 new same-rule warning in the supplementary scenario effect | React effect warning only; owner requested no local build. Rerun if line numbers shift. |
| `STATIC-001` | `git diff --check` on the four task files before commit | PASS | No whitespace errors; CRLF conversion warnings only | Source hygiene only |
| `DEPLOY-001` | Post-push `GET /api/public/version` on Demo/SKR | PASS | Both stores report frontend/backend `c778e39fa6345b76228bcf2a753bd1f0e5b1c1a5`, builtAt `2026-12-30T08:18:18Z` / `08:18:17Z` | Runtime identity only; not UI/API acceptance by itself |
| `UI-LIVE-001` | Authenticated headless Chrome/Playwright read-only `/stock/replenishment?coverageDays=42` on Demo/SKR (`2026-12-30T08:25:59Z`) | PASS | Both pages show “Coverage impact: 42 days vs 21 days” and KPI labels; API 42-day and 21-day responses HTTP 200; no failed plan responses. No draft/order/reservation request was made. See live data below. | Read-only browser + GET only; not a local or production build, not business acceptance |

## Summary

- Passed: 4/4 scenario helper tests, TypeScript type-check, whitespace check, and authenticated read-only browser check on Demo and SKR at runtime `c778e39f`; lint has 0 errors and 5 warnings (1 new React effect warning).
- Not run: local Next production build, full `mvn -B clean verify` (no backend changes in this task commit), and business writes.
- Business impact: none from verification. The change is a read-only UI comparison and warning banner.
- Limits: scenario estimates use the returned READY suggested quantities and recorded unit cost only; they are not supplier quotes, landed-cost margins, or stock-out savings. The 21-day baseline is a comparison reference, not an automatically recommended coverage. Missing lead time remains a data-quality issue; the banner does not fix the supplier record. P80 buffer coverage/service level remains uncalibrated and outside this task.

## Follow-up

1. Production runtime contains `c778e39f`; do not create purchase drafts, orders, or reservations from this comparison. After future code changes, repeat the read-only scenario check and compare both stores.
2. Ask data owners to fill supplier lead times for the affected recommended SKUs (SKR showed 157 missing-lead SKUs / 5,880 units on the 42-day plan), then rerun the comparison so the scenario reflects real lead-time buffers.
3. Continue with the larger improvement items from the audit: calibrated service-level/buffer strategy, demand censoring and snapshot quality, and supplier/price data completeness before any automatic purchasing.

## Authenticated live read-only evidence (`2026-12-30T08:25:59Z`)

- **Demo**: 42-day plan 10 READY SKUs / 126 units; 21-day reference 6 / 42 units (+84 units). Newly needed 4 SKUs / +84 units; no longer needed 0; existing SKUs 0 increased / 0 decreased. Recorded-cost impact +AUD 537.59 across 4 changed lines. Missing lead time 0 SKUs / 0 units -> no banner. Both plan APIs HTTP 200; panel KPI labels visible; no failed plan responses.
- **SKR**: 42-day plan 594 READY SKUs / 33,448 units; 21-day reference 360 / 17,301 (+16,147 units). Newly needed 234 SKUs / +4,216 units; no longer needed 0; existing 271 increased / +11,931 units, 0 decreased. Recorded-cost impact +AUD 90,048.72 across 505 changed lines. Missing lead time 157 SKUs / 5,880 units (21-day baseline 85 SKUs / 1,982 units). Banner visible with “Supplier lead time is missing for 157 recommended SKUs (5,880 units).” and link `/suppliers`. Both plan APIs HTTP 200; panel KPI labels visible; no failed plan responses.
- Runtime observed during the browser check: Demo and SKR frontend/backend `c778e39fa6345b76228bcf2a753bd1f0e5b1c1a5`. The check used authenticated GET requests only; it did not create drafts, purchase orders, or reservations and did not write inventory. Amounts are recorded-cost estimates, not supplier quotes or realized savings.

## Evidence rules

- These are local helper/static checks only; they do not prove PostgreSQL, API, browser layout, or business acceptance.
- `/api/public/version` proves runtime identity only; a docs-only commit may make runtime SHA newer than this task code commit while behavior is unchanged.
- No secrets, cookies, tokens, connection strings, or customer data are recorded in this session.
