#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT_DIR/scripts/env.sh"

echo "==> Running Spring Boot orchestrator tests..."
"$ROOT_DIR/scripts/orchestrator.sh" test

echo "==> Running Rust workspace unit tests and clippy..."
cd "$ROOT_DIR"
cargo test --workspace
cargo clippy --workspace --all-targets -- -D warnings

echo "==> Running React + TypeScript tests and lint..."
pnpm --filter @dap/desktop test
pnpm --filter @dap/desktop lint
