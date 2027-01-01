-- Server-side audit for human-approved AI (retail platform V2) replenishment
-- handoff drafts. POS remains the owner of the purchase order draft; this
-- records which platform recommendation, preview checksum and supplier the
-- operator approved, and which OPEN draft order was created.
ALTER TABLE ai_replenishment_approval
  ADD COLUMN IF NOT EXISTS origin VARCHAR(16) NOT NULL DEFAULT 'POS_V1';
ALTER TABLE ai_replenishment_approval
  ADD COLUMN IF NOT EXISTS recommendation_id VARCHAR(128) NULL;
ALTER TABLE ai_replenishment_approval
  ADD COLUMN IF NOT EXISTS handoff_sha256 VARCHAR(64) NULL;

-- One draft order per approved preview, recommendation and supplier. A changed
-- handoff (new checksum) is a new decision and requires a fresh review.
CREATE UNIQUE INDEX IF NOT EXISTS uk_ai_replenishment_approval_handoff
  ON ai_replenishment_approval (vendor_id, origin, recommendation_id, handoff_sha256, supplier_id)
  WHERE origin = 'AI_V2' AND recommendation_id IS NOT NULL AND handoff_sha256 IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_ai_replenishment_approval_recommendation
  ON ai_replenishment_approval (vendor_id, outlet_id, origin, recommendation_id);
