CREATE TABLE IF NOT EXISTS api_access_token (
    id BIGSERIAL PRIMARY KEY,
    vendor_id BIGINT NOT NULL,
    outlet_id BIGINT NOT NULL,
    created_by BIGINT NOT NULL,
    name VARCHAR(120) NOT NULL,
    token_prefix VARCHAR(32) NOT NULL UNIQUE,
    token_hash VARCHAR(64) NOT NULL UNIQUE,
    scopes TEXT NOT NULL,
    expires_at TIMESTAMP NULL,
    revoked_at TIMESTAMP NULL,
    last_used_at TIMESTAMP NULL,
    rate_limit_per_minute INTEGER NULL,
    daily_quota INTEGER NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_api_access_token_vendor
    ON api_access_token(vendor_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_api_access_token_created_by
    ON api_access_token(created_by);

CREATE TABLE IF NOT EXISTS api_access_token_audit (
    id BIGSERIAL PRIMARY KEY,
    token_id BIGINT NULL,
    vendor_id BIGINT NULL,
    outlet_id BIGINT NULL,
    actor_user_id BIGINT NULL,
    action VARCHAR(40) NOT NULL,
    method VARCHAR(10) NULL,
    path VARCHAR(500) NULL,
    status_code INTEGER NULL,
    ip VARCHAR(80) NULL,
    correlation_id VARCHAR(64) NULL,
    duration_ms INTEGER NULL,
    detail VARCHAR(500) NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_api_access_token_audit_token
    ON api_access_token_audit(token_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_api_access_token_audit_vendor
    ON api_access_token_audit(vendor_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_api_access_token_audit_created
    ON api_access_token_audit(created_at);
