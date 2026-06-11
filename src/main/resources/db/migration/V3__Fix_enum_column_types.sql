-- V2: Fix PostgreSQL enum type / Java String column mismatch
-- All entities use String for these columns, but the DB had custom ENUM types.
-- PostgreSQL cannot compare ENUM = VARCHAR parameters, causing 500 errors.
-- Change columns back to VARCHAR to match the JPA mappings.

-- 1. Change arms_campaigns.campaign_type from campaign_type_enum to varchar
ALTER TABLE arms_campaigns ALTER COLUMN campaign_type TYPE VARCHAR(50)
    USING campaign_type::text;

-- 2. Change arms_campaign_runs.state from campaign_run_state_enum to varchar
ALTER TABLE arms_campaign_runs ALTER COLUMN state TYPE VARCHAR(20)
    USING state::text;

-- 3. Change arms_scope_items.status from scope_item_status_enum to varchar
ALTER TABLE arms_scope_items ALTER COLUMN status TYPE VARCHAR(20)
    USING status::text;

-- 4. Change arms_communication_logs.status from communication_status_enum to varchar
ALTER TABLE arms_communication_logs ALTER COLUMN status TYPE VARCHAR(20)
    USING status::text;

-- 5. Change arms_remediation_dispatches.status from remediation_status_enum to varchar
ALTER TABLE arms_remediation_dispatches ALTER COLUMN status TYPE VARCHAR(20)
    USING status::text;

-- 6. Drop unused enum types
DROP TYPE IF EXISTS campaign_type_enum CASCADE;
DROP TYPE IF EXISTS campaign_run_state_enum CASCADE;
DROP TYPE IF EXISTS scope_item_status_enum CASCADE;
DROP TYPE IF EXISTS communication_status_enum CASCADE;
DROP TYPE IF EXISTS remediation_status_enum CASCADE;
DROP TYPE IF EXISTS connector_status_enum CASCADE;
