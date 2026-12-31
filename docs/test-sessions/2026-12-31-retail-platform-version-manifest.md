# 2026-12-31 — retail-platform implementation version manifest

- Date / environment: 2026-12-31 Asia/Shanghai; Windows local workspace, `C:\Users\ai_sh\miniconda3\python.exe` (Python 3.13); POS is documentation-only in this slice.
- AI-services source: `c9c4b39d5d39c332f9e0d21999e19991aa5e5071` (`feat(retail-platform): expose implementation version manifest`), repository `aishawn/orithos-ai-services`.
- POS evidence base: `origin/main` at `658895c96f4cb243fa992f0914303a89518fec40`; unrelated pre-existing dirty/untracked files are left untouched.

## Implemented

- `retail_platform/decision_versions.py`
  - Adds `VERSION_MANIFEST_SCHEMA = "retail_version_manifest_v1"` and `build_retail_version_manifest()`.
  - Returns a deterministic, sorted implementation inventory: `components` for `data_contract=retail-data.v1`, `decision_metadata_schema=replenishment_decision_versions_v1`, `forecast_engine=retail_platform.forecast_engine/v1`, `input_fingerprint=orithos-canonical-replenishment-inputs-v1` and `replenishment_policy=canonical_v2`; sorted `segment_models`; and two explanatory notes.
  - Notes state explicitly that this is an implementation manifest, not a model-quality, calibration, activation or promotion certificate, and that per-store readiness and POS approval still govern execution.
- `RetailPlatform.version_manifest()` returns the manifest without reading tenant or store data. `GET /v1/version-manifest` in `retail_platform/api/app.py` is authenticated through the existing `current_principal` dependency; external gateway path is `GET /v1/retail/version-manifest`.
- Tests in `tests/retail_platform/test_version_manifest.py` cover deterministic sorted content, exact component versions, the segment-model map and explanatory note, plus 401 without auth and 200 with an authenticated API client. README/DESIGN document that the route is an implementation-version manifest only, with no gate, quality or business-write semantics.
- Does not change quantities, gates, policy, model selection, readiness, recommendation payloads, persistence or POS application code.

## Validation (local)

- Focused `python -m pytest tests/retail_platform/test_version_manifest.py tests/retail_platform/test_api.py -q` → 8 passed.
- With no `RETAIL_PLATFORM_TEST_POSTGRES_URL`, full offline `python -m pytest tests eval/test_report_manifest.py -q` → 206 passed, 15 skipped.
- `python -m compileall -q retail_platform eval` and `git diff --check` passed (only harmless Windows Git LF→CRLF warnings). PostgreSQL repository tests were not run separately for this slice; the skipped count is the existing offline PostgreSQL suite.

## Deployment and live checks

- Commit `c9c4b39d5d39c332f9e0d21999e19991aa5e5071` pushed to `origin/main` (`5add09b..c9c4b39`) via `http://127.0.0.1:7890`.
- Dokploy `orithos` / `production` / `ai-services` deployment `VjYUtrOlEPIYRCjZAxZoQ` (created `2026-12-31T11:23:44.218Z`) reports `done` for the exact commit title; its recorded `commit` field is `null`.
- Public `GET https://ai.orithos.com.au/healthz` → HTTP 200 `{"status":"UP","service":"ai-gateway"}`.
- Authenticated read-only `GET https://ai.orithos.com.au/v1/retail/version-manifest` with the POS-configured `AI_SERVICE_TOKEN`, `X-Orithos-Tenant: skr` and `X-Orithos-Store: main` returned HTTP 200 (826 bytes). The response matched the source manifest: `retail_version_manifest_v1`, `retail_platform`, the five component entries above, segment models `best_selling=seasonal_naive_ew_v1`, `intermittent=recency_weighted_mean_v1`, `ordinary=two_stage_occurrence_v1`, and both boundary notes. Unauthenticated GET returned HTTP 401.
- Raw sanitized response is ignored at `orithos-ai-services-v2/.local/live-version-manifest-20261231.json`. Only one authenticated call was made because the route does not accept or return tenant/store business data; no persistence or business write was requested.

## Limits / next

- This is a static implementation registry derived from this build's constants. It is not a training/calibration/model-artifact registry, data-lineage store, activation record, per-store gate state or model-promotion decision; it does not prove which store has passed a gate or which backend it uses.
- The route exposes no version-history table and no runtime build metadata beyond the compiled constants; tenant runtime-SHA remains unverified for this service.
- Live storage remains SQLite; all three stores remain `forecast=ADVISORY` and `replenishment=SHADOW/BLOCKED`; no lead-time confirmation, forecast certification, POS approval/draft/purchase/receipt, operator acceptance, model promotion or business write was performed.
