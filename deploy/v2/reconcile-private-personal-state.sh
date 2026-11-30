#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")"
source .env.v2-rc1
export DOCKER_HOST=unix:///run/nekoflow-v2/docker.sock

venv=/opt/nekoflow-v2/reconcile-venv
if [[ ! -x "$venv/bin/python" ]]; then
  python3 -m venv "$venv"
  "$venv/bin/pip" install --disable-pip-version-check 'psycopg[binary]==3.2.13'
fi

postgres_ip="$(docker inspect -f '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' nekoflow-v2-rc1-postgres)"
source_url="postgresql://${V2_DB_USER}:${V2_DB_PASSWORD}@${postgres_ip}:5432/nekoflow_v44_source_isolated"
target_url="postgresql://${V2_DB_USER}:${V2_DB_PASSWORD}@${postgres_ip}:5432/${V2_DB_NAME}"
reports=../../runtime/reports/private-v2
mkdir -p "$reports"

run=("$venv/bin/python" ../../tools/reconcile_personal_state_v2.py
  --source-db-url "$source_url" --target-db-url "$target_url")

"${run[@]}" > "$reports/reconcile-dry-run.json"
"${run[@]}" --apply > "$reports/reconcile-apply-1.json"
"${run[@]}" --apply > "$reports/reconcile-apply-2.json"

echo 'Reconciliação privada concluída: dry-run, aplicação e repetição idempotente.'
