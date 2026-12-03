-- One-off backfill: move the negative on-hand currently stored in product_inventory into the
-- normalisation audit, and zero the stored quantity. Idempotent (source_quantity IS NULL guard).

INSERT INTO inventory_normalization_audit
    (vendor_id, outlet_id, product_id, source_quantity, normalized_quantity, first_seen_at, last_seen_at)
SELECT o.vendor_id, pi.outlet_id, pi.product_id, pi.quantity, 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
FROM product_inventory pi
JOIN outlet o ON o.id = pi.outlet_id
WHERE pi.quantity < 0
  AND pi.source_quantity IS NULL
ON CONFLICT (outlet_id, product_id) DO UPDATE SET
    source_quantity = EXCLUDED.source_quantity,
    last_seen_at = EXCLUDED.last_seen_at,
    sync_count = inventory_normalization_audit.sync_count + 1;

UPDATE product_inventory pi
SET source_quantity = pi.quantity,
    quantity = 0,
    normalized_at = CURRENT_TIMESTAMP
WHERE pi.quantity < 0
  AND pi.source_quantity IS NULL;
