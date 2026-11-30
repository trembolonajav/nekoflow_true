#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")"
export DOCKER_HOST=unix:///run/nekoflow-v2/docker.sock
docker exec -i nekoflow-v2-rc1-postgres sh -lc \
  'psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d nekoflow_v2_isolated' \
  < select-private-smoke-fixtures.sql
