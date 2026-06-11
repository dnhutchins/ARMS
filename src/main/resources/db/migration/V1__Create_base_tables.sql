-- ARMS Initial Schema (consolidated)
-- Aligns with JPA entity mappings for hibernate ddl-auto: validate
-- Consolidated from V1__Create_base_tables.sql + V1__initial_schema.sql

-- Enum types
CREATE TYPE campaign_type_enum AS ENUM ('group_attestation', 'user_access', 'service_subscription', 'custom');
CREATE TYPE campaign_run_state_enum AS ENUM ('pending', 'active', 'closed', 'archived');
CREATE TYPE scope_item_status_enum AS ENUM ('pending', 'reminded', 'decided', 'deferred', 'expired', 'archived');
CREATE TYPE communication_status_enum AS ENUM ('sent', 'delivered', 'failed', 'bounced');
CREATE TYPE remediation_status_enum AS ENUM ('pending', 'dispatched', 'confirmed', 'failed');
CREATE TYPE connector_status_enum AS ENUM ('ACTIVE', 'INACTIVE', 'ERROR');

-- =============================================================================
-- Connectors (arms_connectors) — extends BaseEntity
-- =============================================================================

CREATE TABLE arms_connectors (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    version INTEGER,
    deleted_at TIMESTAMPTZ,
    name VARCHAR(100) NOT NULL UNIQUE,
    type VARCHAR(50) NOT NULL,
    base_url VARCHAR(1000) NOT NULL,
    auth_method VARCHAR(30) DEFAULT 'bearer',
    credentials JSONB DEFAULT '{}'::jsonb,
    config JSONB DEFAULT '{}'::jsonb,
    is_active BOOLEAN NOT NULL DEFAULT true,
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    last_sync_status VARCHAR(255),
    last_sync_at TIMESTAMPTZ,
    description VARCHAR(1000)
);

-- =============================================================================
-- Campaigns (arms_campaigns) — extends BaseEntity
-- =============================================================================

CREATE TABLE arms_campaigns (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    version INTEGER,
    deleted_at TIMESTAMPTZ,
    name VARCHAR(255) NOT NULL,
    description VARCHAR(2000),
    campaign_type campaign_type_enum NOT NULL DEFAULT 'custom',
    connector_id UUID REFERENCES arms_connectors(id),
    recurrence TEXT,
    recurrence_day TEXT,
    certifier_strategy VARCHAR(50) NOT NULL DEFAULT 'owner',
    intercept_behavior VARCHAR(50) NOT NULL DEFAULT 'advisory',
    default_action VARCHAR(50) NOT NULL DEFAULT 'abstain',
    reminder_interval_days INTEGER DEFAULT 7,
    max_reminders INTEGER DEFAULT 3,
    context_data JSONB DEFAULT '[]'::jsonb,
    next_run_date DATE,
    is_active BOOLEAN NOT NULL DEFAULT true,
    CONSTRAINT uq_campaign_name UNIQUE (name)
);

CREATE INDEX idx_campaigns_connector ON arms_campaigns(connector_id);
CREATE INDEX idx_campaigns_active ON arms_campaigns(is_active, deleted_at);

-- =============================================================================
-- Campaign Runs (arms_campaign_runs) — extends BaseEntity
-- =============================================================================

CREATE TABLE arms_campaign_runs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    version INTEGER,
    deleted_at TIMESTAMPTZ,
    campaign_id UUID NOT NULL REFERENCES arms_campaigns(id),
    name VARCHAR(255),
    run_number INTEGER,
    started_at TIMESTAMPTZ,
    ended_at TIMESTAMPTZ,
    state campaign_run_state_enum NOT NULL DEFAULT 'pending',
    total_items INTEGER DEFAULT 0,
    decided_items INTEGER DEFAULT 0
);

CREATE INDEX idx_campaign_runs_campaign ON arms_campaign_runs(campaign_id);
CREATE UNIQUE INDEX idx_campaign_runs_campaign_run_number ON arms_campaign_runs(campaign_id, run_number);

-- =============================================================================
-- Scope Items (arms_scope_items) — extends BaseEntity
-- =============================================================================

CREATE TABLE arms_scope_items (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    version INTEGER,
    deleted_at TIMESTAMPTZ,
    campaign_run_id UUID NOT NULL REFERENCES arms_campaign_runs(id),
    subject_type VARCHAR(100) NOT NULL,
    subject_id VARCHAR(255) NOT NULL,
    subject_label VARCHAR(500) NOT NULL,
    resource_id VARCHAR(255),
    resource_label VARCHAR(500),
    certifier_hint VARCHAR(255),
    assigned_certifier_id VARCHAR(255) NOT NULL,
    status scope_item_status_enum NOT NULL DEFAULT 'pending',
    reminder_count INTEGER DEFAULT 0,
    due_date TIMESTAMPTZ,
    context_data JSONB DEFAULT '[]'::jsonb,
    decision_options JSONB DEFAULT '["approve","revoke","remove","defer","abstain"]'::jsonb,
    decision_id UUID,
    deferral_count INTEGER DEFAULT 0
);

CREATE INDEX idx_scope_items_campaign_run ON arms_scope_items(campaign_run_id);
CREATE INDEX idx_scope_items_certifier ON arms_scope_items(assigned_certifier_id);
CREATE INDEX idx_scope_items_subject ON arms_scope_items(subject_id);
CREATE INDEX idx_scope_items_status ON arms_scope_items(status);

-- =============================================================================
-- Decisions (arms_decisions) — extends BaseEntity
-- =============================================================================

CREATE TABLE arms_decisions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    version INTEGER,
    deleted_at TIMESTAMPTZ,
    scope_item_id UUID NOT NULL REFERENCES arms_scope_items(id),
    decision VARCHAR(50) NOT NULL,
    certifier_id VARCHAR(255) NOT NULL,
    decided_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    channel VARCHAR(30) NOT NULL,
    comment VARCHAR(2000),
    campaign_id UUID REFERENCES arms_campaigns(id),
    delegated_from VARCHAR(255),
    idempotency_key VARCHAR(255) UNIQUE NOT NULL
);

CREATE UNIQUE INDEX idx_decisions_idempotency ON arms_decisions(idempotency_key);
CREATE INDEX idx_decisions_scope_item ON arms_decisions(scope_item_id, deleted_at);
CREATE INDEX idx_decisions_certifier ON arms_decisions(certifier_id);
CREATE INDEX idx_decisions_channel ON arms_decisions(channel);

-- =============================================================================
-- Communication Logs (arms_communication_logs) — extends BaseEntity
-- =============================================================================

CREATE TABLE arms_communication_logs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    version INTEGER,
    deleted_at TIMESTAMPTZ,
    campaign_run_id UUID NOT NULL REFERENCES arms_campaign_runs(id),
    scope_item_id UUID REFERENCES arms_scope_items(id),
    type VARCHAR(30) NOT NULL,
    status communication_status_enum NOT NULL DEFAULT 'sent',
    recipient VARCHAR(500) NOT NULL,
    subject VARCHAR(500),
    template_name VARCHAR(100),
    metadata JSONB DEFAULT '{}'::jsonb,
    sent_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    error_message VARCHAR(2000)
);

CREATE INDEX idx_comm_logs_scope_item ON arms_communication_logs(scope_item_id, deleted_at);
CREATE INDEX idx_comm_logs_campaign_run ON arms_communication_logs(campaign_run_id);
CREATE INDEX idx_comm_logs_type ON arms_communication_logs(type);

-- =============================================================================
-- Remediation Dispatches (arms_remediation_dispatches) — extends BaseEntity
-- =============================================================================

CREATE TABLE arms_remediation_dispatches (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    version INTEGER,
    deleted_at TIMESTAMPTZ,
    scope_item_id UUID NOT NULL REFERENCES arms_scope_items(id),
    campaign_run_id UUID NOT NULL REFERENCES arms_campaign_runs(id),
    triggering_decision VARCHAR(255) NOT NULL,
    target VARCHAR(500) NOT NULL,
    action VARCHAR(100) NOT NULL,
    status remediation_status_enum NOT NULL DEFAULT 'pending',
    dispatched_at TIMESTAMPTZ DEFAULT now(),
    confirmed_at TIMESTAMPTZ,
    response_data JSONB DEFAULT '{}'::jsonb,
    error_message VARCHAR(2000)
);

CREATE INDEX idx_remediation_scope_item ON arms_remediation_dispatches(scope_item_id, deleted_at);
CREATE INDEX idx_remediation_status ON arms_remediation_dispatches(status);
CREATE INDEX idx_remediation_campaign_run ON arms_remediation_dispatches(campaign_run_id);

-- =============================================================================
-- Audit Log (arms_audit_log) — standalone (append-only, does NOT extend BaseEntity)
-- =============================================================================

CREATE TABLE arms_audit_log (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    entity_type VARCHAR(100) NOT NULL,
    entity_id UUID NOT NULL,
    action VARCHAR(50) NOT NULL,
    actor_id VARCHAR(255),
    actor_name VARCHAR(255),
    old_values JSONB,
    new_values JSONB,
    reason VARCHAR(2000),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_audit_log_entity ON arms_audit_log(entity_type, entity_id);
CREATE INDEX idx_audit_log_user ON arms_audit_log(actor_id);
CREATE INDEX idx_audit_log_created ON arms_audit_log(created_at);

-- =============================================================================
-- Sequence for run_number
-- =============================================================================

CREATE SEQUENCE arms_campaign_run_number_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

-- =============================================================================
-- Foreign keys (added after all tables exist to avoid forward-reference issues)
-- =============================================================================

ALTER TABLE arms_scope_items ADD CONSTRAINT fk_scope_items_decision
    FOREIGN KEY (decision_id) REFERENCES arms_decisions(id);

-- =============================================================================
-- Triggers for updated_at
-- =============================================================================

CREATE OR REPLACE FUNCTION update_updated_at()
RETURNS TRIGGER AS $$
BEGIN
    NEW.updated_at = now();
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_campaigns_updated_at BEFORE UPDATE ON arms_campaigns
    FOR EACH ROW EXECUTE FUNCTION update_updated_at();

CREATE TRIGGER trg_campaign_runs_updated_at BEFORE UPDATE ON arms_campaign_runs
    FOR EACH ROW EXECUTE FUNCTION update_updated_at();

CREATE TRIGGER trg_scope_items_updated_at BEFORE UPDATE ON arms_scope_items
    FOR EACH ROW EXECUTE FUNCTION update_updated_at();

CREATE TRIGGER trg_decisions_updated_at BEFORE UPDATE ON arms_decisions
    FOR EACH ROW EXECUTE FUNCTION update_updated_at();

CREATE TRIGGER trg_comm_logs_updated_at BEFORE UPDATE ON arms_communication_logs
    FOR EACH ROW EXECUTE FUNCTION update_updated_at();

CREATE TRIGGER trg_remediation_updated_at BEFORE UPDATE ON arms_remediation_dispatches
    FOR EACH ROW EXECUTE FUNCTION update_updated_at();

CREATE TRIGGER trg_connectors_updated_at BEFORE UPDATE ON arms_connectors
    FOR EACH ROW EXECUTE FUNCTION update_updated_at();

-- =============================================================================
-- Run number trigger
-- =============================================================================

CREATE OR REPLACE FUNCTION generate_campaign_run_number()
RETURNS TRIGGER AS $$
BEGIN
    IF NEW.run_number IS NULL THEN
        NEW.run_number := (SELECT nextval('arms_campaign_run_number_seq'));
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_generate_run_number ON arms_campaign_runs;

CREATE TRIGGER trg_generate_run_number
    BEFORE INSERT ON arms_campaign_runs
    FOR EACH ROW
    WHEN (NEW.run_number IS NULL)
    EXECUTE FUNCTION generate_campaign_run_number();
