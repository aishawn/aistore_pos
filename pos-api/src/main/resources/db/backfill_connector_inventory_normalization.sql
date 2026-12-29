-- Normalize negative on-hand already imported through the Shopfront AI-only connector
-- (shopfront-sca). New imports clamp the stored quantity to zero and keep the raw value
-- in product_inventory.source_quantity / inventory_normalization_audit; this repairs rows
-- written before that guard existed. Scoped to products linked to a shopfront-sca source
-- for the same outlet, so register oversell negatives from other ledgers are untouched.
-- Idempotent: once quantity is normalized to zero the WHERE clause matches nothing.

WITH negative_connector_inventory AS (
    SELECT pi.product_id,
           pi.outlet_id,
           MAX(s.vendor_id) AS vendor_id,
           MIN(pi.quantity) AS source_quantity
      FROM product_inventory pi
      JOIN connector_product_link l ON l.product_id = pi.product_id
      JOIN connector_source s ON s.id = l.source_id
       AND s.adapter_key = 'shopfront-sca'
       AND s.outlet_id = pi.outlet_id
     WHERE pi.quantity < 0
     GROUP BY pi.product_id, pi.outlet_id
)
INSERT INTO inventory_normalization_audit
    (vendor_id, outlet_id, product_id, source_quantity, normalized_quantity,
     first_seen_at, last_seen_at)
SELECT vendor_id, outlet_id, product_id, source_quantity, 0,
       CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
  FROM negative_connector_inventory
ON CONFLICT (outlet_id, product_id) DO UPDATE SET
    source_quantity = EXCLUDED.source_quantity,
    last_seen_at = EXCLUDED.last_seen_at,
    sync_count = inventory_normalization_audit.sync_count + 1;

UPDATE product_inventory pi
   SET source_quantity = pi.quantity,
       quantity = 0,
       normalized_at = CURRENT_TIMESTAMP
 WHERE pi.quantity < 0
   AND EXISTS (
       SELECT 1
         FROM connector_product_link l
         JOIN connector_source s ON s.id = l.source_id
        WHERE l.product_id = pi.product_id
          AND s.outlet_id = pi.outlet_id
          AND s.adapter_key = 'shopfront-sca');
