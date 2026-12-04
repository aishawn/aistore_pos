-- One-off: Shopfront sends a line cost (unit cost x quantity) while sale_item.cost is a unit cost
-- everywhere else (native checkout, reports). Normalise the imported history and keep the original
-- value so the change is auditable and reversible.

CREATE TABLE IF NOT EXISTS sale_cost_normalization (
    sale_item_id BIGINT PRIMARY KEY,
    sale_id BIGINT NOT NULL,
    outlet_id BIGINT NOT NULL,
    quantity DECIMAL(14,4) NOT NULL,
    original_cost DECIMAL(14,4) NOT NULL,
    normalized_cost DECIMAL(14,4) NOT NULL,
    normalized_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

INSERT INTO sale_cost_normalization (sale_item_id, sale_id, outlet_id, quantity, original_cost, normalized_cost)
SELECT si.id, si.sale_id, si.outlet_id, si.quantity, si.cost, ROUND(si.cost / si.quantity, 4)
FROM sale_item si
JOIN sale s ON s.id = si.sale_id
WHERE s.source_system = 'shopfront'
  AND si.quantity > 0
  AND si.cost IS NOT NULL
  AND si.cost > 0
ON CONFLICT (sale_item_id) DO NOTHING;

UPDATE sale_item si
SET cost = n.normalized_cost
FROM sale_cost_normalization n
WHERE n.sale_item_id = si.id
  AND si.cost = n.original_cost
  AND si.cost <> n.normalized_cost;
