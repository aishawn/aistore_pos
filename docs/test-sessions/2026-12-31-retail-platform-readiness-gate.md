# Test Session: 2026-12-31 Retail platform execution readiness safety gate

## Session metadata

| Field | Value |
|---|---|
| Session ID | `2026-12-31-retail-platform-readiness-gate` |
| Date / timezone | 2026-12-31, Asia/Shanghai |
| Operator | coding agent |
| Repo / branch | `aishawn/orithos-ai-services`, `main` (clean worktree `orithos-ai-services-v2`); POS docs only in `aishawn/aistore_pos` |
| Feature commit | `fdb567d8326805c24167561eff3931e65550959a` |
| Docs commit | `9f7ed2fe44d9ea9ce0bf69ea682a0efea2c368fd` |
| Environment | Windows workstation, Python local offline tests; Dokploy deployment; read-only authenticated live readiness API |
| Scope | Prevent `EXECUTABLE` replenishment output when lead times or forecast certification are not confirmed; verify three-store live modes |
| Business writes | 0 |

## Why this change was made

The V2 readiness calculator could report
`replenishment.mode=EXECUTABLE` while the store had zero confirmed supplier
lead times and the forecast was only `ADVISORY`. The existing
`lead_time_coverage` check was required only for the data-quality `status`, and
the forecast certification check was non-required; the executable decision
looked only at required checks plus `forecast.mode == "CERTIFIED"`. This meant
an unconfirmed lead-time buffer could still be presented as executable output.
The live supplier export also omits lead-time provenance, so numeric lead times
normalise to `DERIVED` and must remain non-executable until explicitly
confirmed.

## Implementation summary

- `retail_platform/onboarding/readiness.py`: forecast certification is now a
  required admission gate, including a certified horizon check. Executable
  replenishment requires positive `lead_time_coverage` (confirmed terms),
  a contracted forecast certification for at least the requested horizon,
  passing data checks, sufficient inventory snapshots and a non-blocked data
  gate. Otherwise the capability remains `SHADOW` or `BLOCKED` and exposes the
  blocking check. The API passes the requested forecast days through to the
  gate.
- `retail_platform/engines/canonical_replenishment.py` and
  `RetailPlatform._primary_term`: both `MANUAL` and `MANUAL_CONFIRMED` supplier
  lead-time sources are treated as confirmed, matching the repository and
  readiness semantics. Missing, `DERIVED`, legacy or receipt-derived terms
  remain non-confirmed.
- Added tests for the gate and regression cases in
  `tests/retail_platform/test_readiness.py`,
  `tests/retail_platform/test_canonical_replenishment.py`,
  `tests/retail_platform/test_api.py` and
  `tests/retail_platform/test_orithos_export_connector.py`. The live export
  connector test confirms numeric supplier lead times normalise to `DERIVED`
  without inventing confirmation.
- `retail_platform/README.md` documents that the live `orithos_export` source
  currently omits supplier lead-time provenance, so live stores remain
  `SHADOW` until the export carries explicit provenance or an
  operator-confirmation path records `MANUAL_CONFIRMED`.
- No POS application code, model, production forecast/replenishment rule or
  business data was changed by this slice.

## Suites executed

| Suite ID | Test command or workflow | Result | Notes |
|---|---|---|---|
| `AI-001` | Focused readiness/canonical/API/connector tests | PASS: 35 passed | Offline fixtures; includes new gate and provenance cases |
| `AI-002` | `python -m pytest tests eval/test_report_manifest.py -q` | PASS: 167 passed | Full local offline suite; no business database |
| `AI-003` | `python -m compileall -q retail_platform tests`; `git diff --check` | PASS | Syntax and whitespace checks only |
| `DEPLOY-001` | Dokploy `orithos` / `production` / `ai-services` Compose deployment page | PASS: `Done` for `fdb567d` (`Gate executable replenishment on confirmed leads and certified forecast`), and `Done` for docs commit `9f7ed2fe` | `deployment.allByCompose` shows Done entries; exact commit title matches |
| `DEPLOY-002` | `GET https://ai.orithos.com.au/healthz` | PASS: HTTP 200 `{"status":"UP","service":"ai-gateway"}` | Gateway process health; not a tenant runtime-SHA exchange |
| `LIVE-001` | Authenticated `GET /v1/retail/data/readiness?store_id=main` for `skr`, `sca`, `demo` with `Authorization: Bearer $AI_SERVICE_TOKEN`, `X-Orithos-Tenant`, `X-Orithos-Store: main` | PASS: read-only; all three return `forecast=ADVISORY`, `replenishment.status=BLOCKED`, `replenishment.mode=SHADOW`, blocker `lead_time_coverage` | No business writes; no response tokens recorded |

## Data and results

- Live readiness after the gate deployment:
  - `skr`: products 10,868, sales days 1,066, confirmed leads 0, raw leads
    10,426, confirmed coverage 0.0, raw coverage 0.972.
  - `sca`: products 5,084, sales days 1,015, confirmed leads 0, raw leads
    1,790, confirmed coverage 0.0, raw coverage 1.0.
  - `demo`: products 10,868, sales days 1,066, confirmed leads 0, raw leads
    10,426, confirmed coverage 0.0, raw coverage 0.972.
  - All three: forecast `ADVISORY`, replenishment data `status=BLOCKED`,
    replenishment `mode=SHADOW`, sole blocker `lead_time_coverage`.
- This confirms the intended safety behavior: a store with no explicitly
  confirmed supplier lead times does not expose executable replenishment output,
  even though its raw lead-time coverage looks high.
- The live check used the gateway route with platform tenant headers and
  `store_id=main`; attempts with POS outlet IDs 87/205/1 returned 404 and are
  not product evidence.
- No model calibration, promotion, supplier edit, POS draft, purchase order or
  inventory write was performed. Real forecast WAPE/pinball results from the
  prior SCA/SKR real-export benchmark remain report-only and unchanged.

## Summary

- Passed: focused 35 tests, full 167 tests, compileall, `git diff --check`.
- Deployed: AI-services `ai-services` Compose reports Done for code commit
  `fdb567d` and docs commit `9f7ed2fe`; external health UP.
- Live-verified (read-only): SKR/SCA/Demo all remain `SHADOW` with
  `lead_time_coverage` as the replenishment blocker.
- Not run / still open: supplier lead-time provenance in the live export or an
  operator confirmation path, tenant runtime SHA exchange, model
  calibration/promotion, authenticated real policy-shadow comparison and any
  business write.

## Follow-up

1. Carry explicit lead-time provenance (or an operator confirmation path that
   records `MANUAL_CONFIRMED`) into the V2 platform before expecting any store
   to become executable.
2. Keep forecast calibration and quantile promotion separate from data-gate
   readiness; do not present `SHADOW` output as an executable recommendation.
3. Re-run authenticated real policy-shadow comparison only when the underlying
   export and certification inputs are sufficient, and record it as report-only.

## Evidence rules

- No credentials, tokens, connection strings or raw customer data are recorded
  in this session.
- Fixture tests, Dokploy deployment identity and read-only live readiness prove
  code behavior and current store modes only; they do not prove forecast
  accuracy, service level, cost savings or business outcomes.
