-- =============================================================================
-- V10: SARM inbound event log (§7 Event / Webhook Schema)
-- =============================================================================
-- Stores inbound SARM events (SS -> AE). The Source-System-supplied event_id
-- carries a UNIQUE constraint so it serves as the at-least-once idempotency
-- key (§7.3): a redelivered event is recognized and not reprocessed.
--
-- Standalone / append-only (no soft delete), like arms_audit_log.
-- =============================================================================

CREATE TABLE arms_sarm_events (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    event_id    VARCHAR(255) NOT NULL,
    event_type  VARCHAR(255),
    source      VARCHAR(500),
    occurred_at VARCHAR(40),
    outcome     VARCHAR(20) NOT NULL DEFAULT 'processed',
    note        VARCHAR(2000),
    payload     JSONB DEFAULT '{}'::jsonb,
    received_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX idx_sarm_events_event_id ON arms_sarm_events(event_id);
CREATE INDEX idx_sarm_events_type ON arms_sarm_events(event_type);
CREATE INDEX idx_sarm_events_received ON arms_sarm_events(received_at);
