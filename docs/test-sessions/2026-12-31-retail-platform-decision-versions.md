# 2026-12-31 — retail-platform replenishment decision versions

- Date / environment: 2026-12-31 Asia/Shanghai; Windows local workspace, `C:\Users\ai_sh\miniconda3\python.exe` (Python 3.13); POS is documentation-only in this slice.
- AI-services source: `5add09ba5dd4c5911a64f4f7247e2005d63a8f7d` (`feat(retail-platform): version replenishment decision provenance`), repository `aishawn/orithos-ai-services`.
- POS evidence base: `origin/main` at `4ddce40228a6b34693e5cd35a820886d0f4e20c1`; unrelated pre-existing dirty/untracked files are left untouched.

## Implemented

- `retail_platform/decision_versions.py`
  - Adds `DECISION_VERSIONS_SCHEMA = "replenishment_decision_versions_v1"`, `RETAIL_DATA_CONTRACT_VERSION = "retail-data.v1"`, `FORECAST_MODEL_VERSION = "retail_platform.forecast_engine/v1"` and `INPUT_FINGERPRINT_ALGORITHM = "orithos-canonical-replenishment-inputs-v1"`.
  - Adds `build_replenishment_decision_versions(...)`: projects tenant/store, `as_of`, horizon/coverage, policy version, sorted `SEGMENT_MODELS`, forecast policy config, replenishment policy config and sorted replenishment inputs with the volatile `now` field removed; hashes canonical JSON with SHA-256 to produce `source_version="sha256:<hex>"`.
  - Returns `schema_version`, `contract_version`, `model_version`, `policy_version`, `source_version`, `input_fingerprint_algorithm` and `segment_models`. The returned block is an immutable audit/replay aid, not a quality, calibration, training or model-registry claim.
- `retail_platform/engines/canonical_replenishment.py` exports `CANONICAL_POLICY_VERSION = "canonical_v2"` and uses it in decision/policy output.
- `RetailPlatform.replenishment_plan(...)` in `retail_platform/platform.py` attaches `versions` to the plan result and to the persisted recommendation payload. `replenishment_draft_handoff(...)` includes the stored `versions` value (older recommendations return `null`). Quantities, gates, policy and model selection are unchanged.
- Tests in `tests/retail_platform/test_canonical_replenishment.py` and `tests/retail_platform/test_end_to_end.py` cover deterministic digest, sensitivity to input/policy configuration, plan/version presence, persisted recommendation payload and handoff propagation. `retail_platform/README.md` and `retail_platform/DESIGN.md` document the metadata boundary.

## Validation (local)

- `python -m pytest tests/retail_platform/test_canonical_replenishment.py tests/retail_platform/test_end_to_end.py -q` → 13 passed.
- With no `RETAIL_PLATFORM_TEST_POSTGRES_URL`, full offline `python -m pytest tests eval/test_report_manifest.py -q` → 204 passed, 15 skipped.
- `python -m compileall -q retail_platform eval` and `git diff --check` passed (only harmless Windows Git LF→CRLF warnings).

## Deployment and live checks

- Commit `5add09ba5dd4c5911a64f4f7247e2005d63a8f7d` pushed to `origin/main` (`aa189d6..5add09b`).
- Dokploy `orithos` / `production` / `ai-services` deployment `2rMtUnh5o07EeaBYpX2rW` (created `2026-12-31T11:05:37.888Z`) reports `done` for the exact commit title; its recorded `commit` field is `null`.
- Public `GET https://ai.orithos.com.au/healthz` → HTTP 200 `{"status":"UP","service":"ai-gateway"}`.
- Authenticated read-only `POST /v1/retail/replenishment/recommend` with `store_id=main`, `coverage_days=21`, `persist=false`, `include_no_demand=false` returned HTTP 200 for SKR and SCA. Both plans carried `schema_version=replenishment_decision_versions_v1`, `policy_version=canonical_v2`: SKR `source_version=sha256:21634fe63ef65111fd36fb8c733d4aae02448411659a8601e03be2ed932be1a7` (251 lines); SCA `source_version=sha256:15f888aa70a5f1e9d7ed9501c8dc64c4eb2339a8f94499427737b3acacd15863` (222 lines). Raw responses remain ignored in `orithos-ai-services-v2/.local/live-recommend-version-skr.json` and `live-recommend-version-sca.json`. No persistence or business write was requested.

## Limits / next

- This is version and input-fingerprint metadata, not a full model registry or lineage system: there is no training artifact ID, training snapshot, calibration record, provider prompt/config snapshot, quality gate or model-promotion decision. `model_version` identifies the engine code line and `source_version` identifies the canonical inputs/policy projection only; the same inputs/configs deterministically reproduce the digest, but different inputs may change it without changing quality.
- Existing persisted recommendations created before this slice have no `versions` field and are not backfilled; their handoff output returns `null`. Future evaluation/outcome comparisons must pair the version block with the recommendation and must not treat an older record as versioned.
- The live check computed read-only plans only for SKR/SCA; Demo was not separately called. All stores remain `forecast=ADVISORY`, `replenishment=SHADOW/BLOCKED`; there is no lead-time confirmation, forecast certification, POS approval/draft/purchase/receipt, operator acceptance, model promotion, model-policy quality improvement or business write. Live platform storage remains unchanged (no backend cutover).
