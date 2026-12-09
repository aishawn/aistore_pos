# Alcohol product facts: evidence and review staging

**Status:** implemented locally; no production database write performed.

## Data rule

Each fact is stored as a separate observation in `wine_fact_candidate`, keyed by outlet, product and fact name. The observation keeps the candidate value, source type/name/URL, capture date, collection method, market, vintage, lot and license basis. `review_status` starts at `pending`; recommendation and catalogue queries do not read this table.

`wine_fact_candidate_review` groups only observations for the same product, field, market, vintage and lot. It reports `conflicting` when those observations disagree and preserves every source row. Different markets, vintages or lots remain separate. No values are averaged or automatically copied to `product`, `product_wine_profile` or `wine_abv_evidence`.

| Fact class | Accepted evidence for staging | Rules |
|---|---|---|
| Identity: barcode, brand, product name, package size, producer | GS1, Open Food Facts, producer/importer, label, authorized source | Preserve dataset license or authorization basis. Open Food Facts supports identity matching only. |
| ABV, vintage, allergens, alcohol-free claim | Producer, importer, bottle label, authorized source | Inferred and retailer source types are rejected. Keep market/vintage/lot context. |
| Name-derived varietal, wine type, color, style | `inferred` only | No external URL; never describe the result as official. |

Vivino, Dan Murphy's and BWS domains are rejected explicitly. Other domains must appear in `scripts/wine-source-registry.csv`. Candidate validation checks the URL path and query against the registered robots disallow/allow rules, including the longer-allow exception rule; disallowed paths are rejected even for manually entered sources. Automated collection additionally requires an exact/subdomain registry match with `robots_status=allowed` or `path_allowed`, `terms_status=allowed`, and `automated_status=allowed`. A `manual_only` entry cannot authorize a crawler.

## Current source review and pilot

On 2026-12-10, the De Bortoli robots file allowed ordinary product paths, but opening the official Prosecco page returned an anti-automation challenge. Terms could not be confirmed. The registry therefore marks `shop.debortoli.com.au` as `manual_only`; there is no automated fetcher in this change.

Open Food Facts terms identify the database as ODbL and the product pages as data contributed by users without accuracy/completeness guarantees. Its current robots file disallows `/api`, `/cgi` and `/facets`, with more specific allow rules for `/cgi/product_image.pl` and `/cgi/opensearch.pl`; ordinary `/product/` pages are allowed. This workflow uses only manually reviewed product pages; no API or crawler is approved. A licensed dump or any automated endpoint requires separate robots, terms and license review.

The previous local ABV evidence CSV was reprocessed offline for outlet 87. It produced **2 pending De Bortoli ABV candidates** (product IDs 793 and 1914) and rejected **20 rows** from unregistered or excluded sources. Those ABV candidates are sourced from historical 2026-12-09 evidence, not a fresh page extraction. Separately, a 2026-12-10 manual OFF product-page review confirmed identity candidates for barcode `9300752220949` (product 793, matching 750 mL) and barcode `9300752221045` (product 1914, page lacks package size, so only the barcode itself is matched). The other two barcodes recorded on product 1914 were absent from OFF. No ABV was read or staged from OFF. Candidate SQL is local and ignored by Git at `.local/wine-backfill/off-identity-review.sql`; it has not been applied to any database.

A read-only production audit on 2026-12-10 found zero `product.abv` values in the active catalog, but **5 `product_wine_profile.abv` values in each outlet** (SKR IDs 523, 565, 793, 1914, 2259; Demo IDs 11693, 11735, 11963, 12968, 13252). Their historical evidence includes BWS and Dan Murphy's rows. A rollback-safe review SQL file at `.local/wine-backfill/clear-legacy-abv-review.sql` lists only those ten serving values; it has not been executed. The historical evidence rows are retained.

## Use

Create a CSV with `outlet_id,product_id,fact_key,value,source_type,source_name,source_url,captured_at,market,vintage,lot,license_basis,evidence_note`, then generate SQL for review:

```powershell
python scripts/wine_fact_candidates.py evidence.csv `
  --source-registry scripts/wine-source-registry.csv `
  --collection-mode manual `
  --sql .local/wine-fact-candidates/review.sql
```

For an existing ABV CSV, use the compatibility wrapper:

```powershell
python scripts/wine-abv-verify.py evidence.csv `
  --outlet 87 `
  --source-registry scripts/wine-source-registry.csv `
  --collection-mode manual `
  --sql .local/wine-fact-candidates/abv-review.sql
```

Both commands are offline: they read CSV, validate its source registry entries and emit insert-only SQL for `wine_fact_candidate`. They do not fetch pages or connect to a database. Rejected input rows are reported; inspect them before treating a partial output as complete.

## Migration and boundary

The idempotent schema creates the candidate table and conflict view. `AiSommelierSchemaMigrator` applies it when either object is absent. The change does not add a product writeback path or an approval endpoint. A future approval workflow must require an identified reviewer and must explicitly update the relevant production field only after checking that candidate is not conflicting and its market/vintage/lot matches the stocked product.

The 2026-12-09 ABV backfill report is retained as a historical record. It documents five values previously written from source pairs that included excluded retail sources. This implementation does not clear or rewrite those existing live values; that requires a separate, explicit data correction after read-only production verification.
