#!/usr/bin/env node
import path from "node:path";
import { ROOT_DIR, buildEnv, runCommand, runNodeScript } from "./lib/env.mjs";

const mode = process.argv[2] === "--native" ? "native" : "jvm";
const env = buildEnv();

if (mode === "native") {
  console.log(
    "==> Building Spring Boot orchestrator (GraalVM AOT native binary)..."
  );
  runNodeScript("orchestrator.mjs", ["build-native"], { env });
} else {
  console.log("==> Building Spring Boot orchestrator (JVM JAR)...");
  runNodeScript("orchestrator.mjs", ["build"], { env });
}

console.log("==> Building React + TypeScript desktop UI...");
runCommand("pnpm", ["--filter", "@dap/desktop", "build"], {
  cwd: ROOT_DIR,
  env,
});

console.log("==> Building Tauri Rust host...");
runCommand("cargo", ["build"], {
  cwd: path.join(ROOT_DIR, "apps", "desktop", "src-tauri"),
  env,
});
