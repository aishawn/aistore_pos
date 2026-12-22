BEGIN;
SELECT pg_advisory_xact_lock(731245, 21903);

-- Workspace mode is the ledger-authority and surface boundary, not a plan or
-- a role. Existing outlets keep their current full-POS behaviour.
ALTER TABLE outlet
    ADD COLUMN IF NOT EXISTS workspace_mode VARCHAR(16) NOT NULL DEFAULT 'POS_ENABLED';

-- Spring's script runner splits statements itself; keep this idempotent
-- without a dollar-quoted DO block (PostgreSQL rejects the split fragment).
ALTER TABLE outlet
    DROP CONSTRAINT IF EXISTS ck_outlet_workspace_mode;
ALTER TABLE outlet
    ADD CONSTRAINT ck_outlet_workspace_mode
    CHECK (workspace_mode IN ('AI_ONLY', 'POS_ENABLED'));

COMMIT;
