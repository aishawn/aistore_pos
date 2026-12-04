-- Reverts db/backfill_sale_item_unit_cost.sql using the recorded originals.
UPDATE sale_item si
SET cost = n.original_cost
FROM sale_cost_normalization n
WHERE n.sale_item_id = si.id
  AND si.cost = n.normalized_cost;
