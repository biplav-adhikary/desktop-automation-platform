#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT_DIR/scripts/env.sh"

if [[ -z "${ORCHESTRATOR_DEV_URL:-}" ]]; then
  echo "Building orchestrator JAR for Tauri-managed startup..."
  "$ROOT_DIR/scripts/orchestrator.sh" build
fi

cd "$ROOT_DIR"
pnpm --filter @dap/desktop tauri dev
