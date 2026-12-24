BEGIN;
SELECT pg_advisory_xact_lock(731245, 21935);

-- How a newly-created POS store obtains starting data:
-- sample = bundled anonymous snapshot, import = empty then guided POS import,
-- empty = no starting data. Legacy dummy_data_requested remains for old clients.
ALTER TABLE vendor
    ADD COLUMN IF NOT EXISTS initial_data_mode VARCHAR(16) NOT NULL DEFAULT 'empty';

-- New self-serve POS stores get native checkout/purchasing immediately, without
-- editing the legacy fixed allowlist (which still protects the synced stores).
ALTER TABLE vendor
    ADD COLUMN IF NOT EXISTS native_pos_enabled BOOLEAN NOT NULL DEFAULT FALSE;

-- One sample baseline per tenant. The snapshot itself is a checked-in resource;
-- only seed lifecycle/status lives here. No credential or mapping table is used.
CREATE TABLE IF NOT EXISTS tenant_sample_seed (
    vendor_id BIGINT PRIMARY KEY,
    outlet_id BIGINT NOT NULL,
    status VARCHAR(16) NOT NULL,
    dataset_key VARCHAR(64) NOT NULL,
    dataset_version VARCHAR(80) NOT NULL,
    source_store_key VARCHAR(32) NOT NULL,
    seeded_at TIMESTAMP NULL,
    seeded_by BIGINT NULL,
    stats_json TEXT NULL,
    last_error TEXT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_tenant_sample_seed_status CHECK (status IN ('QUEUED', 'RUNNING', 'SEEDED', 'FAILED'))
);

CREATE INDEX IF NOT EXISTS ix_tenant_sample_seed_outlet
    ON tenant_sample_seed (outlet_id);

COMMIT;
