#!/usr/bin/env bash
# Builds and starts the API and MySQL, then waits until both are healthy.
set -euo pipefail
cd "$(dirname "$0")"

docker compose up -d --build --wait
echo "The API is ready at http://localhost:8080"
