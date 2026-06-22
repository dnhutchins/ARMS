-- Move run-level configuration from Campaign to CampaignRun.
-- Campaigns remain the template; CampaignRuns hold the actual execution config.

-- Add columns to arms_campaign_runs
ALTER TABLE arms_campaign_runs ADD COLUMN IF NOT EXISTS remediation_policy VARCHAR(50) DEFAULT 'NONE';
ALTER TABLE arms_campaign_runs ADD COLUMN IF NOT EXISTS start_date DATE;
ALTER TABLE arms_campaign_runs ADD COLUMN IF NOT EXISTS end_date DATE;
ALTER TABLE arms_campaign_runs ADD COLUMN IF NOT EXISTS email_template VARCHAR(500);
ALTER TABLE arms_campaign_runs ADD COLUMN IF NOT EXISTS certifier_strategy VARCHAR(50) NOT NULL DEFAULT 'owner';
ALTER TABLE arms_campaign_runs ADD COLUMN IF NOT EXISTS intercept_behavior VARCHAR(50) NOT NULL DEFAULT 'advisory';
ALTER TABLE arms_campaign_runs ADD COLUMN IF NOT EXISTS default_action VARCHAR(50) NOT NULL DEFAULT 'abstain';
ALTER TABLE arms_campaign_runs ADD COLUMN IF NOT EXISTS reminder_interval_days INTEGER DEFAULT 7;
ALTER TABLE arms_campaign_runs ADD COLUMN IF NOT EXISTS max_reminders INTEGER DEFAULT 3;
ALTER TABLE arms_campaign_runs ADD COLUMN IF NOT EXISTS auto_assign BOOLEAN DEFAULT false;
ALTER TABLE arms_campaign_runs ADD COLUMN IF NOT EXISTS include_subordinate_orgs BOOLEAN DEFAULT false;

-- Remove columns from arms_campaigns (campaigns no longer hold run-level config)
ALTER TABLE arms_campaigns DROP COLUMN IF EXISTS remediation_policy;
ALTER TABLE arms_campaigns DROP COLUMN IF EXISTS start_date;
ALTER TABLE arms_campaigns DROP COLUMN IF EXISTS end_date;
ALTER TABLE arms_campaigns DROP COLUMN IF EXISTS email_template;
ALTER TABLE arms_campaigns DROP COLUMN IF EXISTS certifier_strategy;
ALTER TABLE arms_campaigns DROP COLUMN IF EXISTS intercept_behavior;
ALTER TABLE arms_campaigns DROP COLUMN IF EXISTS default_action;
ALTER TABLE arms_campaigns DROP COLUMN IF EXISTS reminder_interval_days;
ALTER TABLE arms_campaigns DROP COLUMN IF EXISTS max_reminders;
ALTER TABLE arms_campaigns DROP COLUMN IF EXISTS auto_assign;
ALTER TABLE arms_campaigns DROP COLUMN IF EXISTS include_subordinate_orgs;
