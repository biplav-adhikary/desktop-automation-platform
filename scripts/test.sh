#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT_DIR/scripts/env.sh"

echo "==> Running Spring Boot orchestrator tests..."
"$ROOT_DIR/scripts/orchestrator.sh" test

echo "==> Running Rust unit tests..."
cd "$ROOT_DIR/apps/desktop/src-tauri"
cargo test

echo "==> Running React + TypeScript tests and lint..."
cd "$ROOT_DIR"
pnpm --filter @dap/desktop test
pnpm --filter @dap/desktop lint
