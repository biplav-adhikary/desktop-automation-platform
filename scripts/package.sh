#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT_DIR/scripts/env.sh"

SKIP_ORCHESTRATOR=false
STRIP_NATIVE=true
BUNDLES=""
TARGET=""

while [[ $# -gt 0 ]]; do
  case "$1" in
    --skip-orchestrator)
      SKIP_ORCHESTRATOR=true
      shift
      ;;
    --no-strip)
      STRIP_NATIVE=false
      shift
      ;;
    --bundles)
      BUNDLES="${2:-}"
      shift 2
      ;;
    --target)
      TARGET="${2:-}"
      shift 2
      ;;
    -h|--help)
      echo "Usage: $0 [--bundles app|dmg|app,dmg|nsis,msi] [--target <rust-triple>] [--skip-orchestrator] [--no-strip]"
      exit 0
      ;;
    *)
      echo "Unknown option: $1" >&2
      exit 1
      ;;
  esac
done

NATIVE_BIN="$ROOT_DIR/services/orchestrator/target/orchestrator"

if [[ "$SKIP_ORCHESTRATOR" == "false" || ! -x "$NATIVE_BIN" ]]; then
  echo "==> [1/3] Compiling GraalVM CE AOT native orchestrator binary..."
  "$ROOT_DIR/scripts/orchestrator.sh" build-native
else
  echo "==> [1/3] Reusing compiled native orchestrator binary: $NATIVE_BIN"
fi

if [[ ! -x "$NATIVE_BIN" ]]; then
  echo "Error: Expected executable native binary at $NATIVE_BIN" >&2
  exit 1
fi

if [[ "$STRIP_NATIVE" == "true" && "$(uname -s)" == "Darwin" ]] && command -v strip >/dev/null 2>&1; then
  echo "==> Stripping non-global debug symbols from native orchestrator binary..."
  strip -x "$NATIVE_BIN" || true
fi

echo "==> [2/3] Building production React + TypeScript bundle..."
cd "$ROOT_DIR"
pnpm --filter @dap/desktop build

echo "==> [3/3] Packaging standalone Tauri native bundle (with bundled orchestrator + workflows)..."
TAURI_ARGS=(build --config src-tauri/tauri.native.conf.json)
if [[ -n "$BUNDLES" ]]; then
  TAURI_ARGS+=(--bundles "$BUNDLES")
fi
if [[ -n "$TARGET" ]]; then
  TAURI_ARGS+=(--target "$TARGET")
fi

pnpm --filter @dap/desktop tauri "${TAURI_ARGS[@]}"

if [[ -n "$TARGET" ]]; then
  BUNDLE_DIR="$ROOT_DIR/target/$TARGET/release/bundle"
else
  BUNDLE_DIR="$ROOT_DIR/target/release/bundle"
fi
echo ""
echo "=========================================================="
echo " Native Bundle Ready"
echo "=========================================================="
if [[ -d "$BUNDLE_DIR/macos" ]]; then
  du -sh "$BUNDLE_DIR/macos"/*.app 2>/dev/null || true
fi
if [[ -d "$BUNDLE_DIR/dmg" ]]; then
  du -sh "$BUNDLE_DIR/dmg"/*.dmg 2>/dev/null || true
fi
echo "Bundle output directory: $BUNDLE_DIR"
