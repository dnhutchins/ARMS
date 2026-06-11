-- ARMS Users table (production user store)
-- Supports form-based login in prod profile via UserDetailsService backed by the database.

CREATE TABLE arms_users (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    version INTEGER,
    deleted_at TIMESTAMPTZ,
    username VARCHAR(100) NOT NULL UNIQUE,
    encoded_password VARCHAR(60) NOT NULL,
    email VARCHAR(255),
    display_name VARCHAR(255),
    enabled BOOLEAN NOT NULL DEFAULT true,
    last_login_at TIMESTAMPTZ,
    roles JSONB NOT NULL DEFAULT '["CERTIFIER"]'::jsonb
);

CREATE INDEX idx_users_enabled ON arms_users(enabled, deleted_at);
CREATE INDEX idx_users_username ON arms_users(username);

-- Trigger for updated_at
CREATE TRIGGER trg_users_updated_at BEFORE UPDATE ON arms_users
    FOR EACH ROW EXECUTE FUNCTION update_updated_at();
