-- Add column to persist the handshake response for the admin review step.
-- Previously this was stored in a transient Java field that was lost on entity reload.

ALTER TABLE arms_connector_sarm_source
    ADD COLUMN pending_handshake_response JSONB DEFAULT NULL;
