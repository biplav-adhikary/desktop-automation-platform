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

if ! command -v sqlite3 >/dev/null 2>&1; then
  echo "Error: sqlite3 CLI is not installed or not on PATH." >&2
  exit 1
fi

if [[ ! -f "$DB_PATH" ]]; then
  echo "Database not found at: $DB_PATH" >&2
  echo "Start the app once (pnpm dev) so Flyway initializes orchestrator.db, or set ORCHESTRATOR_DB_PATH." >&2
  exit 1
fi

case "$ACTION" in
  shell)
    echo "Opening SQLite shell: $DB_PATH"
    echo "Tip: Type .tables to list tables, .quit to exit."
    exec sqlite3 -header -column "$DB_PATH"
    ;;
  inspect)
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
  *)
    echo "Usage: ./scripts/db.sh [shell|inspect]" >&2
    exit 1
    ;;
esac
