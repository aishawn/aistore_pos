CREATE TABLE IF NOT EXISTS platform_operator (
    user_id BIGINT PRIMARY KEY,
    role VARCHAR(16) NOT NULL CHECK (role IN ('OWNER', 'ADMIN', 'SUPPORT', 'AUDITOR')),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_platform_operator_active_role
    ON platform_operator (active, role);
