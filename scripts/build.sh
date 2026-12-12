#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT_DIR/scripts/env.sh"

MODE="jvm"
if [[ "${1:-}" == "--native" ]]; then
  MODE="native"
fi

if [[ "$MODE" == "native" ]]; then
  echo "==> Building Spring Boot orchestrator (GraalVM AOT native binary)..."
  "$ROOT_DIR/scripts/orchestrator.sh" build-native
else
  echo "==> Building Spring Boot orchestrator (JVM JAR)..."
  "$ROOT_DIR/scripts/orchestrator.sh" build
fi

echo "==> Building React + TypeScript desktop UI..."
cd "$ROOT_DIR"
pnpm --filter @dap/desktop build

echo "==> Building Tauri Rust host..."
cd "$ROOT_DIR/apps/desktop/src-tauri"
cargo build
