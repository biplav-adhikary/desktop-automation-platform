#!/usr/bin/env node
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import {
  IS_MACOS,
  IS_WINDOWS,
  buildEnv,
  findExecutable,
  runCommand,
  spawnDetached,
} from "./lib/env.mjs";

const action = process.argv[2] || "shell";
const env = buildEnv();

function resolveDbPath() {
  if (env.ORCHESTRATOR_DB_PATH) {
    return env.ORCHESTRATOR_DB_PATH;
  }
  const home = os.homedir();
  if (IS_MACOS) {
    return path.join(
      home,
      "Library",
      "Application Support",
      "DesktopAutomationPlatform",
      "orchestrator.db"
    );
  }
  if (IS_WINDOWS) {
    const localAppData =
      env.LOCALAPPDATA || path.join(home, "AppData", "Local");
    return path.join(
      localAppData,
      "DesktopAutomationPlatform",
      "orchestrator.db"
    );
  }
  const dataHome = env.XDG_DATA_HOME || path.join(home, ".local", "share");
  return path.join(dataHome, "DesktopAutomationPlatform", "orchestrator.db");
}

function requireSqlite3() {
  const bin = findExecutable("sqlite3", env);
  if (!bin) {
    console.error("Error: sqlite3 CLI is not installed or not on PATH.");
    process.exit(1);
  }
  return bin;
}

function resolveDbeaverBin() {
  if (env.DBEAVER_BIN && fs.existsSync(env.DBEAVER_BIN)) {
    return env.DBEAVER_BIN;
  }

  const fromPath =
    findExecutable("dbeaver", env) || findExecutable("dbeaver-ce", env);
  if (fromPath) return fromPath;

  const home = os.homedir();
  const candidates = IS_MACOS
    ? [
        "/Applications/DBeaver.app/Contents/MacOS/dbeaver",
        path.join(home, "Applications", "DBeaver.app", "Contents", "MacOS", "dbeaver"),
      ]
    : IS_WINDOWS
      ? [
          path.join(env.ProgramFiles || "C:\\Program Files", "DBeaver", "dbeaver.exe"),
          path.join(
            env.LOCALAPPDATA || path.join(home, "AppData", "Local"),
            "DBeaver",
            "dbeaver.exe"
          ),
        ]
      : ["/usr/bin/dbeaver", "/usr/bin/dbeaver-ce"];

  for (const candidate of candidates) {
    if (fs.existsSync(candidate)) {
      return candidate;
    }
  }
  return null;
}

const dbPath = resolveDbPath();

if (!fs.existsSync(dbPath)) {
  console.error(`Database not found at: ${dbPath}`);
  console.error(
    "Start the app once (pnpm dev) so Flyway initializes orchestrator.db, or set ORCHESTRATOR_DB_PATH."
  );
  process.exit(1);
}

switch (action) {
  case "shell": {
    const sqlite3 = requireSqlite3();
    console.log(`Opening SQLite shell: ${dbPath}`);
    console.log("Tip: Type .tables to list tables, .quit to exit.");
    runCommand(sqlite3, ["-header", "-column", dbPath], { env });
    break;
  }
  case "inspect": {
    const sqlite3 = requireSqlite3();
    const sections = [
      {
        title: "--- Flyway Schema History ---",
        sql: "SELECT version, description, installed_on, success FROM flyway_schema_history ORDER BY installed_rank;",
      },
      {
        title: "--- Model Providers (Metadata Only — Zero Secrets) ---",
        sql: "SELECT profile_id, provider_id, model_id, is_active, secret_ref, privacy_acknowledged_at FROM model_provider_configs ORDER BY updated_at DESC;",
      },
      {
        title: "--- Indexed Workflow Packages ---",
        sql: "SELECT id, version, execution_mode, connectivity FROM workflow_packages ORDER BY id;",
      },
      {
        title: "--- Recent Executions (Last 10) ---",
        sql: "SELECT id, workflow_id, state, created_at, completed_at FROM executions ORDER BY created_at DESC LIMIT 10;",
      },
      {
        title: "--- Action Journal Summary ---",
        sql: "SELECT capability_id, effect_class, status, COUNT(*) AS count FROM action_journal GROUP BY capability_id, effect_class, status ORDER BY count DESC;",
      },
    ];

    console.log(`=== Database: ${dbPath} ===`);
    for (const section of sections) {
      console.log("");
      console.log(section.title);
      runCommand(sqlite3, ["-header", "-column", dbPath, section.sql], { env });
    }
    break;
  }
  case "dbeaver": {
    const dbeaverPath = resolveDbeaverBin();
    if (!dbeaverPath) {
      console.error("Error: DBeaver executable not found.");
      console.error(
        "Install DBeaver or set DBEAVER_BIN=/path/to/dbeaver."
      );
      process.exit(1);
    }
    const connSpec = `driver=sqlite|database=${dbPath}|name=DAP Orchestrator (Local)|openConsole=true|save=false`;
    console.log(`Launching DBeaver for: ${dbPath}`);
    spawnDetached(dbeaverPath, ["-con", connSpec], { env });
    break;
  }
  default:
    console.error("Usage: node scripts/db.mjs [shell|inspect|dbeaver]");
    process.exit(1);
}
