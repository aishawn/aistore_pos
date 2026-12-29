BEGIN;

-- Links one AI-only outlet to an isolated Shopfront crawler store. The
-- crawler keeps the encrypted sign-in; the POS never stores it again.
CREATE TABLE IF NOT EXISTS shopfront_ai_connection (
    source_id BIGINT PRIMARY KEY REFERENCES connector_source(id) ON DELETE CASCADE,
    vendor_id BIGINT NOT NULL,
    outlet_id BIGINT NOT NULL,
    crawler_store_key VARCHAR(64) NOT NULL UNIQUE,
    shopfront_vendor VARCHAR(128) NULL,
    pending_job_id BIGINT NULL,
    pending_kind VARCHAR(24) NULL,
    pending_run_id BIGINT NULL REFERENCES connector_run(id) ON DELETE SET NULL,
    pending_from_date DATE NULL,
    pending_to_date DATE NULL,
    initial_sales_done BOOLEAN NOT NULL DEFAULT FALSE,
    last_full_snapshot_at TIMESTAMP NULL,
    last_completed_at TIMESTAMP NULL,
    last_error_code VARCHAR(64) NULL,
    last_error_message VARCHAR(512) NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);
ALTER TABLE shopfront_ai_connection ADD COLUMN IF NOT EXISTS shopfront_vendor VARCHAR(128);
ALTER TABLE shopfront_ai_connection ADD COLUMN IF NOT EXISTS history_started_at TIMESTAMP NULL;
ALTER TABLE shopfront_ai_connection ADD COLUMN IF NOT EXISTS history_completed_at TIMESTAMP NULL;
ALTER TABLE shopfront_ai_connection ADD COLUMN IF NOT EXISTS history_cursor_date DATE NULL;
ALTER TABLE shopfront_ai_connection ADD COLUMN IF NOT EXISTS history_earliest_date DATE NULL;
ALTER TABLE shopfront_ai_connection ADD COLUMN IF NOT EXISTS initial_sales_completed_at TIMESTAMP NULL;
UPDATE shopfront_ai_connection
   SET initial_sales_completed_at = last_completed_at
 WHERE initial_sales_done = TRUE AND initial_sales_completed_at IS NULL;
CREATE UNIQUE INDEX IF NOT EXISTS uq_shopfront_ai_outlet
    ON shopfront_ai_connection (vendor_id, outlet_id);
CREATE INDEX IF NOT EXISTS ix_shopfront_ai_pending
    ON shopfront_ai_connection (pending_job_id)
    WHERE pending_job_id IS NOT NULL;

COMMIT;
