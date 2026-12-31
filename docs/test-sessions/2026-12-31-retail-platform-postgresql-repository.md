# Test Session: 2026-12-31 retail-platform optional PostgreSQL repository backend

## Session metadata

| Field | Value |
|---|---|
| Session ID | `2026-12-31-retail-platform-postgresql-repository` |
| Started / timezone | 2026-12-31, Asia/Shanghai |
| Operator | coding agent |
| Repos / branches | `aishawn/aistore_pos` `main` (documentation only); `aishawn/orithos-ai-services` `main` (worktree `orithos-ai-services-v2`, detached at `0cadd72`) |
| Source SHAs | AI-services `0cadd7215a67be985e46de835891562755adaf63`; POS documentation commit recorded in `HANDOFF.md` |
| Environment | Local disposable PostgreSQL 17.11 on port 55432 with Python 3.11; Dokploy `orithos` / `production`; public `https://ai.orithos.com.au` |
| Scope | Add an optional PostgreSQL backend to the retail-platform repository while retaining SQLite as the default; no production cutover |
| Business writes | 0 |

## Why this session was run

The V2 retail platform still persisted its API and shadow-worker state in a
single SQLite file. The migration path calls for an optional PostgreSQL
backend with the same tenant/store-scoped API behavior, while keeping SQLite
for local/test use and avoiding an unreviewed production cutover. This slice
makes the storage backend selectable through
`RETAIL_PLATFORM_DATABASE_URL`, verifies repository behavior against a
disposable local PostgreSQL cluster, and documents the limits that remain.

## Code changes

- `retail_platform/store/repository.py`: `Repository` accepts an optional
  `database_url`; when set, it connects with `psycopg` and creates the schema.
  DDL uses the PostgreSQL-compatible schema (`REAL` → `DOUBLE PRECISION`);
  the URL is not stored on the object. Status/lead provenance migrations use
  `information_schema.columns` and `schema_meta` on PostgreSQL, while existing
  SQLite behavior and `PRAGMA user_version` migrations are retained. A small
  `_LockedConnection` wrapper translates `?` placeholders and serializes
  shared-connection access; integrity failures map both `sqlite3` and
  PostgreSQL SQLSTATE class 23 errors. No new business logic or policy change.
- `retail_platform/api/app.py`: when no platform is injected, `create_app()`
  selects `Repository(database_url=...)` if `RETAIL_PLATFORM_DATABASE_URL` is
  non-empty, otherwise uses `RETAIL_PLATFORM_DB_PATH` as before.
- `docker-compose.yml` and `.env.example`: pass the optional
  `RETAIL_PLATFORM_DATABASE_URL` to `retail-platform`; empty keeps SQLite.
- `tests/retail_platform/test_repository_postgres.py`: PostgreSQL-only tests
  run when `RETAIL_PLATFORM_TEST_POSTGRES_URL` is set and create an isolated
  schema per run. They cover duplicate-tenant/store conflict and
  rolled-back connection reuse, product/price/sales/inventory/supplier-term
  round trips, latest-90-sales-day stats, promotion snapshot idempotency,
  recommendation/API-client/shadow-worker-run round trips, tenant isolation,
  reopen persistence, concurrent reads, API app env selection, and legacy
  negative-stock migration.
- `retail_platform/README.md` and `retail_platform/DESIGN.md` document the
  opt-in switch and explicitly state that row-level security, per-tenant
  databases, backup/restore drills, and SQLite-to-PostgreSQL data migration
  are not implemented; the deployed stack has not cut over.

## Local validation

- Disposable local PostgreSQL 17.11 cluster on `127.0.0.1:55432` with a
  task-specific test database. Command shape:
  `RETAIL_PLATFORM_TEST_POSTGRES_URL=postgresql://... python -m pytest tests/retail_platform/test_repository_postgres.py -q`
  → **5 passed** (2.45 s in the final focused run).
- With `RETAIL_PLATFORM_TEST_POSTGRES_URL` set:
  `python -m pytest tests eval/test_report_manifest.py -q` → **198 passed**.
- Without the PostgreSQL test URL:
  `python -m pytest tests eval/test_report_manifest.py -q` → **193 passed,
  5 skipped**.
- `python -m compileall -q retail_platform tests` and `git diff --check`
  passed. No real store data was written; production PostgreSQL is neither
  configured nor migrated in this slice.

## Deployment and read-only online checks

- Pushed AI-services commit
  `0cadd7215a67be985e46de835891562755adaf63` to `origin/main` (via configured
  proxy; only `.local/` remains untracked in the worktree).
- Dokploy `orithos` / `production` / `ai-services`: deployment
  `QXJnM9rHK6tE2knIZS0NW` reports **done** for the exact commit title
  `feat(retail-platform): add optional PostgreSQL repository backend`. The
  deployment record's `commit` field is null; the title matches the pushed
  commit.
- `GET https://ai.orithos.com.au/healthz` → HTTP 200
  `{"status":"UP","service":"ai-gateway"}`.
- Deployment health proves the current container is up. The deployed stack
  still leaves `RETAIL_PLATFORM_DATABASE_URL` empty and uses SQLite at
  `RETAIL_PLATFORM_DB_PATH`; this slice did not configure a production
  PostgreSQL instance or migrate existing data. No authenticated
  tenant/worker runtime-check was added to confirm which backend a running
  container selected.

## Limits and next steps

- This is implementation plus local disposable-PostgreSQL validation and
  deployment health verification, not a production database cutover.
  Tenant/store isolation remains application-enforced; PostgreSQL RLS,
  per-tenant databases, connection pooling, backup/restore drills, and a
  SQLite-to-PostgreSQL migration/reconciliation routine remain open.
- No recommendation approval, POS draft/purchase/receipt, supplier lead-time
  confirmation, forecast certification, model promotion, operator acceptance
  or business write occurred. All stores remain `forecast=ADVISORY` and
  `replenishment=SHADOW/BLOCKED`.
- Next: plan a reviewable cutover with explicit database selection evidence,
  backed-up shadow-mode import parity checks and rollback; continue lead-time
  confirmation and POS-owned approval handoff work.
