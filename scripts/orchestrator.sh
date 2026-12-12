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
  build-native)
    if [[ -z "${GRAALVM_HOME:-}" ]]; then
      if [[ -x "/opt/homebrew/opt/graalvm/libexec/graalvm.jdk/Contents/Home/bin/native-image" ]]; then
        export GRAALVM_HOME="/opt/homebrew/opt/graalvm/libexec/graalvm.jdk/Contents/Home"
      elif [[ -x "/usr/local/opt/graalvm/libexec/graalvm.jdk/Contents/Home/bin/native-image" ]]; then
        export GRAALVM_HOME="/usr/local/opt/graalvm/libexec/graalvm.jdk/Contents/Home"
      fi
    fi
    if [[ -n "${GRAALVM_HOME:-}" && -x "$GRAALVM_HOME/bin/native-image" ]]; then
      export JAVA_HOME="$GRAALVM_HOME"
      export PATH="$GRAALVM_HOME/bin:$PATH"
    fi
    if ! command -v native-image >/dev/null 2>&1; then
      echo "GraalVM native-image not found. Set GRAALVM_HOME or install GraalVM CE (e.g. 'brew install graalvm')." >&2
      exit 1
    fi
    ./mvnw -Pnative native:compile -DskipTests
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
    echo "Usage: $0 {build|build-native|test|run|format|format:check}" >&2
    exit 1
    ;;
esac
