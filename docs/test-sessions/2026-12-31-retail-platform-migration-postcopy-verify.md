# 2026-12-31 — retail-platform PostgreSQL migration post-copy verification

- Date / environment: 2026-12-31 Asia/Shanghai; Windows local workspace plus disposable PostgreSQL 17.11 at `127.0.0.1:55432`; POS is documentation-only in this slice.
- AI-services source: `e94015b` (`feat(retail-platform): verify committed PostgreSQL migration rows`), repository `aishawn/orithos-ai-services`.
- POS evidence base: `origin/main` at `72f7a1581bfdad94378da2058b5ec5bcd364e905`; unrelated pre-existing dirty/untracked files are left untouched.

## Implemented

- `retail_platform/store/migrate_sqlite_to_postgres.py`
  - New `verify_sqlite_to_postgres(source_path, database_url) -> dict`: independent, read-only post-copy check. It snapshots the source SQLite tables/columns/counts/digests (same integrity and `user_version=1` checks as copy), then opens PostgreSQL with a `REPEATABLE READ READ ONLY` snapshot, compares table and column sets, and recomputes per-table counts and order-independent SHA-256 row digests.
  - Clean result: `status="VERIFIED_MATCH"`, `source_kind="sqlite"`, `target_kind="postgresql"`, `source_integrity_check="ok"`, `tables_count`, `rows`, `mismatches=[]`, and a per-table list with `source_rows`, `target_rows`, `rows_match`, `digest_match`.
  - Row count/digest difference: returns `status="VERIFIED_MISMATCH"` with `mismatches` listing affected table names and per-table booleans, without copying or repairing data. CLI exits 1 for mismatch.
  - Missing/extra tables, column-set mismatch, connection/query failure: sanitized `MigrationError`; no database URL in messages.
  - CLI adds mutually exclusive `--verify`; it uses the existing `--target-url-env` (default `RETAIL_PLATFORM_DATABASE_URL`) and prints the JSON report to stdout. `--preflight` behavior is unchanged.
- Tests added to `tests/retail_platform/test_repository_postgres.py`: match after real copy; target tamper detected as `VERIFIED_MISMATCH` with unchanged row count and false digest match; uninitialized target rejected with missing-table error; CLI `--verify` returns 0 on match and 1 on mismatch.
- `retail_platform/README.md` and `retail_platform/DESIGN.md` document the post-copy verify semantics and limits.

## Validation (local)

- `RETAIL_PLATFORM_TEST_POSTGRES_URL=postgresql://postgres@127.0.0.1:55432/postgres python -m pytest tests/retail_platform/test_repository_postgres.py -q` → 16 passed.
- Same env, full `python -m pytest tests eval/test_report_manifest.py -q` → 209 passed.
- `python -m compileall -q retail_platform eval` and `git diff --check` passed.
- Source diff scope: 4 files, +242/-3 lines (`migrate_sqlite_to_postgres.py`, tests, README, DESIGN).

## Deployment and live checks

- Commit `e94015b` pushed to `aishawn/orithos-ai-services` `main` (`440e754..e94015b`; first push saw a stale/non-fast-forward rejection, then fetch + push succeeded).
- Dokploy `orithos` / `production` / `ai-services` deployment `E53TThYC7Hvg7nT4SmXN8` (created `2026-12-31T10:21:21.146Z`) reports `done` for the exact commit title (record `commit=null`).
- Public `GET https://ai.orithos.com.au/healthz` → HTTP 200 `{"status":"UP","service":"ai-gateway"}`.

## Limits / next

- This adds only post-copy verification logic/CLI. No production PostgreSQL was provisioned, no real store SQLite data was migrated/copied, and no cutover, rollback, backup/restore drill, real-data scale rehearsal, backend-switch verification, RLS, per-tenant DB, connection pooling, or tenant runtime-SHA check was performed. Deployed environment still has no `RETAIL_PLATFORM_DATABASE_URL` and remains SQLite.
- No public HTTP route exposes this CLI. No supplier edit/lead-time confirmation, forecast certification, POS approval/draft/purchase/receipt, operator acceptance, model promotion or business write. All three stores remain `forecast=ADVISORY`, `replenishment=SHADOW/BLOCKED`; no V1 runtime changes.
