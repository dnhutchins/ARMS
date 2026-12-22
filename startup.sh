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
fi

echo "Starting ARMS application with profile: ${SPRING_PROFILES_ACTIVE:-prod}"
exec java \
    -XX:+UseContainerSupport \
    -XX:MaxRAMPercentage=75.0 \
    -jar /app/app.jar \
    --spring.profiles.active="${SPRING_PROFILES_ACTIVE:-prod}"
