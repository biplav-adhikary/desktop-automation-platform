#!/usr/bin/env node
import {
  ROOT_DIR,
  buildEnv,
  getOrchestratorBinaryPath,
  runCommand,
  runNodeScript,
} from "./lib/env.mjs";

const mode = process.argv[2] === "--native" ? "native" : "jvm";
const env = buildEnv();

if (!env.ORCHESTRATOR_DEV_URL) {
  if (mode === "native") {
    console.log(
      "Building GraalVM AOT native orchestrator binary for Tauri-managed startup..."
    );
    runNodeScript("orchestrator.mjs", ["build-native"], { env });
    env.ORCHESTRATOR_BIN_PATH = getOrchestratorBinaryPath();
  } else {
    console.log("Building orchestrator JVM JAR for fast local development...");
    runNodeScript("orchestrator.mjs", ["build"], { env });
    env.ORCHESTRATOR_PREFER_JVM = "1";
  }
}

if (!env.ORCHESTRATOR_LLM_LOG_PROMPTS) {
  env.ORCHESTRATOR_LLM_LOG_PROMPTS = "true";
}

runCommand("pnpm", ["--filter", "@dap/desktop", "tauri", "dev"], {
  cwd: ROOT_DIR,
  env,
});
