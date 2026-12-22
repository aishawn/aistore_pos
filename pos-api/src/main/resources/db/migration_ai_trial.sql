BEGIN;
SELECT pg_advisory_xact_lock(731245, 21904);

-- Commercial entitlement for the AI-only funnel. Deliberately separate from
-- outlet.workspace_mode: trial expiry does not turn a store into a POS.
-- The trial clock starts at the first AI-ready state, with an overall deadline
-- from registration so a slow/blocks import cannot extend the trial forever.
CREATE TABLE IF NOT EXISTS outlet_ai_entitlement (
    outlet_id BIGINT PRIMARY KEY REFERENCES outlet(id) ON DELETE CASCADE,
    vendor_id BIGINT NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'NOT_STARTED',
    trial_started_at TIMESTAMP NULL,
    trial_ends_at TIMESTAMP NULL,
    trial_deadline_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_outlet_ai_entitlement_status
        CHECK (status IN ('NOT_STARTED', 'TRIAL', 'EXPIRED'))
);
CREATE INDEX IF NOT EXISTS ix_outlet_ai_entitlement_vendor
    ON outlet_ai_entitlement (vendor_id);

COMMIT;
