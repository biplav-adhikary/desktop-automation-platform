#!/usr/bin/env bash
set -euo pipefail

ACTION="${1:-shell}"

resolve_db_path() {
  if [[ -n "${ORCHESTRATOR_DB_PATH:-}" ]]; then
    echo "$ORCHESTRATOR_DB_PATH"
    return
  fi

  case "$(uname -s)" in
    Darwin)
      echo "$HOME/Library/Application Support/DesktopAutomationPlatform/orchestrator.db"
      ;;
    *)
      echo "${XDG_DATA_HOME:-$HOME/.local/share}/DesktopAutomationPlatform/orchestrator.db"
      ;;
  esac
}

DB_PATH="$(resolve_db_path)"

require_sqlite3() {
  if ! command -v sqlite3 >/dev/null 2>&1; then
    echo "Error: sqlite3 CLI is not installed or not on PATH." >&2
    exit 1
  fi
}

resolve_dbeaver_bin() {
  if [[ -n "${DBEAVER_BIN:-}" && -x "$DBEAVER_BIN" ]]; then
    echo "$DBEAVER_BIN"
    return
  fi

  for candidate in \
    "$(command -v dbeaver 2>/dev/null || true)" \
    "$(command -v dbeaver-ce 2>/dev/null || true)" \
    "/Applications/DBeaver.app/Contents/MacOS/dbeaver" \
    "$HOME/Applications/DBeaver.app/Contents/MacOS/dbeaver"; do
    if [[ -n "$candidate" && -x "$candidate" ]]; then
      echo "$candidate"
      return
    fi
  done
}

if [[ ! -f "$DB_PATH" ]]; then
  echo "Database not found at: $DB_PATH" >&2
  echo "Start the app once (pnpm dev) so Flyway initializes orchestrator.db, or set ORCHESTRATOR_DB_PATH." >&2
  exit 1
fi

case "$ACTION" in
  shell)
    require_sqlite3
    echo "Opening SQLite shell: $DB_PATH"
    echo "Tip: Type .tables to list tables, .quit to exit."
    exec sqlite3 -header -column "$DB_PATH"
    ;;
  inspect)
    require_sqlite3
    echo "=== Database: $DB_PATH ==="
    echo ""
    echo "--- Flyway Schema History ---"
    sqlite3 -header -column "$DB_PATH" \
      "SELECT version, description, installed_on, success FROM flyway_schema_history ORDER BY installed_rank;"
    echo ""
    echo "--- Model Providers (Metadata Only — Zero Secrets) ---"
    sqlite3 -header -column "$DB_PATH" \
      "SELECT profile_id, provider_id, model_id, is_active, secret_ref, privacy_acknowledged_at FROM model_provider_configs ORDER BY updated_at DESC;"
    echo ""
    echo "--- Indexed Workflow Packages ---"
    sqlite3 -header -column "$DB_PATH" \
      "SELECT id, version, execution_mode, connectivity FROM workflow_packages ORDER BY id;"
    echo ""
    echo "--- Recent Executions (Last 10) ---"
    sqlite3 -header -column "$DB_PATH" \
      "SELECT id, workflow_id, state, created_at, completed_at FROM executions ORDER BY created_at DESC LIMIT 10;"
    echo ""
    echo "--- Action Journal Summary ---"
    sqlite3 -header -column "$DB_PATH" \
      "SELECT capability_id, effect_class, status, COUNT(*) AS count FROM action_journal GROUP BY capability_id, effect_class, status ORDER BY count DESC;"
    ;;
  dbeaver)
    DBEAVER_PATH="$(resolve_dbeaver_bin)"
    if [[ -z "$DBEAVER_PATH" ]]; then
      echo "Error: DBeaver executable not found." >&2
      echo "Install DBeaver (e.g. /Applications/DBeaver.app) or set DBEAVER_BIN=/path/to/dbeaver." >&2
      exit 1
    fi
    CONN_SPEC="driver=sqlite|database=${DB_PATH}|name=DAP Orchestrator (Local)|openConsole=true|save=false"
    echo "Launching DBeaver for: $DB_PATH"
    nohup "$DBEAVER_PATH" -con "$CONN_SPEC" >/dev/null 2>&1 &
    ;;
  *)
    echo "Usage: ./scripts/db.sh [shell|inspect|dbeaver]" >&2
    exit 1
    ;;
esac
