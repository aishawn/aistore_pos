# Test Session: 2026-12-30 replenishment missing lead-time SKU detail

## Session metadata

| Field | Value |
|---|---|
| Session ID | `2026-12-30-replenishment-lead-time-detail` |
| Started / timezone | 2026-12-30, Asia/Shanghai |
| Operator | coding agent |
| Branch | `main` |
| Source SHA | `b6c41a299bcd77113c1538645b0e90875f5e166a` (feature) and `ed982d65bc6a27ff1b2ee32c1d81cbb4e4e5b587` (UI token alignment) |
| Runtime SHA observed | Demo and SKR frontend/backend both `ed982d65bc6a27ff1b2ee32c1d81cbb4e4e5b587`; builtAt frontend `2026-12-30T10:23:17.854Z`, backend `2026-12-30T10:23:17Z` |
| Environment | Windows workstation; local TypeScript tests/type-check and targeted ESLint; authenticated headless Chrome/Playwright read-only checks on Demo and SKR. No local application build and no database connection |
| Database | Not applicable — no backend/database changes in these commits |
| Real business writes | 0 |

## Why this change was made

The coverage-scenario follow-up surfaced how many recommended SKUs had no supplier lead time and where to maintain suppliers, but the operator could not see which lines were affected before approving a plan. The source check also showed that Shopfront's supplier query exposes commercial settings such as payment/order notes and `defaultDaysUntilDue`, but no fulfilment lead-time field. Payment terms cannot be treated as lead time, so missing values must stay explicitly missing rather than being guessed.

## Implementation summary

- `needsLeadTimeReview` in `pos-ui/src/lib/replenishment-scenario.ts` now distinguishes a recorded zero lead time (known) from missing/invalid lead time, and only flags lines with positive suggested quantity. `summarizeMissingLeadTime` remains the aggregate source for SKU/unit/supplier counts.
- `pos-ui/src/components/OdooReplenishmentPage.tsx` turns the missing-lead-time banner into an expandable `<details>` list. The summary shows `View affected SKUs (N)`; the table lists Product, Supplier and Suggested units for the current plan snapshot, with a semantic `aria-label` and long product names/links preserved. The banner states that Shopfront's supplier record has no fulfilment lead-time field, missing values stay blank rather than guessed, and affected lines use only the coverage period with no extra lead-time days.
- The follow-up commit `ed982d65` only aligns the new banner/detail table with the repository's `--oh-*` semantic color tokens, adds the table label, and fixes an unescaped apostrophe in JSX. No API, backend, database, forecast model, protection-period arithmetic, or purchase-draft gate changed.
- The UI copy is a statement about Shopfront's supplier schema, not an automatic data-fix: supplier lead times remain an Orithos/Shopfront master-data gap until a real fulfilment lead time is supplied.

## Suites executed

| Suite ID | Test command or workflow | Result | Evidence | Notes/blocker |
|---|---|---|---|---|
| `UI-001` | `npx tsx --test src/lib/replenishment-scenario.test.ts` in `pos-ui` | PASS, 5/5 | TAP: 4 scenario tests plus “lead time review treats a recorded zero as known and ignores covered lines” | Pure TypeScript helper tests; no live API/browser |
| `STATIC-001` | `npm run typecheck` in `pos-ui` | PASS | `tsc --noEmit` | Final source after token alignment |
| `STATIC-002` | `npx eslint src/components/OdooReplenishmentPage.tsx src/lib/replenishment-scenario.ts src/lib/replenishment-scenario.test.ts` | PASS (0 errors) | 5 warnings, all existing `react-hooks/set-state-in-effect` at lines 278/407/456/482/520 | Warnings pre-existing on the page effects; no local build |
| `DEPLOY-001` | `GET https://{skr,demo}.orithos.com.au/api/public/version` | PASS | Both stores frontend/backend `ed982d65bc6a27ff1b2ee32c1d81cbb4e4e5b587`; builtAt as above | Runtime identity only |
| `UI-LIVE-001` | Authenticated headless Chrome/Playwright, read-only GET `/stock/replenishment?coverageDays=42` on SKR and Demo | PASS | SKR banner visible, `details.open=true`, 157 detail rows, headers Product / Supplier / Suggested units, Shopfront field explanation present; Demo no banner; no page errors | Read-only browser/GET only; not local/production build and not business acceptance |

## Summary

- Passed: 5/5 helper tests, TypeScript type-check, targeted ESLint with 0 errors, deployment identity check on both stores, and authenticated read-only browser inspection at 42-day coverage.
- Not run: local Next production build, full repository backend verify (no backend changes in this task), business writes, purchase drafts/orders/reservations, or supplier master-data edits.
- Business impact: none from verification; this is an explainability/detail UI change.
- Live read-only observation (at the Orithos ledger snapshot when the check ran): SKR 42-day plan showed 157 missing-lead-time recommended SKUs / 5,898 units; banner text included “Supplier lead time is missing for 157 recommended SKUs (5,898 units).” Expanding showed 157 rows, with the exact headers Product / Supplier / Suggested units. Demo 42-day plan showed no missing-lead-time banner.

## Follow-up

1. Keep Shopfront supplier lead-time fields absent as missing; do not map payment terms (`defaultDaysUntilDue`) or free-text order notes to lead time. Supplier lead time still requires a maintained supplier field or owner-confirmed value.
2. Counts and unit totals are dynamic plan snapshots; compare them with the plan serial at read time rather than treating this session's numbers as static data.
3. Future optimization: consider a read-only “suggested lead time from received purchase orders” evidence view for suppliers, but keep any write to supplier lead time explicit and owner-approved.

## Evidence rules

- These are local helper/static checks and authenticated read-only observations; they do not prove PostgreSQL, procurement acceptance, or business impact.
- No secrets, cookies, tokens, connection strings, or customer data are recorded in this session.
