#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")"
cp .env.v2-rc1.example .env.v2-rc1

db_password="$(openssl rand -hex 32)"
media_secret="$(openssl rand -hex 48)"

sed -i "s|^V2_DB_PASSWORD=.*|V2_DB_PASSWORD=${db_password}|" .env.v2-rc1
sed -i "s|^V2_MEDIA_SIGNING_SECRET=.*|V2_MEDIA_SIGNING_SECRET=${media_secret}|" .env.v2-rc1
sed -i 's|^V2_DB_NAME=.*|V2_DB_NAME=nekoflow_v2_isolated|' .env.v2-rc1
sed -i 's|^V2_PUBLIC_URL=.*|V2_PUBLIC_URL=http://127.0.0.1:19080|' .env.v2-rc1
sed -i 's|^V2_SESSION_COOKIE_SECURE=.*|V2_SESSION_COOKIE_SECURE=false|' .env.v2-rc1
chmod 600 .env.v2-rc1

if grep -Eq '__GERAR_NA_JANELA__|__DOMINIO_FINAL__' .env.v2-rc1; then
  echo 'Falha: placeholder obrigatório permaneceu no ambiente privado.' >&2
  exit 1
fi

test -s .env.v2-rc1
echo 'Ambiente privado criado; segredos não foram exibidos.'
