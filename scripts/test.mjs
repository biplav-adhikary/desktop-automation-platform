#!/usr/bin/env node
import { ROOT_DIR, buildEnv, runCommand, runNodeScript } from "./lib/env.mjs";

const env = buildEnv();

console.log("==> Running Spring Boot orchestrator tests...");
runNodeScript("orchestrator.mjs", ["test"], { env });

console.log("==> Running Rust workspace unit tests and clippy...");
runCommand("cargo", ["test", "--workspace"], { cwd: ROOT_DIR, env });
runCommand(
  "cargo",
  ["clippy", "--workspace", "--all-targets", "--", "-D", "warnings"],
  { cwd: ROOT_DIR, env }
);

console.log("==> Running React + TypeScript tests and lint...");
runCommand("pnpm", ["--filter", "@dap/desktop", "test"], {
  cwd: ROOT_DIR,
  env,
});
runCommand("pnpm", ["--filter", "@dap/desktop", "lint"], {
  cwd: ROOT_DIR,
  env,
});
