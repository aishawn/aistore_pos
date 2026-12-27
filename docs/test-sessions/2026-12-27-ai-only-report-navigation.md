# Test Session: 2026-12-27 AI-only report navigation

## Session metadata

| Field | Value |
|---|---|
| Session ID | `2026-12-27-ai-only-report-navigation` |
| Started / timezone | 2026-12-27, Asia/Shanghai |
| Operator | coding agent |
| Branch | `main` |
| Source SHA | `1fb9a517177faefa35b62f478819f666fa58fa63` |
| Runtime SHA | `1fb9a517177faefa35b62f478819f666fa58fa63` (Demo frontend and backend via `/api/public/version`; builtAt frontend `2026-12-27T12:23:53.475Z`, backend `2026-12-27T12:23:52Z`) |
| Environment | local Next.js fixture/Playwright and static checks; online read-only version probe only |
| Database | not applicable |
| Real business writes | 0 |

## Suites executed

| Suite ID | Test command or workflow | Result | Evidence | Notes/blocker |
|---|---|---|---|---|
| `UI-001` | `npm run typecheck` in `pos-ui` | PASS | exit 0 | Final committed source; includes the hydration-safe gate return path. |
| `UI-002` | `node src/lib/workspace-route-policy.test.ts` | PASS, 3/3 | Node TAP output | Native Node v22 type stripping. Covers allowed read-only reports, blocked POS/checkout routes and traversal inputs, and every AI-only sidebar destination. Not the complete UI unit suite. |
| `UI-003` | `npx playwright test e2e/ai-only-today.spec.ts -g "AI-only (opens a read-only report\|keeps a POS page URL)"` | PASS, 2/2 (9.6 s) | Playwright list output | Local fixture with intercepted APIs. Report test keeps `/reports/ai/7001?from=assistant` and renders the mocked table. Gate test keeps `/products?q=pale`, shows the in-place explanation, then verifies `next` is carried to store mode and activation. |
| `UI-004` | `npx playwright test e2e/ai-only-today.spec.ts --reporter=list` | 3 passed, 1 failed | Playwright list output; `test-results/artifacts/ai-only-today-AI-only-Toda-e229c-ked-attention-not-POS-setup/` (local, ignored) | Ran before the final hydration-only gate tweak while the shared worktree also contained other uncommitted work. The unrelated "AI-only Today leads..." case expected old prefill text to remain, but concurrent `SellAiPanel.tsx` work auto-sent `?ask=` and cleared the input. That code and test state are not part of this commit; the failure is not counted as a pass. The two new tests and the existing voice test passed. The two new tests were rerun 2/2 after the final tweak (UI-003). |
| `UI-005` | `GET https://demo.orithos.com.au/api/public/version` | PASS | Public read-only JSON response | Frontend and backend both report `1fb9a517177faefa35b62f478819f666fa58fa63`, matching the pushed source SHA. This confirms deployment identity only, not authenticated UI acceptance. |

## Summary

- Passed: final-source typecheck, 3/3 route-policy unit assertions, 2/2 task Playwright tests; Demo deployment identity matches the source SHA.
- Blocked: authenticated online UI acceptance was not run because it would require an existing AI-only session/outlet on Demo or an explicit store-mode switch. No production mode or business data was changed.
- Failed: one unrelated pre-existing E2E case in the shared dirty worktree (see `UI-004`); it was caused by concurrent uncommitted auto-send work, not by commit `1fb9a517`.
- Not run: full Playwright suite after the final tweak; full backend build (no backend source changed); production business writes; a real store-mode switch.
- Business impact: none. This change only widens the AI-only client-side read-only report boundary, replaces the silent redirect with an explanation, and carries a validated `next` path through the existing switch flow. Backend authorization remains authoritative.

## Follow-up

1. On an outlet already in an AI-only session, run an authenticated read-only online smoke of the assistant's "View full report" link and the store-mode gate, without executing a mode switch or business write.
2. Run the complete Playwright file on a clean task-only checkout for a full-suite result; the shared local worktree contains unrelated in-progress edits.

## Evidence rules

- Local fixture results above prove UI routing only. They do not prove authenticated online behavior or authorize store-mode or business writes.
- Runtime identity is the public read-only `/api/public/version` response on Demo: frontend commit `1fb9a517177faefa35b62f478819f666fa58fa63` built `2026-12-27T12:23:53.475Z`; backend commit `1fb9a517177faefa35b62f478819f666fa58fa63` built `2026-12-27T12:23:52Z`.
- The concurrent dirty-worktree failure output is local and ignored; no secrets, cookies, tokens, or provider bodies are included in this report.
