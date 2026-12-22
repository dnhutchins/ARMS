#!/usr/bin/env bash
# Build ARMS and redeploy it to Docker Swarm.
#
#   ./redeploy_with_grace.sh            keep the database and cache
#   ./redeploy_with_grace.sh --reset    DELETE the database and cache, then deploy
#
# The stack is removed and its containers are waited for before the new one starts, so
# the old container no longer holds the port or its database connections.
set -euo pipefail

cd "$(dirname "$0")"

STACK="${STACK:-arms}"
RESET=false
ASSUME_YES=false
for arg in "$@"; do
    case "$arg" in
        --reset) RESET=true ;;
        --yes)   ASSUME_YES=true ;;
        *) echo "usage: $0 [--reset [--yes]]" >&2; exit 2 ;;
    esac
done

if [ "$RESET" = true ] && [ "$ASSUME_YES" = false ]; then
    echo "--reset deletes every campaign, decision and audit record in ${STACK}_postgres_data."
    read -r -p "Type 'delete' to continue: " answer
    [ "$answer" = "delete" ] || { echo "Nothing was changed."; exit 1; }
fi

./init_secrets.sh
docker build -t arms:latest .

docker stack rm "$STACK" 2>/dev/null || true
# Wait for the old containers and network to go, for up to two minutes.
for _ in $(seq 1 60); do
    if [ -z "$(docker ps -q --filter "label=com.docker.stack.namespace=$STACK")" ] \
        && [ -z "$(docker network ls -q --filter "label=com.docker.stack.namespace=$STACK")" ]; then
        break
    fi
    sleep 2
done

if [ "$RESET" = true ]; then
    docker volume rm "${STACK}_postgres_data" "${STACK}_redis_data" 2>/dev/null || true
    echo "Deleted the database and cache volumes."
fi

docker stack deploy -c docker-compose-swarm.yml "$STACK"
