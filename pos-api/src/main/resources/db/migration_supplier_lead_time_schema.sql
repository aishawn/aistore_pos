-- Supplier lead-time provenance schema.
-- Schema-only and idempotent: application startup must not fill or clear
-- supplier lead times. Existing DERIVED_PO_DUE_DATE values are retained and
-- stay visibly marked as estimates until a person confirms them.
ALTER TABLE supplier ADD COLUMN IF NOT EXISTS lead_time_source VARCHAR(32);
ALTER TABLE supplier ADD COLUMN IF NOT EXISTS lead_time_updated_at TIMESTAMP;
