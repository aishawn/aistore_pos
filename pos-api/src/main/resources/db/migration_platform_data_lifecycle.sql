ALTER TABLE vendor ADD COLUMN IF NOT EXISTS account_kind VARCHAR(16) NOT NULL DEFAULT 'customer';
ALTER TABLE vendor ADD COLUMN IF NOT EXISTS account_kind_updated_at TIMESTAMPTZ;
ALTER TABLE vendor ADD COLUMN IF NOT EXISTS account_kind_updated_by BIGINT;

CREATE TABLE IF NOT EXISTS platform_data_operation (
    id BIGSERIAL PRIMARY KEY,
    tenant_id BIGINT NOT NULL,
    kind VARCHAR(32) NOT NULL,
    status VARCHAR(24) NOT NULL,
    requested_by BIGINT NOT NULL,
    requested_by_name TEXT,
    requested_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    reason TEXT NOT NULL,
    ticket_ref TEXT,
    approved_by BIGINT,
    approved_by_name TEXT,
    approved_at TIMESTAMPTZ,
    decision_note TEXT,
    started_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,
    summary_json TEXT,
    error_summary TEXT,
    CONSTRAINT platform_data_operation_kind
        CHECK (kind IN ('TEST_DATA_PURGE')),
    CONSTRAINT platform_data_operation_status
        CHECK (status IN ('PENDING_APPROVAL', 'APPROVED', 'RUNNING', 'SUCCEEDED', 'FAILED', 'REJECTED', 'CANCELLED'))
);

CREATE INDEX IF NOT EXISTS idx_platform_data_operation_tenant
    ON platform_data_operation (tenant_id, requested_at DESC);

CREATE INDEX IF NOT EXISTS idx_platform_data_operation_status
    ON platform_data_operation (status, requested_at);

CREATE UNIQUE INDEX IF NOT EXISTS uq_platform_data_operation_active
    ON platform_data_operation (tenant_id)
    WHERE status IN ('PENDING_APPROVAL', 'APPROVED', 'RUNNING');
