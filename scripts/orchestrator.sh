#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT_DIR/scripts/env.sh"

cd "$ROOT_DIR/services/orchestrator"

ACTION="${1:-build}"

case "$ACTION" in
  build)
    ./mvnw package -DskipTests
    ;;
  test)
    ./mvnw test
    ;;
  run)
    if [[ -z "${ORCHESTRATOR_SESSION_TOKEN:-}" ]]; then
      ORCHESTRATOR_SESSION_TOKEN="$(openssl rand -hex 32)"
      export ORCHESTRATOR_SESSION_TOKEN
      echo "Generated ephemeral ORCHESTRATOR_SESSION_TOKEN for standalone run."
    fi
    ./mvnw spring-boot:run
    ;;
  format)
    ./mvnw spotless:apply
    ;;
  format:check)
    ./mvnw spotless:check
    ;;
  *)
    echo "Usage: $0 {build|test|run|format|format:check}" >&2
    exit 1
    ;;
esac
