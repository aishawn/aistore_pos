BEGIN;
SELECT pg_advisory_xact_lock(731245, 21809);

-- An explicit per-store manual hold on automatic/AI price increases. A row
-- with locked = TRUE blocks suggestion raises; the audit fields record who
-- last changed the hold. Manual edits in the product ledger are not blocked.
CREATE TABLE IF NOT EXISTS product_price_lock (
    product_id BIGINT NOT NULL,
    outlet_id BIGINT NOT NULL,
    locked BOOLEAN NOT NULL DEFAULT TRUE,
    reason VARCHAR(500),
    locked_by BIGINT,
    locked_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    locked_until TIMESTAMPTZ,
    PRIMARY KEY (product_id, outlet_id)
);

COMMIT;
