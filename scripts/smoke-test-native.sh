#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
TARGET_DIR="$ROOT_DIR/services/orchestrator/target"

if [[ -n "${1:-}" ]]; then
  NATIVE_BIN="$1"
elif [[ -f "$TARGET_DIR/orchestrator.exe" ]]; then
  NATIVE_BIN="$TARGET_DIR/orchestrator.exe"
else
  NATIVE_BIN="$TARGET_DIR/orchestrator"
fi

if [[ ! -f "$NATIVE_BIN" ]]; then
  echo "Error: Native orchestrator binary not found at '$NATIVE_BIN'." >&2
  echo "Build it first via './scripts/orchestrator.sh build-native'." >&2
  exit 1
fi

PORT="$(node -e '
  const net = require("net");
  const srv = net.createServer();
  srv.listen(0, "127.0.0.1", () => {
    console.log(srv.address().port);
    srv.close();
  });
')"

SESSION_TOKEN="$(node -e 'console.log(require("crypto").randomBytes(32).toString("hex"))')"
TMP_DIR="$(mktemp -d)"
DB_PATH="$TMP_DIR/smoke.db"
LOG_PATH="$TMP_DIR/orchestrator-smoke.log"
PID=""

cleanup() {
  if [[ -n "$PID" ]]; then
    kill "$PID" >/dev/null 2>&1 || true
    if command -v taskkill >/dev/null 2>&1; then
      taskkill //F //T //PID "$PID" >/dev/null 2>&1 || true
    fi
    wait "$PID" >/dev/null 2>&1 || true
  fi
  rm -rf "$TMP_DIR"
}
trap cleanup EXIT

# Convert MSYS/Git-Bash paths on Windows so Java/SQLite receives native Windows paths.
to_native_path() {
  if command -v cygpath >/dev/null 2>&1; then
    cygpath -w "$1"
  else
    printf '%s' "$1"
  fi
}

NATIVE_DB_PATH="$(to_native_path "$DB_PATH")"
NATIVE_WORKFLOWS_DIR="$(to_native_path "$ROOT_DIR/workflows")"
NATIVE_LOG_PATH="$(to_native_path "$LOG_PATH")"

echo "==> Starting GraalVM native orchestrator smoke test on 127.0.0.1:$PORT..."
START_MS="$(node -e 'console.log(Date.now())')"

SERVER_ADDRESS="127.0.0.1" \
SERVER_PORT="$PORT" \
ORCHESTRATOR_SESSION_TOKEN="$SESSION_TOKEN" \
ORCHESTRATOR_REQUIRE_SESSION_TOKEN="true" \
ORCHESTRATOR_DB_PATH="$NATIVE_DB_PATH" \
ORCHESTRATOR_WORKFLOWS_DIR="$NATIVE_WORKFLOWS_DIR" \
ORCHESTRATOR_LOG_FILE="$NATIVE_LOG_PATH" \
ORCHESTRATOR_BANNER_MODE="off" \
"$NATIVE_BIN" >"$TMP_DIR/stdout.log" 2>"$TMP_DIR/stderr.log" &
PID="$!"

HEALTH_URL="http://127.0.0.1:$PORT/api/v1/health"
READY=false
for _ in $(seq 1 80); do
  if ! kill -0 "$PID" >/dev/null 2>&1; then
    echo "Error: Native orchestrator exited prematurely during startup." >&2
    cat "$TMP_DIR/stderr.log" >&2 || true
    cat "$TMP_DIR/stdout.log" >&2 || true
    exit 1
  fi
  if curl -fsS -H "X-Session-Token: $SESSION_TOKEN" "$HEALTH_URL" >/dev/null 2>&1; then
    READY=true
    break
  fi
  sleep 0.25
done

if [[ "$READY" != "true" ]]; then
  echo "Error: Native orchestrator did not become healthy within 20s." >&2
  cat "$TMP_DIR/stderr.log" >&2 || true
  cat "$TMP_DIR/stdout.log" >&2 || true
  exit 1
fi

READY_MS="$(node -e 'console.log(Date.now())')"
BOOT_MS="$((READY_MS - START_MS))"
echo "  [OK] GET /api/v1/health responded 200 in ${BOOT_MS}ms"

UNAUTH_STATUS="$(curl -s -o /dev/null -w '%{http_code}' "http://127.0.0.1:$PORT/api/v1/workflows")"
if [[ "$UNAUTH_STATUS" != "401" ]]; then
  echo "Error: Expected 401 for unauthenticated /api/v1/workflows, got $UNAUTH_STATUS" >&2
  exit 1
fi
echo "  [OK] Unauthenticated GET /api/v1/workflows rejected with 401"

WORKFLOWS_JSON="$(curl -fsS -H "X-Session-Token: $SESSION_TOKEN" "http://127.0.0.1:$PORT/api/v1/workflows")"
WORKFLOWS_JSON="$WORKFLOWS_JSON" node - <<'NODE'
const payload = JSON.parse(process.env.WORKFLOWS_JSON);
const items = Array.isArray(payload) ? payload : payload.workflows || [];
const ids = new Set(items.map((w) => w.id));
const expected = [
  "folder-audit",
  "workspace-organizer",
  "document-finder",
  "ai-folder-organizer",
];
const missing = expected.filter((id) => !ids.has(id));
if (missing.length > 0) {
  console.error("Missing built-in workflows in native binary response:", missing);
  process.exit(1);
}
console.log(`  [OK] Authenticated GET /api/v1/workflows indexed ${items.length} built-in workflows: ${expected.join(", ")}`);
NODE

curl -fsS -H "X-Session-Token: $SESSION_TOKEN" "http://127.0.0.1:$PORT/api/v1/system/logging" >/dev/null
echo "  [OK] Authenticated GET /api/v1/system/logging responded 200"
echo "==> Native orchestrator smoke test passed!"
