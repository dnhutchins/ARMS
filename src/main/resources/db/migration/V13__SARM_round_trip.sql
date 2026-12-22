-- =============================================================================
-- V13: Close the SARM v0.3 attestation round-trip
-- =============================================================================

-- 1. Certifier identity. Source Systems name certifiers with their own opaque ids
--    (§3.1.1), e.g. "user:dhutchins", which need not equal the ARMS login. Record the
--    mapping explicitly; ARMS must not derive one from the other.
ALTER TABLE arms_users ADD COLUMN IF NOT EXISTS sarm_identifier VARCHAR(255);
CREATE UNIQUE INDEX IF NOT EXISTS uq_users_sarm_identifier
    ON arms_users(sarm_identifier)
    WHERE sarm_identifier IS NOT NULL AND deleted_at IS NULL;

-- 2. A ScopeItem id is unique within its Source System only (§3.3), and one source can
--    feed several campaigns. A global unique index let one campaign capture another's items.
DROP INDEX IF EXISTS idx_scope_items_source;
CREATE UNIQUE INDEX IF NOT EXISTS uq_scope_items_campaign_source
    ON arms_scope_items(campaign_id, source_id)
    WHERE deleted_at IS NULL AND source_id IS NOT NULL;

-- 3. The Source System owns the decision vocabulary (§3.3.1): no invented defaults.
ALTER TABLE arms_scope_items ALTER COLUMN decision_options SET DEFAULT '[]'::jsonb;
ALTER TABLE arms_decisions ALTER COLUMN decision TYPE VARCHAR(255);

-- 4. Tie each decision to the run it was made in, so every cycle has its own evidence.
ALTER TABLE arms_decisions
    ADD COLUMN IF NOT EXISTS campaign_run_id UUID REFERENCES arms_campaign_runs(id);
CREATE INDEX IF NOT EXISTS idx_decisions_campaign_run ON arms_decisions(campaign_run_id);

-- 5. Correlate asynchronous completions by connector plus Decision id / ScopeItem id (§5.4).
ALTER TABLE arms_remediation_dispatches
    ADD COLUMN IF NOT EXISTS connector_id UUID REFERENCES arms_connectors(id),
    ADD COLUMN IF NOT EXISTS source_scope_item_id VARCHAR(255),
    ADD COLUMN IF NOT EXISTS wire_decision_id VARCHAR(255);

UPDATE arms_remediation_dispatches rd
    SET source_scope_item_id = si.source_id,
        connector_id = c.sarm_source_connector_id
    FROM arms_scope_items si
    JOIN arms_campaigns c ON c.id = si.campaign_id
    WHERE rd.scope_item_id = si.id
      AND rd.source_scope_item_id IS NULL;

CREATE INDEX IF NOT EXISTS idx_remediation_correlation
    ON arms_remediation_dispatches(connector_id, source_scope_item_id, status);

-- 6. Return channel (§4.7). ARMS issues each Source System its own event token and keeps
--    only the SHA-256 hash.
ALTER TABLE arms_connector_sarm_source ADD COLUMN IF NOT EXISTS event_token_hash VARCHAR(64);
CREATE UNIQUE INDEX IF NOT EXISTS uq_sarm_source_event_token
    ON arms_connector_sarm_source(event_token_hash)
    WHERE event_token_hash IS NOT NULL;

-- 7. Event ids are unique per emitting Source System, not globally (§7.1, §7.3).
ALTER TABLE arms_sarm_events
    ADD COLUMN IF NOT EXISTS connector_id UUID REFERENCES arms_connectors(id);
DROP INDEX IF EXISTS idx_sarm_events_event_id;
CREATE UNIQUE INDEX IF NOT EXISTS uq_sarm_events_connector_event
    ON arms_sarm_events(connector_id, event_id);
CREATE INDEX IF NOT EXISTS idx_sarm_events_outcome ON arms_sarm_events(outcome);

-- 8. CommunicationLog maps campaign_id, but the table only had campaign_run_id NOT NULL
--    (the defect V11 fixed for remediation dispatches).
ALTER TABLE arms_communication_logs ADD COLUMN IF NOT EXISTS campaign_id UUID;
UPDATE arms_communication_logs cl
    SET campaign_id = cr.campaign_id
    FROM arms_campaign_runs cr
    WHERE cl.campaign_run_id = cr.id AND cl.campaign_id IS NULL;
ALTER TABLE arms_communication_logs ALTER COLUMN campaign_run_id DROP NOT NULL;
CREATE INDEX IF NOT EXISTS idx_comm_logs_campaign ON arms_communication_logs(campaign_id);

-- 9. Connector.status had no @Enumerated, so Hibernate wrote enum ordinals into this VARCHAR
--    (PostgreSQL casts them silently). Restore the names the column was designed to hold.
UPDATE arms_connectors
    SET status = CASE status WHEN '0' THEN 'ACTIVE' WHEN '1' THEN 'INACTIVE' WHEN '2' THEN 'ERROR' END
    WHERE status IN ('0', '1', '2');
