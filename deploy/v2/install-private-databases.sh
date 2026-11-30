#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")"
export DOCKER_HOST=unix:///run/nekoflow-v2/docker.sock
compose=(docker compose --env-file .env.v2-rc1 -f compose.v2-rc1.yml)
postgres=nekoflow-v2-rc1-postgres

systemctl start docker-nekoflow-v2.service
"${compose[@]}" up -d postgres-v2 mailpit-v2

status=''
for _ in $(seq 1 60); do
  status="$(docker inspect -f '{{.State.Health.Status}}' "$postgres" 2>/dev/null || true)"
  [[ "$status" == healthy ]] && break
  sleep 2
done
[[ "$status" == healthy ]] || { echo 'PostgreSQL V2 não ficou saudável.' >&2; exit 1; }

target_has_work="$(docker exec "$postgres" sh -lc \
  'psql -At -U "$POSTGRES_USER" -d "$POSTGRES_DB" -c "SELECT to_regclass('"'"'public.work'"'"') IS NOT NULL"')"
if [[ "$target_has_work" != t ]]; then
  docker cp ../../runtime/backups/nekoflow-v2-homolog-native-20261127-1333.dump "$postgres":/tmp/v2.dump
  docker exec "$postgres" sh -lc \
    'pg_restore --exit-on-error --no-owner -U "$POSTGRES_USER" -d "$POSTGRES_DB" /tmp/v2.dump'
fi

source_exists="$(docker exec "$postgres" sh -lc \
  'psql -At -U "$POSTGRES_USER" -d postgres -c "SELECT EXISTS(SELECT 1 FROM pg_database WHERE datname='"'"'nekoflow_v44_source_isolated'"'"')"')"
if [[ "$source_exists" != t ]]; then
  docker exec "$postgres" sh -lc \
    'psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d postgres -c "CREATE DATABASE nekoflow_v44_source_isolated"'
fi

source_has_work="$(docker exec "$postgres" sh -lc \
  'psql -At -U "$POSTGRES_USER" -d nekoflow_v44_source_isolated -c "SELECT to_regclass('"'"'public.work'"'"') IS NOT NULL"')"
if [[ "$source_has_work" != t ]]; then
  docker cp ../../runtime/backups/v44-containment-20261128-174623/nekoflow-v44-final-20261128-174623.dump "$postgres":/tmp/v44.dump
  docker exec "$postgres" sh -lc \
    'pg_restore --exit-on-error --no-owner -U "$POSTGRES_USER" -d nekoflow_v44_source_isolated /tmp/v44.dump'
fi

echo 'Bancos privados restaurados e preservados.'
