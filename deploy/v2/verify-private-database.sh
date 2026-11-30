#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")"
source .env.v2-rc1
export DOCKER_HOST=unix:///run/nekoflow-v2/docker.sock
postgres=nekoflow-v2-rc1-postgres
reports=../../runtime/reports/private-v2
mkdir -p "$reports"

docker exec -i "$postgres" sh -lc \
  'psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d '"$V2_DB_NAME" \
  < verify-v2-rc1.sql > "$reports/verify-v2-rc1.txt"
docker exec -i "$postgres" sh -lc \
  'psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d '"$V2_DB_NAME" \
  < verify-personal-reconciliation.sql > "$reports/verify-personal-reconciliation.txt"

echo 'Integridade do catálogo e reconciliação pessoal verificadas.'
