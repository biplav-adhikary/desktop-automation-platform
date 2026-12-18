#!/usr/bin/env node
import { spawn, spawnSync } from "node:child_process";
import crypto from "node:crypto";
import fs from "node:fs";
import net from "node:net";
import os from "node:os";
import path from "node:path";
import { IS_WINDOWS, ROOT_DIR, getOrchestratorBinaryPath } from "./lib/env.mjs";

function allocatePort() {
  return new Promise((resolve, reject) => {
    const srv = net.createServer();
    srv.on("error", reject);
    srv.listen(0, "127.0.0.1", () => {
      const addr = srv.address();
      const port = typeof addr === "object" && addr ? addr.port : 0;
      srv.close(() => resolve(port));
    });
  });
}

function sleep(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

function terminateChild(child) {
  if (!child || child.exitCode !== null) return;
  try {
    child.kill();
  } catch {
    // Ignore if already exited
  }
  if (IS_WINDOWS && child.pid) {
    spawnSync("taskkill", ["/F", "/T", "/PID", String(child.pid)], {
      stdio: "ignore",
    });
  }
}

async function main() {
  const nativeBin = process.argv[2]
    ? path.resolve(process.argv[2])
    : getOrchestratorBinaryPath();

  if (!fs.existsSync(nativeBin)) {
    console.error(`Error: Native orchestrator binary not found at '${nativeBin}'.`);
    console.error(
      "Build it first via 'pnpm build:orchestrator:native' (or 'node scripts/orchestrator.mjs build-native')."
    );
    process.exit(1);
  }

  const port = await allocatePort();
  const sessionToken = crypto.randomBytes(32).toString("hex");
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "dap-native-smoke-"));
  const dbPath = path.join(tmpDir, "smoke.db");
  const logPath = path.join(tmpDir, "orchestrator-smoke.log");
  const workflowsDir = path.join(ROOT_DIR, "workflows");

  const stdoutChunks = [];
  const stderrChunks = [];

  console.log(
    `==> Starting GraalVM native orchestrator smoke test on 127.0.0.1:${port}...`
  );
  const startMs = Date.now();

  const child = spawn(nativeBin, [], {
    env: {
      ...process.env,
      SERVER_ADDRESS: "127.0.0.1",
      SERVER_PORT: String(port),
      ORCHESTRATOR_SESSION_TOKEN: sessionToken,
      ORCHESTRATOR_REQUIRE_SESSION_TOKEN: "true",
      ORCHESTRATOR_DB_PATH: dbPath,
      ORCHESTRATOR_WORKFLOWS_DIR: workflowsDir,
      ORCHESTRATOR_LOG_FILE: logPath,
      ORCHESTRATOR_BANNER_MODE: "off",
    },
    stdio: ["ignore", "pipe", "pipe"],
  });

  child.stdout.on("data", (chunk) => stdoutChunks.push(chunk));
  child.stderr.on("data", (chunk) => stderrChunks.push(chunk));

  const dumpLogs = () => {
    const stderrText = Buffer.concat(stderrChunks).toString("utf8").trim();
    const stdoutText = Buffer.concat(stdoutChunks).toString("utf8").trim();
    if (stderrText) console.error(stderrText);
    if (stdoutText) console.error(stdoutText);
  };

  try {
    const baseUrl = `http://127.0.0.1:${port}`;
    const authHeaders = { "X-Session-Token": sessionToken };

    let ready = false;
    for (let attempt = 0; attempt < 80; attempt += 1) {
      if (child.exitCode !== null) {
        console.error(
          `Error: Native orchestrator exited prematurely during startup (code ${child.exitCode}).`
        );
        dumpLogs();
        process.exit(1);
      }
      try {
        const res = await fetch(`${baseUrl}/api/v1/health`, {
          headers: authHeaders,
        });
        if (res.ok) {
          ready = true;
          break;
        }
      } catch {
        // Not listening yet
      }
      await sleep(250);
    }

    if (!ready) {
      console.error("Error: Native orchestrator did not become healthy within 20s.");
      dumpLogs();
      process.exit(1);
    }

    const bootMs = Date.now() - startMs;
    console.log(`  [OK] GET /api/v1/health responded 200 in ${bootMs}ms`);

    const unauthRes = await fetch(`${baseUrl}/api/v1/workflows`);
    if (unauthRes.status !== 401) {
      console.error(
        `Error: Expected 401 for unauthenticated /api/v1/workflows, got ${unauthRes.status}`
      );
      process.exit(1);
    }
    console.log("  [OK] Unauthenticated GET /api/v1/workflows rejected with 401");

    const wfRes = await fetch(`${baseUrl}/api/v1/workflows`, {
      headers: authHeaders,
    });
    if (!wfRes.ok) {
      console.error(
        `Error: Authenticated /api/v1/workflows failed with ${wfRes.status}`
      );
      process.exit(1);
    }
    const payload = await wfRes.json();
    const items = Array.isArray(payload) ? payload : payload.workflows || [];
    const ids = new Set(items.map((w) => w.id));
    const expected = [
      "folder-audit",
      "workspace-organizer",
      "document-finder",
      "ai-folder-organizer",
      "compare-and-decide",
    ];
    const missing = expected.filter((id) => !ids.has(id));
    if (missing.length > 0) {
      console.error(
        "Missing built-in workflows in native binary response:",
        missing
      );
      process.exit(1);
    }
    console.log(
      `  [OK] Authenticated GET /api/v1/workflows indexed ${items.length} built-in workflows: ${expected.join(", ")}`
    );

    const logRes = await fetch(`${baseUrl}/api/v1/system/logging`, {
      headers: authHeaders,
    });
    if (!logRes.ok) {
      console.error(
        `Error: Authenticated /api/v1/system/logging failed with ${logRes.status}`
      );
      process.exit(1);
    }
    console.log("  [OK] Authenticated GET /api/v1/system/logging responded 200");
    console.log("==> Native orchestrator smoke test passed!");
  } finally {
    terminateChild(child);
    await new Promise((resolve) => {
      if (child.exitCode !== null) return resolve();
      child.once("exit", resolve);
      setTimeout(resolve, 2000);
    });
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
