-- One-off backfill of the trusted cost ledger from received purchase history.
-- Idempotent: observations are unique per (source_type, source_line_id) and the derived
-- product_cost row is recomputed from the observation window.
--
-- Why the divide: order lines are recorded in order units (a case), so ordered_cost is a case
-- price while inventory is counted in base units.
-- Shopfront-imported orders are excluded here: Shopfront sends receivedQuantity already in
-- inventory units. They are rebuilt by backfill_shopfront_purchase_cost.sql and kept current
-- by the native purchase-order importer.

INSERT INTO product_cost_observation
    (vendor_id, outlet_id, product_id, source_type, source_id, source_line_id, observed_at,
     case_cost, case_quantity, fees, freight, rebate, units, unit_cost, landed_unit_cost, cost_basis)
SELECT ou.vendor_id,
       o.outlet_id,
       op.product_id,
       'PURCHASE_HISTORY',
       o.id,
       op.id,
       COALESCE(o.received_at, o.order_date::timestamp),
       op.ordered_cost,
       op.case_quantity,
       COALESCE(op.fees, 0),
       COALESCE(op.freight, 0),
       COALESCE(op.rebate, 0),
       op.received_quantity * op.case_quantity,
       op.ordered_cost / op.case_quantity,
       (op.ordered_cost + COALESCE(op.fees, 0) + COALESCE(op.freight, 0) - COALESCE(op.rebate, 0)) / op.case_quantity,
       'AS_RECORDED'
FROM order_product op
JOIN purchase_order o ON o.id = op.order_id
JOIN outlet ou ON ou.id = o.outlet_id
WHERE o.status IN ('RECEIVED', 'PARTIALLY_RECEIVED')
  AND COALESCE(o.entered_as, '') <> 'SHOPFRONT'
  AND op.product_id IS NOT NULL
  AND op.case_quantity > 0
  AND op.ordered_cost > 0
  AND COALESCE(op.received_quantity, op.ordered_quantity) > 0
  AND COALESCE(o.received_at, o.order_date::timestamp) > (CURRENT_TIMESTAMP - INTERVAL '365 days')
  AND (op.ordered_cost + COALESCE(op.fees, 0) + COALESCE(op.freight, 0) - COALESCE(op.rebate, 0)) / op.case_quantity BETWEEN 0.0001 AND 100000
ON CONFLICT (source_type, source_line_id) DO NOTHING;

INSERT INTO product_cost
    (product_id, outlet_id, landed_cost, cost_source, cost_basis, observed_at, verified_at, sample_units)
SELECT product_id,
       outlet_id,
       SUM(landed_unit_cost * units) / NULLIF(SUM(units), 0),
       'PURCHASE_HISTORY',
       'AS_RECORDED',
       MAX(observed_at),
       MAX(observed_at),
       SUM(units)
FROM product_cost_observation
WHERE observed_at > (CURRENT_TIMESTAMP - INTERVAL '365 days')
GROUP BY product_id, outlet_id
HAVING SUM(units) > 0
ON CONFLICT (product_id, outlet_id) DO UPDATE SET
    landed_cost = EXCLUDED.landed_cost,
    cost_source = EXCLUDED.cost_source,
    cost_basis = EXCLUDED.cost_basis,
    observed_at = EXCLUDED.observed_at,
    verified_at = EXCLUDED.verified_at,
    sample_units = EXCLUDED.sample_units;
