BEGIN;
SELECT pg_advisory_xact_lock(731245, 21806);

-- Link a price-review interaction to the exact server-computed suggestion that
-- was shown. Older clients omit these nullable fields and keep working.
ALTER TABLE price_suggestion_interaction ADD COLUMN IF NOT EXISTS suggestion_id VARCHAR(80) NULL;
ALTER TABLE price_suggestion_interaction ADD COLUMN IF NOT EXISTS engine_version VARCHAR(32) NULL;

COMMIT;
