#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")"
export DOCKER_HOST=unix:///run/nekoflow-v2/docker.sock
postgres=nekoflow-v2-rc1-postgres

old_exists="$(docker exec "$postgres" sh -lc \
  'psql -At -U "$POSTGRES_USER" -d postgres -c "SELECT EXISTS(SELECT 1 FROM pg_database WHERE datname='"'"'nekoflow_v2'"'"')"')"
new_exists="$(docker exec "$postgres" sh -lc \
  'psql -At -U "$POSTGRES_USER" -d postgres -c "SELECT EXISTS(SELECT 1 FROM pg_database WHERE datname='"'"'nekoflow_v2_isolated'"'"')"')"

if [[ "$old_exists" == t && "$new_exists" != t ]]; then
  docker exec "$postgres" sh -lc \
    'psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d postgres -c "ALTER DATABASE nekoflow_v2 RENAME TO nekoflow_v2_isolated"'
elif [[ "$new_exists" != t ]]; then
  echo 'Nenhum banco alvo privado foi encontrado.' >&2
  exit 1
fi

sed -i 's|^V2_DB_NAME=.*|V2_DB_NAME=nekoflow_v2_isolated|' .env.v2-rc1
docker compose --env-file .env.v2-rc1 -f compose.v2-rc1.yml up -d --force-recreate postgres-v2
echo 'Banco alvo privado identificado como nekoflow_v2_isolated.'
