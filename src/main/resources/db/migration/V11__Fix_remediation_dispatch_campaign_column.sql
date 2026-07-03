-- =============================================================================
-- V11: Align arms_remediation_dispatches with the RemediationDispatch entity
-- =============================================================================
-- The RemediationDispatch entity was changed to carry campaign_id (UUID), but
-- the table still had campaign_run_id (NOT NULL, FK). JPA inserts omit
-- campaign_run_id and target campaign_id, so decision dispatch (§5) failed with
-- "column campaign_id ... does not exist".
--
-- Fix: add campaign_id, backfill from the run's campaign where possible, drop
-- the NOT NULL on the now-unused campaign_run_id so legacy inserts don't break.
-- =============================================================================

ALTER TABLE arms_remediation_dispatches
    ADD COLUMN IF NOT EXISTS campaign_id UUID;

-- Backfill campaign_id from the campaign run (for any pre-existing rows).
UPDATE arms_remediation_dispatches rd
    SET campaign_id = cr.campaign_id
    FROM arms_campaign_runs cr
    WHERE rd.campaign_run_id = cr.id
      AND rd.campaign_id IS NULL;

-- campaign_run_id is no longer mapped by the entity; make it optional so JPA
-- inserts (which don't set it) succeed.
ALTER TABLE arms_remediation_dispatches
    ALTER COLUMN campaign_run_id DROP NOT NULL;

CREATE INDEX IF NOT EXISTS idx_remediation_campaign
    ON arms_remediation_dispatches(campaign_id);
