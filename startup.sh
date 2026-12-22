#!/bin/sh
# Bootstrap script for Docker Swarm deployments.
# Reads Docker Swarm secrets from /run/secrets/ and exports them
# as environment variables so Spring Boot's ${ENV_VAR} placeholders
# resolve correctly at runtime.
#
# In Docker Swarm, secrets are mounted as read-only files (not env vars).
# This script bridges that gap by reading each secret file and exporting
# its contents as an uppercased environment variable.

set -eu

# Read known secret files and export as environment variables.
# Docker Swarm mounts secrets as files under /run/secrets/<name>.
load_secret() {
    secret_file="/run/secrets/$1"
    env_var="$2"
    if [ -f "$secret_file" ]; then
        export "$env_var=$(cat "$secret_file")"
    fi
}

if [ -d /run/secrets ]; then
    load_secret db_password      DB_PASSWORD
    load_secret db_username      DB_USERNAME
    load_secret jwt_secret       ARMS_JWT_SECRET
    load_secret cors_origins     ARMS_CORS_ORIGINS
    load_secret intercept_token  ARMS_INTERCEPT_TOKEN
    load_secret admin_password   ARMS_ADMIN_PASSWORD
    # The SAML key pair is read as files, not copied into the environment.
    if [ -f /run/secrets/saml_sp_key ] && [ -f /run/secrets/saml_sp_cert ]; then
        export ARMS_SAML_SP_KEY="file:/run/secrets/saml_sp_key"
        export ARMS_SAML_SP_CERT="file:/run/secrets/saml_sp_cert"
    fi
fi

PROFILE="${SPRING_PROFILES_ACTIVE:-prod}"

# These values were committed to the repository for years: anyone can know them.
# Refuse to run a real deployment on one. ./init_secrets.sh creates random ones.
if [ "$PROFILE" != "dev" ]; then
    refuse() {
        echo "Refusing to start: $1 is a publicly known default. Replace it (see secrets/README.md)." >&2
        exit 1
    }
    case "${ARMS_JWT_SECRET:-}" in
        jwt-secret-change-me-in-production|change-me-in-production-use-a-long-random-string|dev-jwt-secret-change-me-in-production-use-longer)
            refuse ARMS_JWT_SECRET ;;
    esac
    [ "${ARMS_INTERCEPT_TOKEN:-}" != "dev-intercept-token-change-me" ] || refuse ARMS_INTERCEPT_TOKEN
    [ "${DB_PASSWORD:-}" != "arms_dev_2026" ] || refuse DB_PASSWORD
    [ "${ARMS_ADMIN_PASSWORD:-}" != "admin" ] || refuse ARMS_ADMIN_PASSWORD
fi

if [ "$PROFILE" = "dev" ]; then
    echo "Starting ARMS application with profile: $PROFILE"
else
    echo "{\"app\":\"arms\",\"level\":\"INFO\",\"message\":\"Starting ARMS application with profile: $PROFILE\"}"
fi
exec java \
    -XX:+UseContainerSupport \
    -XX:MaxRAMPercentage=75.0 \
    -jar /app/app.jar \
    --spring.profiles.active="$PROFILE"
