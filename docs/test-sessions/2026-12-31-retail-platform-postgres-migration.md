# Test Session: 2026-12-31 retail-platform verified SQLite to PostgreSQL migration

## Session metadata

| Field | Value |
|---|---|
| Session ID | `2026-12-31-retail-platform-postgres-migration` |
| Started / timezone | 2026-12-31, Asia/Shanghai |
| Operator | coding agent |
| Repos / branches | `aishawn/aistore_pos` `main` (documentation only); `aishawn/orithos-ai-services` `main` (worktree `orithos-ai-services-v2`, detached at `eee4d52`) |
| Source SHAs | AI-services `eee4d52aa8c0e68a5553ae2917bbcce69b83106b`; POS documentation commit recorded in `HANDOFF.md` |
| Environment | Local disposable PostgreSQL 17.11 on port 55432 with Python 3.11; Dokploy `orithos` / `production`; public `https://ai.orithos.com.au` |
| Scope | Add an operator-only, transactionally verified SQLite → PostgreSQL data-copy tool for the V2 retail-platform store; no production cutover |
| Business writes | 0 |

## Why this session was run

The previous slice made the retail-platform repository backend selectable
between SQLite and PostgreSQL, but the deployed service still uses SQLite and
there was no way to move its operational data into a PostgreSQL database. The
V2 plan requires a reviewable migration path without an unreviewed production
cutover. This slice adds a manual copy-and-verify routine, tests it against a
disposable PostgreSQL cluster, and records the remaining cutover boundaries.

## Code changes

- `retail_platform/store/migrate_sqlite_to_postgres.py`: new
  `migrate_sqlite_to_postgres(source_path, database_url) -> dict`,
  `MigrationError`, and CLI
  `python -m retail_platform.store.migrate_sqlite_to_postgres --source ... [--target-url-env RETAIL_PLATFORM_DATABASE_URL]`.
  The tool opens the SQLite source read-only, requires `PRAGMA user_version = 1`,
  initializes the target schema through `Repository(database_url=...)`, refuses
  any non-`schema_meta` target table that is not empty, locks source tables
  `EXCLUSIVE`, requires matching source/target columns, copies every table except
  `schema_meta` in batches inside one transaction, verifies per-table row counts
  and an order-independent SHA-256 digest over canonical row JSON, rolls back on
  failure, and returns `COPIED_AND_VERIFIED`. Error messages do not include the
  database URL. It is not a runtime fallback or automatic cutover; writers must
  be stopped and a backup taken first.
- `tests/retail_platform/test_repository_postgres.py`: four new PostgreSQL-only
  tests cover successful copy and digest verification, non-empty target refusal,
  stale source schema-version refusal, and sanitized CLI/environment failure.
- `retail_platform/README.md` and `retail_platform/DESIGN.md`: document the
  command, the quiescent-source/backup requirement, and the fact that no live
  cutover has been performed.

## Local validation

- With the disposable local PostgreSQL 17.11 cluster and
  `RETAIL_PLATFORM_TEST_POSTGRES_URL` set:
  `python -m pytest tests/retail_platform/test_repository_postgres.py -q`
  → **9 passed** (the five repository-backend tests plus four migration tests).
- With the same URL: `python -m pytest tests eval/test_report_manifest.py -q`
  → **202 passed**.
- `python -m compileall -q retail_platform tests` and `git diff --check`
  passed. Only local disposable data was copied; no production database, POS
  ledger, supplier master data, recommendation, draft, purchase order or receipt
  was written.

## Deployment and read-only online checks

- Pushed AI-services commit
  `eee4d52aa8c0e68a5553ae2917bbcce69b83106b`
  (`feat(retail-platform): add verified SQLite to PostgreSQL migration`) to
  `origin/main` through the configured proxy.
- Dokploy `orithos` / `production` / `ai-services`: deployment
  `qVhCZyzLL1mMqswJIuMJ_` (created `2026-12-31T09:48:56.309Z`) reports **done**
  for the exact commit title. The deployment record's `commit` field is null.
- `GET https://ai.orithos.com.au/healthz` → HTTP 200
  `{"status":"UP","service":"ai-gateway"}`.
- Read-only inspection of the deployed Compose environment key list reports
  `hasPlatformDatabaseUrl=false`: the live stack still has no
  `RETAIL_PLATFORM_DATABASE_URL` and therefore continues to use SQLite at
  `RETAIL_PLATFORM_DB_PATH`. No production PostgreSQL database was provisioned,
  no migration was run, and the new CLI has no public HTTP route to verify
  online.

## Limits and next steps

- This is implementation, local disposable-PostgreSQL validation, and deployment
  health verification, not a production cutover or data-migration rehearsal on
  real store data. The copy tool assumes a quiescent source, an empty compatible
  target and operator control; it does not schedule downtime, take backups,
  coordinate workers, prove target runtime backend selection, or provide
  automatic rollback after cutover.
- Still open: PostgreSQL RLS / per-tenant databases, connection pooling,
  backup/restore drills, a real store-data copy and reconciliation rehearsal,
  explicit database selection evidence, cutover/rollback runbook, and operator
  acceptance. Supplier lead-time confirmation remains 0; forecast certification,
  POS-owned approval/draft/purchase/receipt, recommendation execution and M4
  effect closure remain unapproved or unverified.
- No supplier edit, lead-time confirmation, forecast certification, model
  promotion, POS draft/purchase/receipt, operator acceptance or business write
  occurred. All stores remain `forecast=ADVISORY` and
  `replenishment=SHADOW/BLOCKED`.
