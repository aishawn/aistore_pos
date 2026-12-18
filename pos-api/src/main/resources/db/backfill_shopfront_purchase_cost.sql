-- Rebuild Shopfront purchase-history cost observations using Shopfront's unit semantics.
--
-- Shopfront reports receivedQuantity in inventory units and orderedCost per order unit
-- (case). Earlier backfills multiplied receivedQuantity by caseQuantity, inflating
-- sample_units and distorting the weighted average for products bought in more than one
-- pack size. Direct (non-Shopfront) purchase history still records quantities in cases
-- and is left untouched.
-- Only observations inside the 365-day derivation window are rebuilt; older observations
-- remain as audit history and are excluded from current costs by the window itself.

DELETE FROM product_cost_observation obs
USING purchase_order o
WHERE obs.source_type = 'PURCHASE_HISTORY'
  AND obs.source_id = o.id
  AND o.entered_as = 'SHOPFRONT'
  AND obs.observed_at > (CURRENT_TIMESTAMP - INTERVAL '365 days');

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
       op.received_quantity,
       op.ordered_cost / op.case_quantity,
       (op.ordered_cost + COALESCE(op.fees, 0) + COALESCE(op.freight, 0) - COALESCE(op.rebate, 0)) / op.case_quantity,
       'AS_RECORDED'
FROM purchase_order o
JOIN outlet ou ON ou.id = o.outlet_id AND ou.deleted_at IS NULL
JOIN order_product op ON op.order_id = o.id AND op.outlet_id = o.outlet_id
WHERE o.type = 'ORDER'
  AND o.entered_as = 'SHOPFRONT'
  AND o.status IN ('RECEIVED', 'PARTIALLY_RECEIVED')
  AND op.product_id IS NOT NULL
  AND op.case_quantity > 0
  AND op.ordered_cost > 0
  AND op.received_quantity > 0
  AND COALESCE(o.received_at, o.order_date::timestamp) > (CURRENT_TIMESTAMP - INTERVAL '365 days')
  AND NOT EXISTS (SELECT 1 FROM purchase_receipt r WHERE r.order_id = o.id)
ON CONFLICT (source_type, source_line_id) DO NOTHING;

WITH computed AS (
    SELECT obs.outlet_id,
           obs.product_id,
           SUM(obs.landed_unit_cost * obs.units) / NULLIF(SUM(obs.units), 0) AS landed,
           SUM(obs.units) AS units,
           MAX(obs.observed_at) AS observed_at,
           MAX(obs.source_type) AS source_type
    FROM product_cost_observation obs
    WHERE obs.observed_at > (CURRENT_TIMESTAMP - INTERVAL '365 days')
    GROUP BY obs.outlet_id, obs.product_id
    HAVING SUM(obs.units) > 0
)
INSERT INTO product_cost
    (product_id, outlet_id, landed_cost, cost_source, cost_basis, observed_at, verified_at, sample_units)
SELECT product_id,
       outlet_id,
       landed,
       source_type,
       'AS_RECORDED',
       observed_at,
       observed_at,
       units
FROM computed
WHERE landed IS NOT NULL
ON CONFLICT (product_id, outlet_id) DO UPDATE SET
    landed_cost = EXCLUDED.landed_cost,
    cost_source = EXCLUDED.cost_source,
    cost_basis = EXCLUDED.cost_basis,
    observed_at = EXCLUDED.observed_at,
    verified_at = EXCLUDED.verified_at,
    sample_units = EXCLUDED.sample_units;

-- A row whose only observations expired or disappeared must not keep a stale verified
-- cost. Other product_cost fields (manual cost, average_cost, last_cost) are preserved.
UPDATE product_cost pc
SET landed_cost = NULL,
    cost_source = NULL,
    cost_basis = NULL,
    observed_at = NULL,
    verified_at = NULL,
    sample_units = NULL
WHERE pc.landed_cost IS NOT NULL
  AND NOT EXISTS (
      SELECT 1
      FROM product_cost_observation obs
      JOIN outlet ou ON ou.id = pc.outlet_id
      WHERE obs.vendor_id = ou.vendor_id
        AND obs.outlet_id = pc.outlet_id
        AND obs.product_id = pc.product_id
        AND obs.observed_at > (CURRENT_TIMESTAMP - INTERVAL '365 days')
  );
