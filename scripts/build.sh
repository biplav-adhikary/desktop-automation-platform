#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT_DIR/scripts/env.sh"

echo "==> Building Spring Boot orchestrator..."
"$ROOT_DIR/scripts/orchestrator.sh" build

echo "==> Building React + TypeScript desktop UI..."
cd "$ROOT_DIR"
pnpm --filter @dap/desktop build

echo "==> Building Tauri Rust host..."
cd "$ROOT_DIR/apps/desktop/src-tauri"
cargo build
