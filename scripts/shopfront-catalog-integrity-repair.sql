-- Idempotent Shopfront catalogue integrity repair for Orithos POS.
--
-- 1. Unconfirmed, mapped Shopfront products in outlets that already have a
--    confirmed catalogue are historical placeholders, not sellable catalogue
--    rows. Normalize them to NOT_ACTIVE and stop inventory tracking so they
--    cannot reappear in Sell, stock, reports, replenishment or AI queries.
-- 2. Produce coverage for the confirmed-catalogue predicates. CREATE INDEX
--    CONCURRENTLY runs outside a transaction and is safe to repeat.
--
-- Run against the live POS database with a bounded statement/lock timeout:
--   psql "$POSTGRESQL_URL" -v ON_ERROR_STOP=1 -f scripts/shopfront-catalog-integrity-repair.sql
-- The script intentionally does not delete products, mappings, sales or stock
-- history, and does not touch outlets without a confirmed Shopfront catalogue.

\set ON_ERROR_STOP on
SET statement_timeout = '120s';
SET lock_timeout = '5s';

BEGIN;

UPDATE product p
SET status = 'NOT_ACTIVE',
    track_inventory = 0
WHERE p.deleted_at IS NULL
  AND p.shopfront_catalog_confirmed IS DISTINCT FROM TRUE
  AND (UPPER(COALESCE(p.status, '')) <> 'NOT_ACTIVE'
       OR COALESCE(p.track_inventory, 0) <> 0)
  AND EXISTS (
      SELECT 1
      FROM shopfront_product_mapping m
      WHERE m.pos_product_id = p.id
        AND m.status = 'MAPPED'
  )
  AND EXISTS (
      SELECT 1
      FROM product current_catalogue
      WHERE current_catalogue.outlet_id = p.outlet_id
        AND current_catalogue.deleted_at IS NULL
        AND current_catalogue.shopfront_catalog_confirmed IS TRUE
  );

COMMIT;

-- Index maintenance is intentionally unbounded on lock waits so an interrupted
-- CREATE INDEX CONCURRENTLY cannot leave an invalid index behind. Run these
-- statements one at a time (e.g. psql -f) and verify indisvalid afterwards.
SET lock_timeout = 0;
SET statement_timeout = 0;

CREATE INDEX CONCURRENTLY IF NOT EXISTS idx_product_outlet_catalogue_confirmed
    ON product (outlet_id, deleted_at, shopfront_catalog_confirmed);

CREATE INDEX CONCURRENTLY IF NOT EXISTS idx_shopfront_product_mapping_pos_product
    ON shopfront_product_mapping (pos_product_id);
