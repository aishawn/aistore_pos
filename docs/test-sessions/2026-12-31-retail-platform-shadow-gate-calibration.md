# Test Session: 2026-12-31 Retail platform shadow draft gate and 8-window calibration

## Session metadata

| Field | Value |
|---|---|
| Session ID | `2026-12-31-retail-platform-shadow-gate-calibration` |
| Date / timezone | 2026-12-31, Asia/Shanghai |
| Operator | coding agent |
| Repo / branch | `aishawn/orithos-ai-services`, `main` (worktree `orithos-ai-services-v2`) |
| Feature commit | `4416c54152e050a354aadbb8da3c81353a5e27cd` |
| Environment | Windows workstation; local Python offline fixture suite; Dokploy AI-services Compose |
| Scope | Align shadow `draftAllowed` with the readiness gate; record real 8-window forecast calibration and P50 diagnostic evidence |
| Business writes | 0 |

## Why this change was made

The V2 replenishment platform already forced `draft_allowed=false` in the
normal replenishment plan when readiness mode was not `EXECUTABLE`. The
read-only policy-shadow comparison initially returned the canonical engine's
draft allowance without applying that safety gate. A saved real SCA shadow
report captured before this fix showed seven `REORDER` rows with
`draftAllowed=true` while their issues included `LEAD_TIME_UNCONFIRMED`. That
was a reporting inconsistency, not a business write, but it could mislead an
operator reviewing a `SHADOW` comparison.

This slice fixes the comparison to preserve status, quantities and reasons
while clearing only the draft allowance when execution is not allowed. It also
records additional real-export forecast diagnostics; neither changes the
production forecast function or promotes a model.

## Implementation summary

- `retail_platform/evaluation/policy_shadow.py` adds
  `allow_canonical_draft: bool = True` to `compare_replenishment_policies(...)`.
  When false, canonical decisions are replaced with `draft_allowed=False`
  before computing difference reasons. Status, target stock, suggested units,
  protection period and issues remain unchanged, so a
  `DRAFT_ALLOWANCE_DIFFERENCE` is reported truthfully.
- `RetailPlatform.shadow_compare_replenishment(...)` reads the readiness mode
  once and passes `allow_canonical_draft=(readiness_mode == "EXECUTABLE")`.
  Both the report's `readinessMode` field and the gate use the same value.
- Tests cover the non-executable draft-clearing behavior and assert in the
  platform read-only test that all canonical lines have `draftAllowed=false`
  whenever the readiness mode is not `EXECUTABLE`.
- Updated `retail_platform/README.md` and `retail_platform/DESIGN.md` with the
  gate rule and the calibration findings below.

## Real-export diagnostics

### Eight-window forward benchmark

The 8-window run uses the same read-only 103-day exports, non-overlapping
rolling 7-day windows (2026-11-11 to 2026-12-30), shared cohorts and the same
holdout/stockout censoring. Both reports are `COMPLETE`, `REPORT_ONLY` and
`productionGate=false`.

| Store | Cohort / per-window SKUs | Production WAPE | Horizon WAPE | Bias | P50 / P80 / P90 pinball | P80 / P90 coverage | Zero WAPE / P50 pinball | Best baseline WAPE |
|---|---|---:|---:|---:|---|---|---|---|
| SCA | 966 / 284–348 | 1.5054 | 0.8891 | 0.0206 | 0.1925 / 0.1805 / 0.1598 | 0.9494 / 0.9593 | 1.0000 / 0.1279 | naive-last 1.3444 |
| Demo (same source as SKR) | 2,486 / 1,983–2,142 | 1.4006 | 0.7706 | -0.0320 | 0.2102 / 0.2005 / 0.1670 | 0.9250 / 0.9498 | 1.0000 / 0.1501 | exponential-smoothing 1.3933 |

- Production P80/P90 pinball is best among tested models overall (the
  exception is SCA intermittent P80, where the zero baseline is lower).
- Production P50 pinball remains worse than zero demand and WAPE remains
  above 1.0 for the production engine; no model or threshold was promoted.
- Saved reports: `orithos-ai-services-v2/.local/model-benchmark-sca-20261231-8w.json`
  and `orithos-ai-services-v2/.local/model-benchmark-demo-20261231-8w.json`.
  Demo and SKR share the same evaluation-series digest and are not independent
  samples.

### P50 shrinkage diagnostic

A read-only experiment on the same exports compared subtracting fixed values
from the daily P50:

- SCA: production P50 WAPE 1.4661 / pinball 0.1930; subtracting 0.3/day gives
  1.1247 / 0.1480; subtracting 1.0/day gives 1.0064 / 0.1325; zero-demand
  baseline is 1.0000 / 0.1316.
- Demo/SKR: production 1.3655 / 0.2136; subtracting 0.3/day gives
  1.0882 / 0.1702; subtracting 1.0/day gives 1.0164 / 0.1590; zero-demand
  baseline P50 pinball is 0.1564.

This diagnostic does **not** justify changing the live P50: the canonical
order target is `P50 * protection_days + (P80 - P50) * protection_days`, which
equals `P80 * protection_days`. Lowering P50 while holding P80 fixed changes
only the displayed buffer split, not target stock or suggested quantity.
Changing the quantity-driving P80/P90 and data/lead-time gates requires a
separate calibrated policy decision.

## Suites executed

| Suite ID | Test command or workflow | Result | Notes |
|---|---|---|---|
| `AI-001` | `python -m pytest tests/retail_platform/test_policy_shadow.py -q` | PASS: 8 passed | Includes non-executable canonical draft clearing; offline fixtures only |
| `AI-002` | `python -m pytest tests eval/test_report_manifest.py -q` | PASS: 168 passed | Full local offline suite on the committed worktree |
| `AI-003` | `python -m compileall -q retail_platform eval tests`; `git diff --check` | PASS | Syntax and whitespace checks only |
| `CAL-001` | Read-only 8-window model benchmark on SCA and Demo exports | COMPLETE / REPORT_ONLY | No persistence, no model promotion; reports untracked under `.local/` |
| `DEPLOY-001` | Dokploy `orithos` / `production` / `ai-services` Compose deployment | PASS: Done for `4416c54` | Deployment `u2gEzTcqSde5SkT0C-rvI` |
| `HEALTH-001` | `GET https://ai.orithos.com.au/healthz` | PASS: HTTP 200 UP | Process health only; not tenant runtime identity or output acceptance |

## Saved pre-gate SCA shadow report

- A previously saved read-only comparison
  (`orithos-ai-services-v2/.local/policy-shadow-sca-20261231-21d.json`,
  captured before this fix) covered 2,000 SKUs; suggested units were 8,800
  from the legacy prototype versus 11,023 canonical, and target stock was
  9,425.27 versus 11,214.98. It reported `readinessMode=EXECUTABLE` at the
  time, so it is not valid evidence for the current readiness-gate behavior.
- After a live unauthenticated/authenticated probe of
  `POST https://ai.orithos.com.au/v1/replenishment/shadow-compare` returned
  HTTP 403, no authenticated online shadow comparison or tenant runtime-SHA
  check was claimed. The saved report is retained as historical comparison
  data only; it is not operator acceptance or a basis for changing live rules.

## Summary

- Passed: 8 shadow tests, 168 full offline tests, compileall and diff checks.
- Deployed: AI-services Compose reports Done for exact commit `4416c54`;
  external `/healthz` is HTTP 200 UP.
- Calibration: eight-window benchmark confirms production P80/P90 pinball is
  relatively strong while P50/WAPE remain weak; P50 shrinkage was rejected as
  a live change because it does not change the P80-based order target.
- Not run / still open: authenticated online shadow comparison, operator
  acceptance of changed recommendations, confirmed lead-time onboarding,
  forecast certification, model promotion and any business write. All three
  store gates remain `SHADOW`.

## Follow-up

1. Resolve authenticated gateway access or a supported operator path for a
   read-only live shadow comparison on SKR and SCA; do not bypass access
   controls or record tokens.
2. Prioritize confirmed lead-time provenance in the live export/operator path,
   then P50/P80/P90 calibration and forecast certification per store/segment.
3. Review real change reasons with the store operator before promoting any
   canonical-vs-legacy recommendation change.

## Evidence rules

- No credentials, tokens, connection strings, raw customer data or full
  database URLs are recorded in this session.
- Fixture tests, saved reports and deployment identity do not prove live
  forecast quality, fill rate, service level or business outcomes.
- The `.local/` exports and reports are untracked working evidence and must
  not be committed.
