#!/usr/bin/env bash
set -euo pipefail

systemctl start docker-nekoflow-v2.service
exec sleep infinity
