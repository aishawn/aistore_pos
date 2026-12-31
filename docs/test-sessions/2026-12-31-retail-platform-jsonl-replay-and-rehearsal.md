# 2026-12-31 — JSONL export replay and local SCA backup/restore/migration rehearsal

- Date / environment: 2026-12-31 Asia/Shanghai; Windows local workspace; local disposable PostgreSQL 18.7.0 on `127.0.0.1:55433`.
- AI-services source: `fdf7b40091c2ab3f6f79c4d971218f80ccc16cfa` (`origin/main`, deployed `ai-services`).
- POS code/source: no POS code change in this slice; POS documentation only. Existing unrelated POS worktree changes were left untouched.
- Rehearsal scope: local/ignored calibration artifacts only. Source was the read-only SCA PostgreSQL calibration export, loaded through the normal `orithos_export` connector into a local SQLite staging DB, then exercised through the existing backup, restore, migration and post-copy verification functions against disposable local PostgreSQL. No production/live volume, no live API persistence, and no POS business write.

## Code and local validation

1. `retail_platform/connectors/orithos_export.py`
   - `_dataset_path(name)` prefers `<name>.json`, falling back to `<name>.jsonl`; `test_connection()` and `_load()` use it.
   - JSONL is parsed line by line, skipping blank lines and retaining object rows. `.json` still wins if both exist.
   - Motivation: the PostgreSQL read-only calibration exporter streams large `inventory_history` as `.jsonl`; the connector previously required `.json` and could not replay that export directly.
2. `tests/retail_platform/test_orithos_export.py`: added JSONL inventory replay and `.json`-precedence tests. Focused export tests: **6 passed**.
3. Documentation: `retail_platform/README.md` and `retail_platform/DESIGN.md` describe the calibration/replay-only JSONL fallback and the existing `orithos_export` connector capabilities.
4. Validation commands and results:
   - `python -m pytest tests/retail_platform/test_orithos_export.py -q` → 6 passed.
   - With disposable PostgreSQL test URL `RETAIL_PLATFORM_TEST_POSTGRES_URL=postgresql://postgres@127.0.0.1:55433/postgres`, `python -m pytest tests eval/test_report_manifest.py -q` → **223 passed** (26.87s).
   - `python -m compileall -q retail_platform eval` and `git diff --check` passed.
5. Commit and deployment:
   - Commit `fdf7b40091c2ab3f6f79c4d971218f80ccc16cfa` (`feat(retail-platform): replay JSONL inventory history exports`) pushed `c9c4b39..fdf7b40` to `origin/main`.
   - Dokploy `orithos` / `production` / `ai-services` deployment `oX9WypUoAAh3H9NmXxdvC` reports Done for the exact commit title (record `commit=null`); `https://ai.orithos.com.au/healthz` returned HTTP 200 `{"status":"UP","service":"ai-gateway"}`.
   - No tenant runtime-SHA was verified; live deployed service remains SQLite-backed and read-only gates are unchanged (`forecast=ADVISORY`, `replenishment=SHADOW/BLOCKED`).

## Real SCA export and local sync evidence

- Ignored baseline export: `orithos-ai-services-v2/.local/retail-v2-baseline-20261231-sca-pg`.
- `OrithosExportConnector.test_connection()` on that export: **ok=true** in about 4.07s.
  - products 5,346; sales 93,636; sale_items 124,113; inventory_history 501,808; trading_closures 0.
  - `read_raw(Dataset.INVENTORY, limit=2)` returned two rows directly from `inventory_history.jsonl`.
- Local staging SQLite (ignored): `orithos-ai-services-v2/.local/rehearsal-sca-real.db`.
  - Sync used the normal local `RetailPlatform.sync` path with explicit datasets (the connector defaults to no datasets). No production/POS writes.
  - Rows: `inventory_snapshot` 501,808; `sales_daily` 97,239; `product` 5,346; `product_cost` 4,668; `price_point` 4,495; `supplier_terms` 2,113 (synced separately); `audit_event` 4; `connector` 1; `api_client` 0.
  - SQLite file: 176,730,112 bytes; total rows across tables: **615,677**; 26 tables; `user_version=1`.

## Backup → restore → migrate → verify rehearsal

- Disposable PostgreSQL 18.7.0 binaries at `C:\Users\ai_sh\.pg0\installation\18.7.0\bin`; cluster under Windows temp `orithos-pgtest-real`, port 55433, trust local connections; target DBs `rehearsal_sca` and `rehearsal_sca_restored`.
- Local ignored scripts: `orithos-ai-services-v2/.local/rehearsal_sca_sync.py` and `.local/rehearsal_sca_chain.py`.
- Sanitized report: `orithos-ai-services-v2/.local/rehearsal-sca-chain-report.json`.
- Chain on 615,677 rows / 26 tables / 176.7 MB SQLite (all statuses clean from the report):

| Step | Result | Evidence / elapsed |
|---|---|---|
| Backup source SQLite | `BACKUP_VERIFIED` | source/backup integrity `ok`; 26 tables; 615,677 rows; ~20.92s |
| Restore backup to a new path | `RESTORE_VERIFIED` | source/target integrity `ok`; 26 tables; 615,677 rows; ~20.78s |
| Migrate backup → disposable PostgreSQL | `COPIED_AND_VERIFIED` | `source_integrity_check=ok`; 26 tables; 615,677 rows; ~70.77s |
| Verify backup migration | `VERIFIED_MATCH` | 0 mismatches; 26 tables; 615,677 rows; ~21.88s |
| Migrate restored copy → second disposable PostgreSQL DB | `COPIED_AND_VERIFIED` | `source_integrity_check=ok`; 26 tables; 615,677 rows; ~54.25s |
| Verify restored-copy migration | `VERIFIED_MATCH` | 0 mismatches; 26 tables; 615,677 rows; ~19.84s |
| Total chain elapsed | `208.43s` | all per-table digest matches; backup/restored SQLite 176,730,112 bytes |

- PostgreSQL migration targets were initialized by `Repository(database_url=...)` and compared by `verify_sqlite_to_postgres`; both verification passes returned `VERIFIED_MATCH` with zero mismatches.

## Limits and next steps

- This is a **local real-data engineering rehearsal**, not a production cutover or rollback acceptance. It does not deploy PostgreSQL for live traffic, switch worker/API storage, exercise a live volume, prove RLS/tenant isolation under PostgreSQL, or verify tenant runtime-SHA.
- The source was an ignored read-only export, not a live POS write or live AI DB; staging and PostgreSQL instances were disposable/local, and no POS approval, draft, purchase order, receipt, stock or supplier edit occurred.
- AI forecast/readiness gates remain unchanged: `forecast=ADVISORY`, `replenishment=SHADOW/BLOCKED` (lead-time coverage blocker); no model promotion, operator acceptance, or business-write approval is implied.
- Production PostgreSQL cutover still needs approved environment provisioning, stopped-writer/maintenance plan, env/driver verification, production backup/restore rehearsal, rollback criteria, tenant isolation/RLS and acceptance evidence. The rehearsal closes only the local "real exported SCA data can traverse the existing backup/restore/migration/verify chain with clean digest matches" engineering gap.
