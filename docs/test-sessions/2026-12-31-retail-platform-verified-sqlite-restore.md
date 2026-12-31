# 2026-12-31 — retail-platform verified SQLite restore

- Date / environment: 2026-12-31 Asia/Shanghai; Windows local workspace, `C:\Users\ai_sh\miniconda3\python.exe` (Python 3.13), plus disposable PostgreSQL 17.11 at `127.0.0.1:55432`. POS is documentation-only in this slice.
- AI-services source: `aa189d6` (`feat(retail-platform): add verified SQLite restore command`), repository `aishawn/orithos-ai-services`; full hash is recorded in the deployment evidence below.
- POS evidence base: `origin/main` at `5d87f0cb23caf5f29ad381c52d6d7433b8c50515`; unrelated pre-existing dirty/untracked files are left untouched.

## Implemented

- `retail_platform/store/migrate_sqlite_to_postgres.py`
  - New `restore_sqlite_backup(backup_path, target_path) -> dict[str, Any]`: opens the source backup read-only and requires a current-schema (`user_version=1`) SQLite platform database. It snapshots the source's integrity, tables/columns, row counts and order-independent SHA-256 row digests before restoring.
  - Refuses a missing backup, the same source/target path, or any existing target path. It never overwrites or modifies an existing database.
  - Creates parent directories as needed, reserves the new target exclusively (`O_CREAT | O_EXCL`), copies through the SQLite backup API, reopens the target read-only and requires exact equality with the pre-restore source snapshot.
  - Clean result: `status="RESTORE_VERIFIED"`, `source_kind="sqlite"`, `target_kind="sqlite"`, `data_schema_version`, `source_integrity_check="ok"`, `target_integrity_check="ok"`, `tables_count`, `rows`, and per-table `rows` + `digest_match`.
  - On source/snapshot/copy/verification failure, removes only the newly created target and raises a sanitized `MigrationError`. This is restore to a new path, not in-place recovery, live-volume replacement, rotation or cutover.
  - CLI adds `--restore-to PATH`; it is mutually exclusive with `--backup-to`, `--preflight` and `--verify`. It needs no target database URL, prints JSON, and exits 1 with sanitized JSON on failure.
- Tests added to `tests/retail_platform/test_repository_postgres.py`: restored copy recovers prior state after the live test database is mutated/deleted; restored copy can seed a real PostgreSQL migration and `--verify`/`verify_sqlite_to_postgres` returns `VERIFIED_MATCH`; existing and same-path targets are refused without overwriting bytes; CLI restore succeeds/fails with no target-database environment URL.
- `retail_platform/README.md` and `retail_platform/DESIGN.md` document `--restore-to`, its verified equality semantics and its explicit non-cutover limits.

## Validation (local)

- `RETAIL_PLATFORM_TEST_POSTGRES_URL=postgresql://postgres@127.0.0.1:55432/postgres python -m pytest tests/retail_platform/test_repository_postgres.py -q` → 25 passed (4 new restore tests).
- Full offline `python -m pytest tests eval/test_report_manifest.py -q` → 203 passed, 15 skipped.
- `python -m compileall -q retail_platform eval` and `git diff --check` passed (only harmless Git LF→CRLF warnings on Windows).
- The PostgreSQL test server was a disposable local cluster; after tests it was stopped and its temporary directory removed. No repository test data or platform data was touched.

## Deployment and live checks

- Commit `aa189d6` pushed to `aishawn/orithos-ai-services` `main` (`70c09a4..aa189d6`) through the local proxy.
- Dokploy `orithos` / `production` / `ai-services` deployment `InHMU3eWxU-c4RE_XlFX6` (created `2026-12-31T10:51:44.017Z`) reports `done` for the exact commit title (record `commit=null`).
- Public `GET https://ai.orithos.com.au/healthz` → HTTP 200 `{"status":"UP","service":"ai-gateway"}`.
- The CLI has no public HTTP route; deployment proves the API/worker stack health, not execution of a restore on live data.

## Limits / next

- The deployed environment was not changed in this slice; the live platform remains configured for SQLite. No live-volume backup was restored and no live restore/cutover/rollback, backup rotation, encryption, off-host storage, production PostgreSQL, RLS, per-tenant database, connection pooling or real-data copy/reconciliation rehearsal was performed.
- The local tests prove the restore primitive against disposable SQLite test databases and a disposable PostgreSQL cluster only. They do not prove operator acceptance or live-volume correctness.
- No supplier edit or lead-time confirmation, forecast certification, POS approval/draft/purchase/receipt, operator acceptance, model promotion or business write occurred. All three stores remain `forecast=ADVISORY`, `replenishment=SHADOW/BLOCKED`.
