#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT_DIR/scripts/env.sh"

CHECK_ONLY=false
if [[ "${1:-}" == "--check" ]]; then
  CHECK_ONLY=true
fi

if $CHECK_ONLY; then
  "$ROOT_DIR/scripts/orchestrator.sh" format:check
  (cd "$ROOT_DIR/apps/desktop/src-tauri" && cargo fmt -- --check)
  (cd "$ROOT_DIR" && pnpm --filter @dap/desktop format:check)
else
  "$ROOT_DIR/scripts/orchestrator.sh" format
  (cd "$ROOT_DIR/apps/desktop/src-tauri" && cargo fmt)
  (cd "$ROOT_DIR" && pnpm --filter @dap/desktop format)
fi
