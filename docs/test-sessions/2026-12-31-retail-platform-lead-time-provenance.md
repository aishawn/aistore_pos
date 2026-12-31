# Test Session: 2026-12-31 POS → AI supplier lead-time provenance

## Session metadata

| Field | Value |
|---|---|
| Session ID | `2026-12-31-retail-platform-lead-time-provenance` |
| Started / timezone | 2026-12-31, Asia/Shanghai |
| Operator | coding agent |
| Repos / branches | `aishawn/aistore_pos` `main`; `aishawn/orithos-ai-services` `main` (worktree `orithos-ai-services-v2`, detached) |
| Source SHAs | POS `a74880b961d0e7b9067ec914d5c8a2fb32f8033e`; AI-services `954bf6e4751a54687af83e23b7890b5e616db375` |
| Environment | Local fixture tests; Dokploy `orithos` / `production`; public `https://ai.orithos.com.au`; SKR/SCA/Demo public POS hosts |
| Scope | Preserve supplier lead-time days and provenance from the POS native-data export through the AI `orithos_export` connector |
| Business writes | 0 |

## Why this session was run

The V2 readiness gate correctly refuses `EXECUTABLE` replenishment while
confirmed supplier lead-time coverage is zero. Live readiness and the
lead-time confirmation backlog showed that the POS export exposed supplier
MOQ/case/order data but not `lead_time_days` or `lead_time_source`, so the AI
connector could not distinguish a confirmed human lead time from a derived
legacy number. This slice carries the existing POS provenance fields across
the read-only boundary without confirming, editing or inventing any lead time.

## Code changes

- POS `pos-api/src/main/java/com/orithos/modules/integration/ShopfrontIntegrationController.java`
  adds `'lead_time_days', sup.lead_time_days` and
  `'lead_time_source', sup.lead_time_source` to each product's nested
  `suppliers` JSON object in the native-data product export. The fields come
  from the same outlet-scoped supplier join (`supplier sup`) already used for
  MOQ/case/order data. Existing JSON consumers remain compatible.
- POS `ShopfrontIntegrationControllerTest` asserts both SQL fragments.
- AI-services `retail_platform/connectors/orithos_export.py` maps the two
  optional supplier fields into raw supplier-term rows. A present source is
  preserved (for example `MANUAL`, `MANUAL_CONFIRMED`,
  `DERIVED_PO_DUE_DATE`); a legacy row without the source still uses the
  previous positive-day derivation, while explicit `UNKNOWN`/null supply does
  not fall back to a default or PO-derived value. This only changes raw
  ingestion: canonical policy/readiness still accept only positive lead days
  with source `MANUAL` or `MANUAL_CONFIRMED` as confirmed.
- AI `tests/retail_platform/test_orithos_export.py` covers POS master
  `MANUAL` taking precedence over a PO-derived sample and explicit
  unknown/null remaining non-confirmed; `retail_platform/README.md` and
  `retail_platform/DESIGN.md` were updated in the AI repository.

## Local validation

- POS targeted Maven test (Temurin 21):
  `mvn -q -Dtest=ShopfrontIntegrationControllerTest test` →
  `Tests run: 95, Failures: 0, Errors: 0, Skipped: 0` (4.0 s), see
  `pos-api/target/surefire-reports/com.orithos.modules.integration.ShopfrontIntegrationControllerTest.txt`.
- AI focused:
  `python -m pytest tests/retail_platform/test_orithos_export.py tests/retail_platform/test_mapping.py -q`
  → 10 passed. The connector test validates manual/derived/unknown source
  preservation and no fallback for explicit unknown.
- AI full offline:
  `python -m pytest tests eval/test_report_manifest.py -q` → 193 passed.
- `python -m compileall -q retail_platform tests` and `git diff --check`
  passed for the AI changes; POS `git diff --check` passed. Local checks use
  fixtures/mock JDBC, not a production database.

## Deployment and read-only online checks

- Dokploy `orithos` / `production` / `ai-services`:
  - AI deployment `7l6lqa_Q_zkIMGg9BhCIA` is `done` for the exact commit
    title “feat(retail-platform): preserve POS supplier lead-time provenance”
    (deployment record `commit` is null; title maps to `954bf6e`).
  - POS deployment for `a74880b9` is `done`; `/api/public/version` on
    `demo.orithos.com.au`, `skr.orithos.com.au` and `sca.orithos.com.au`
    reports frontend/backend commit `a74880b961d0e7b9067ec914d5c8a2fb32f8033e`,
    built `2026-12-31T08:45:46Z`.
  - Public `https://ai.orithos.com.au/healthz` → HTTP 200
    `{"status":"UP","service":"ai-gateway"}`.
- Read-only POS native-data checks used the ignored
  `SHOPFRONT_INTEGRATION_TOKEN` from `orithopos-master/.env` and never printed
  it. `GET /api/integrations/shopfront/native-data?type=products&page=N&size=500`
  returned the export fields; `suppliers` is a JSON string and was parsed
  before counting.
  - **SKR** pages 1–3: 1,500 product rows, 1,607 supplier associations, all
    1,607 have both keys; 860 `DERIVED_PO_DUE_DATE` with positive days, 747
    null/null, zero `MANUAL`/`MANUAL_CONFIRMED`. Example rows include
    `lead_time_days=29, lead_time_source=DERIVED_PO_DUE_DATE`.
  - **SCA** pages 1–3: 1,500 product rows, 357 supplier associations, all 357
    have both keys; 8 `DERIVED_PO_DUE_DATE`, 349 null/null, zero
    `MANUAL`/`MANUAL_CONFIRMED`.
  - This proves the POS export now emits provenance and that the boundary is
    no longer dropping it. It does not confirm any supplier lead time:
    confirmed coverage remains zero.
  - Sanitized summary stored ignored at
    `orithopos-master/.local/provenance-live-20261231.json`.

## AI ingestion boundary

- After the POS deploy, the AI gateway was redeployed (manual deployment
  `FED2KziVr7ZTIUPwP4iyx` `done`) but no new worker cycle had run yet: the
  newest persisted SKR run was still `swr_1b836270fb8c` and SCA
  `swr_d900736f574b`, both generated before POS `a74880b9` was live. The
  lead-time backlog still showed raw sources `DERIVED`/`UNKNOWN`, not the new
  explicit `DERIVED_PO_DUE_DATE`, because it reflects the existing ingested
  terms. Daily workers run at 23:55 Australia/Melbourne; the first
  post-change ingestion cycle remains to be observed. AI connector behavior
  is proven by the local fixture tests, not yet by a live post-deploy worker
  report.
- Evidence directory for AI live checks: ignored
  `orithos-ai-services-v2/.local/` (existing worker-run and lead-time backlog
  JSON); this session did not create a new live cross-boundary report.

## Limits and next steps

- No supplier master edit, lead-time confirmation, forecast certification,
  POS purchase draft/order/receipt, operator acceptance, model promotion or
  business write was performed. All stores remain `forecast=ADVISORY`,
  `replenishment=SHADOW/BLOCKED` (`lead_time_coverage`).
- Next: observe the next worker cycle for explicit POS provenance in AI
  terms, verify readiness remains correctly blocked until a human confirms
  lead times, and have procurement/supplier owners confirm real lead times in
  POS. Do not convert `DERIVED_PO_DUE_DATE` into `MANUAL`.
