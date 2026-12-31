# 2026-12-31 — POS read-only preview of approved replenishment handoffs

- Date / environment: 2026-12-31 Asia/Shanghai; Windows local workspace. POS backend targeted tests on Temurin 21 with Maven; no application build was run locally and no POS UI change was made in this slice.
- POS source: `29bec20ab01dfa1d9a248bd0355fab4bd2d66882` (`feat(retail): preview approved replenishment handoffs`), repository `aishawn/aistore_pos`, branch `main`.
- AI-services source / contract: no AI code changed. POS consumes the existing `replenishment_draft_handoff_v1` contract and unchanged deployment `c9c4b39d5d39c332f9e0d21999e19991aa5e5071`; the read-only handoff contract was introduced earlier in AI commit `c378acc95992f13fe6b08b29ee400be2785485b2`.
- Pre-existing unrelated dirty/untracked files were left untouched; only the scoped POS files were committed.

## Implemented

- `RetailShadowClient.replenishmentHandoff(serviceToken, tenant, storeId, recommendationId)` calls `GET /v1/retail/recommendations/{recommendationId}/replenishment-handoff` with the AI service token and existing tenant/store headers. It uses the same timeout/response handling as the other retail-platform reads.
- `RetailReplenishmentHandoffDtos` defines read-only `Preview` and `Line` records plus states `READY`, `DISABLED`, `UNAVAILABLE`, `APPROVAL_REQUIRED`, `NOT_EXECUTABLE`, `NO_DRAFTABLE_LINES`, `NOT_FOUND` and warnings `POS_MAPPING_UNAVAILABLE`, `UNMAPPED_PRODUCT_LINES`, `UNMAPPED_SUPPLIER_LINES`. A line carries platform SKU/supplier, resolved native POS product/supplier ids and names, suggested units, unit/order cost, purchase unit/conversion, lead-time source/confirmation, forecast model, quality/risk/policy/issues, and `resolved`.
- `RetailShadowMapper.mapHandoff(...)` accepts only schema `replenishment_draft_handoff_v1`, matching tenant/store, `readiness_mode=EXECUTABLE`, `execution_owner=pos-api`, `requires_pos_approval=true`, `transmitted=false`, consistent `line_count`, and positive SKU/unit pairs. Unexpected or malformed payloads become a controlled unavailable response rather than being passed through.
- `RetailShadowService.handoffPreview(...)` checks that AI retail is enabled for the vendor, the service token is configured, and a recommendation id is supplied; fetches the read-only handoff; maps upstream failures to explicit preview states (`404`/`NOT_FOUND`, `APPROVAL_REQUIRED`, non-executable `409`, no draft-eligible lines `409`, otherwise unavailable); then resolves platform identifiers to tenant/outlet-scoped POS product and supplier ids through the existing `posLookup`. Missing mapping degrades to null native ids with warnings instead of inventing ids. It never approves a recommendation, creates a draft, or writes stock/purchasing data.
- `RetailShadowController` adds `GET /api/ai/retail/replenishment/handoff/{recommendationId}` with `AdminAccess.requireAdmin()` and `stock.replenishment` permission; vendor and current outlet come from `TenantContext`. The existing `POST /replenishment/drafts` remains a `409` benchmark-only block; there is no new write path or UI.
- Does not change AI policy/forecast/model/gate behavior, quantities, recommendation state, purchase orders, stock, supplier terms or approvals.

## Validation (local)

- Targeted `mvn -B "-Dtest=RetailShadowServiceTest,RetailShadowControllerAccessTest,RetailShadowMapperTest,RetailShadowClientTest" test` under `pos-api` → 33 tests, 0 failures, 0 errors, 0 skipped (Temurin 21).
- `git diff --check` passed; only unrelated Windows Git LF→CRLF notices. Full backend verification (`mvn -B clean verify`) was not run locally.
- New/updated tests cover: client path + Bearer/tenant/store headers; disabled service/unmapped vendor/missing token; READY payload mapping and POS id enrichment; unmapped lines warning; tenant/store mismatch rejection; `APPROVAL_REQUIRED`, shadow/not-executable and no-draftable-lines errors; 404/unavailable mapping; admin + `stock.replenishment` permission enforcement (non-admin refused) and controller delegation.
- This is fixture/service test coverage, not an authenticated live end-to-end handoff.

## Deployment and live checks

- Commit `29bec20ab01dfa1d9a248bd0355fab4bd2d66882` pushed to `origin/main` (`bdf1ac9b..29bec20a`) via the configured proxy.
- Dokploy `orithos` / `production` / POS Compose deployment reports `Done` for the exact commit title/hash; watcher ended with `targetDone=true`.
- `GET /api/public/version` on `skr.orithos.com.au`, `sca.orithos.com.au` and `demo.orithos.com.au` returned HTTP 200 with both frontend and backend commit `29bec20ab01dfa1d9a248bd0355fab4bd2d66882` (`builtAt` 2026-12-31T11:45:24Z, frontend `.322Z`). `GET https://ai.orithos.com.au/healthz` returned HTTP 200 `{"status":"UP","service":"ai-gateway"}`.
- Unauthenticated `GET /api/ai/retail/replenishment/handoff/probe-not-found` on all three stores returned HTTP 401 as expected for the protected API surface; this only confirms that the endpoint is protected, not that an authenticated preview succeeded.
- No authenticated live preview was run: without an approved recommendation and an `EXECUTABLE` store the real contract cannot reach `READY`, and this slice made no approval, draft or data write. Existing live SKR/SCA/Demo readiness remains `forecast=ADVISORY`, `replenishment=SHADOW/BLOCKED`, so all three currently return `NOT_EXECUTABLE`/approval or unavailable states for the preview in production.
- No supplier edit, lead-time confirmation, forecast certification, POS approval/draft/purchase order/receipt, stock change, operator acceptance, model promotion or business write was performed.

## Limits / next

- POS now has a read-only, permission-gated preview that consumes an approved AI handoff and resolves native ids; it does not implement an approval workflow or native draft/PO creation. The explicit operator-approved write action remains a separate M3 slice and must go through POS's native replenishment workflow with audit/idempotency.
- `READY` live behavior, native-id mapping against real approved rows, and operational UX are not yet exercised online. No UI exists for the preview yet.
- The AI-side gate remains `SHADOW/BLOCKED` with unconfirmed lead times; no model, quantity, policy or gate was changed by this POS slice.
