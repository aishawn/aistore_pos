BEGIN;
SELECT pg_advisory_xact_lock(731245, 21903);

-- Workspace mode is the ledger-authority and surface boundary, not a plan or
-- a role. Existing outlets keep their current full-POS behaviour.
ALTER TABLE outlet
    ADD COLUMN IF NOT EXISTS workspace_mode VARCHAR(16) NOT NULL DEFAULT 'POS_ENABLED';

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'ck_outlet_workspace_mode'
    ) THEN
        ALTER TABLE outlet
            ADD CONSTRAINT ck_outlet_workspace_mode
            CHECK (workspace_mode IN ('AI_ONLY', 'POS_ENABLED'));
    END IF;
END $$;

COMMIT;
