# 2026-12-31 — retail-platform verified SQLite backup

- Date / environment: 2026-12-31 Asia/Shanghai; Windows local workspace, Python 3.13 via `C:\Users\ai_sh\miniconda3\python.exe`, plus disposable PostgreSQL 17.11 at `127.0.0.1:55432`; POS is documentation-only in this slice.
- AI-services source: `70c09a4858473b37d5fa65e48bc9f718200f126f` (`feat(retail-platform): add verified SQLite backup command`), repository `aishawn/orithos-ai-services`.
- POS evidence base: `origin/main` at `5f56592dc2193da475715f661cda0f45d864526e`; unrelated pre-existing dirty/untracked files are left untouched.

## Implemented

- `retail_platform/store/migrate_sqlite_to_postgres.py`
  - New `backup_sqlite_database(source_path, backup_path) -> dict`: creates a new SQLite backup via the SQLite online backup API after a read-only source snapshot (integrity, `user_version=1`, tables/columns, counts and order-independent SHA-256 digests).
  - Refuses a missing source, the same path as source, or an already existing backup path. It never overwrites an existing backup.
  - Reopens the new backup read-only and requires identical tables, columns, row counts and row digests against the pre-backup source snapshot. Clean result: `status="BACKUP_VERIFIED"`, `source_kind="sqlite"`, `backup_kind="sqlite"`, `source_integrity_check="ok"`, `backup_integrity_check="ok"`, `tables_count`, `rows`, and per-table `rows` + `digest_match`.
  - On backup or verification failure, removes only the newly created partial backup and raises a sanitized `MigrationError`. The command never restores, replaces, rotates or uploads a database.
  - CLI adds `--backup-to PATH`, mutually exclusive with `--preflight` and `--verify`. It needs no target URL and prints JSON; failures emit sanitized JSON to stderr and exit 1.
- Tests added to `tests/retail_platform/test_repository_postgres.py`: verified backup can seed a real copy + post-copy verification; existing path is refused and its bytes remain unchanged; same source/backup path refused; unreadable source rejected without creating a backup; CLI works without a target URL and refuses a second run.
- `retail_platform/README.md` and `retail_platform/DESIGN.md` document `--backup-to` and its non-cutover limits.

## Validation (local)

- `RETAIL_PLATFORM_TEST_POSTGRES_URL=postgresql://postgres@127.0.0.1:55432/postgres python -m pytest tests/retail_platform/test_repository_postgres.py -q` → 21 passed.
- Same env, full `python -m pytest tests eval/test_report_manifest.py -q` → 214 passed.
- `python -m compileall -q retail_platform eval` and `git diff --check` passed.
- Source diff scope: 4 files, +216/-1 (`migrate_sqlite_to_postgres.py`, tests, README, DESIGN).

## Deployment and live checks

- Commit `70c09a4` pushed to `aishawn/orithos-ai-services` `main` (`e94015b..70c09a4`).
- Dokploy `orithos` / `production` / `ai-services` deployment `e3cnPLKrSi2hKr51Zf1sy` (created `2026-12-31T10:33:12.745Z`) reports `done` for the exact commit title (record `commit=null`).
- Public `GET https://ai.orithos.com.au/healthz` → HTTP 200 `{"status":"UP","service":"ai-gateway"}`.

## Limits / next

- The deployed environment was not changed in this slice; an earlier read-only Compose key check found `hasPlatformDatabaseUrl=false`, so the live platform remains configured for SQLite. This is not a live PostgreSQL deployment or data migration.
- No operator backup was run against a live volume, and no restore/cutover/rollback, backup rotation, encryption, off-host storage, RLS, per-tenant database, connection pooling or real-data copy/reconciliation rehearsal was performed.
- The CLI has no public HTTP route. No supplier edit or lead-time confirmation, forecast certification, POS approval/draft/purchase/receipt, operator acceptance, model promotion or business write occurred. All three stores remain `forecast=ADVISORY`, `replenishment=SHADOW/BLOCKED`.
