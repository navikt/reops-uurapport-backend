#!/usr/bin/env bash
set -euo pipefail
IMAGE="reops-uurapport-backend"

echo "== docker build =="
docker build --pull -t "$IMAGE" .

echo "== grype scan =="
grype "$IMAGE" -o table
