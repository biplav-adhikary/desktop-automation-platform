#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT_DIR/scripts/env.sh"

MODE="jvm"
if [[ "${1:-}" == "--native" ]]; then
  MODE="native"
fi

if [[ -z "${ORCHESTRATOR_DEV_URL:-}" ]]; then
  if [[ "$MODE" == "native" ]]; then
    echo "Building GraalVM AOT native orchestrator binary for Tauri-managed startup..."
    "$ROOT_DIR/scripts/orchestrator.sh" build-native
    export ORCHESTRATOR_BIN_PATH="$ROOT_DIR/services/orchestrator/target/orchestrator"
  else
    echo "Building orchestrator JVM JAR for fast local development..."
    "$ROOT_DIR/scripts/orchestrator.sh" build
    export ORCHESTRATOR_PREFER_JVM=1
  fi
fi

cd "$ROOT_DIR"
export ORCHESTRATOR_LLM_LOG_PROMPTS="${ORCHESTRATOR_LLM_LOG_PROMPTS:-true}"
pnpm --filter @dap/desktop tauri dev
