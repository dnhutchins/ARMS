-- Remove campaign status column — status is managed at the CampaignRun level, not Campaign level.

DROP INDEX IF EXISTS idx_campaigns_status;
ALTER TABLE arms_campaigns DROP COLUMN IF EXISTS status;
