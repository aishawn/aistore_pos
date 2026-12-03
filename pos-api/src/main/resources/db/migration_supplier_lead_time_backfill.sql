-- Supplier lead time derived from received purchase orders.
-- Idempotent: only fills rows that have no configured lead time. A zero-day
-- median is treated as missing (same-day entries are not a usable lead time).
ALTER TABLE supplier ADD COLUMN IF NOT EXISTS lead_time_source VARCHAR(32);
ALTER TABLE supplier ADD COLUMN IF NOT EXISTS lead_time_updated_at TIMESTAMP;

UPDATE supplier
SET lead_time_days = NULL, lead_time_source = NULL, lead_time_updated_at = NULL
WHERE lead_time_source = 'DERIVED_PO_DUE_DATE' AND lead_time_days = 0;

WITH lead AS (
    SELECT op.outlet_id,
           op.supplier_id,
           percentile_cont(0.5) WITHIN GROUP (ORDER BY (po.due_date - po.order_date)) AS median_days
    FROM purchase_order po
    JOIN order_product op ON op.order_id = po.id
    WHERE po.status = 'RECEIVED'
      AND po.order_date IS NOT NULL
      AND po.due_date IS NOT NULL
      AND po.due_date > po.order_date
      AND po.due_date <= po.order_date + 60
    GROUP BY op.outlet_id, op.supplier_id
    HAVING COUNT(DISTINCT po.id) >= 3
)
UPDATE supplier s
SET lead_time_days = LEAST(60, GREATEST(0, ROUND(lead.median_days)::int)),
    lead_time_source = 'DERIVED_PO_DUE_DATE',
    lead_time_updated_at = CURRENT_TIMESTAMP
FROM lead
WHERE s.id = lead.supplier_id
  AND s.outlet_id = lead.outlet_id
  AND (s.lead_time_days IS NULL OR s.lead_time_days = 0);


