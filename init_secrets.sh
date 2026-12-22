#!/usr/bin/env bash
# Create the Docker Swarm secret files under ./secrets, with random values.
#
# Safe to run again: it only writes a file that is missing, and never changes one that
# exists. That matters for db_password, which PostgreSQL fixes when its volume is first
# created. The files are not tracked by git.
set -euo pipefail

cd "$(dirname "$0")"
mkdir -p secrets
chmod 700 secrets

random() {
    # $1 = number of random bytes; prints URL-safe text.
    openssl rand -base64 "$1" | tr '+/' '-_' | tr -d '=\n'
}

create() {
    # $1 = secret name, $2 = value
    local file="secrets/$1.txt"
    if [ -s "$file" ]; then
        return
    fi
    (umask 077 && printf '%s' "$2" > "$file")
    echo "created $file"
}

create db_username     "arms"
create db_password     "$(random 24)"
create jwt_secret      "$(random 48)"
create intercept_token "$(random 32)"
create admin_password  "$(random 18)"
create cors_origins    "${ARMS_BASE_URL:-http://localhost:8080}"

# SAML service-provider key pair: signs sign-in requests and decrypts assertions. The
# certificate is self-signed, which is normal for SAML: identity providers trust the
# exact certificate in ARMS's metadata, not its issuer. Replacing the pair means giving
# every SAML identity provider the new metadata, so it is valid for ten years.
if [ ! -s secrets/saml_sp_key.txt ] || [ ! -s secrets/saml_sp_cert.txt ]; then
    (umask 077 && openssl req -x509 -newkey rsa:3072 -nodes -days 3650 \
        -subj "/CN=ARMS SAML service provider" \
        -keyout secrets/saml_sp_key.txt -out secrets/saml_sp_cert.txt 2>/dev/null)
    echo "created secrets/saml_sp_key.txt and secrets/saml_sp_cert.txt"
fi
