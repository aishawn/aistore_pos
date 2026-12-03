-- Reverts db/backfill_inventory_normalization.sql and stops the normalised state for any row that
-- still carries its original source quantity. Run only when the owner asks to restore raw values.

UPDATE product_inventory pi
SET quantity = pi.source_quantity,
    source_quantity = NULL,
    normalized_at = NULL
WHERE pi.normalized_at IS NOT NULL
  AND pi.source_quantity IS NOT NULL;

UPDATE inventory_normalization_audit
SET reverted_at = CURRENT_TIMESTAMP
WHERE reverted_at IS NULL;
