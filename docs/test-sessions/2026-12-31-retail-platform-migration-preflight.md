# 2026-12-31 — retail-platform PostgreSQL migration source preflight

- Date / environment: 2026-12-31 Asia/Shanghai; Windows local workspace plus disposable PostgreSQL 17.11 at `127.0.0.1:55432`; POS is documentation-only in this slice.
- AI-services source: `440e754` (`feat(retail-platform): preflight SQLite integrity for PostgreSQL migration`), repository `aishawn/orithos-ai-services`.
- POS evidence commit: recorded after this session is committed; POS `main` starts from `eb62b74a33a251da125d09f6213a0c60b7986fd9` with unrelated pre-existing dirty/untracked files that are not part of this slice.

## Implemented

- `retail_platform/store/migrate_sqlite_to_postgres.py`
  - `_check_source_integrity(...)` runs SQLite `PRAGMA integrity_check`; unreadable/corrupt sources raise `MigrationError` rather than a raw SQLite exception.
  - `preflight_sqlite_migration(source_path)` opens the source read-only, checks integrity and current `user_version=1`, excludes `schema_meta`, and returns `status=READY_FOR_MIGRATION`, `source_integrity_check=ok`, `tables_count`, `rows`, and per-table counts. It needs no target URL and changes no rows.
  - `migrate_sqlite_to_postgres(...)` now runs the same integrity check before reading/copied tables and includes `source_integrity_check=ok` in `COPIED_AND_VERIFIED` reports. Existing atomic copy, empty-target check, count/digest verification and rollback semantics are unchanged.
  - CLI adds `--preflight`: validates/report counts without `RETAIL_PLATFORM_DATABASE_URL`; failures return JSON `status=FAILED` and exit code 1.

## Validation (local)

- `python -m pytest tests/retail_platform/test_repository_postgres.py -k 'preflight' -q` → 3 passed (offline; no target URL).
- With `RETAIL_PLATFORM_TEST_POSTGRES_URL=postgresql://postgres@127.0.0.1:55432/postgres`: `python -m pytest tests/retail_platform/test_repository_postgres.py -q` → 12 passed.
- With the same temporary test URL: `python -m pytest tests eval/test_report_manifest.py -q` → 205 passed.
- `python -m compileall -q retail_platform eval`, `git diff --check` passed. Added tests cover preflight counts/version/integrity, CLI preflight without a target env, unreadable-file refusal, and integrity marker in a real copy report.

## Deployment and live checks

- Pushed `440e754` to `aishawn/orithos-ai-services` `main` (`eee4d52..440e754`).
- Dokploy `orithos` / `production` / `ai-services` deployment `tX4Ah1_fHnDfrUflMRE0h` (created `2026-12-31T10:05:47.635Z`) reports `done` for the exact commit title (record `commit=null`).
- Public `GET https://ai.orithos.com.au/healthz` → HTTP 200 `{"status":"UP","service":"ai-gateway"}`.

## Limits / next

- This is a CLI/source-integrity hardening slice only. It does not provision production PostgreSQL, run a migration/cutover, switch the deployed backend, or prove live data copy. The deployed environment was last checked with `RETAIL_PLATFORM_DATABASE_URL` absent and still uses SQLite.
- No live SQLite copy/real-data scale rehearsal or production backend-selection verification was performed; no RLS, per-tenant database, connection pooling, backup/restore drill, or cutover/rollback runbook is added.
- No supplier/lead-time edit, lead-time confirmation, forecast certification, POS approval/draft/purchase/receipt, operator acceptance, model promotion or business write. All three stores remain `forecast=ADVISORY`, `replenishment=SHADOW/BLOCKED`.
