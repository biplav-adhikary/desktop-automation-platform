#!/usr/bin/env node
import { ROOT_DIR, buildEnv, runCommand, runNodeScript } from "./lib/env.mjs";

const checkOnly = process.argv[2] === "--check";
const env = buildEnv();

if (checkOnly) {
  runNodeScript("orchestrator.mjs", ["format:check"], { env });
  runCommand("cargo", ["fmt", "--all", "--", "--check"], {
    cwd: ROOT_DIR,
    env,
  });
  runCommand("pnpm", ["--filter", "@dap/desktop", "format:check"], {
    cwd: ROOT_DIR,
    env,
  });
} else {
  runNodeScript("orchestrator.mjs", ["format"], { env });
  runCommand("cargo", ["fmt", "--all"], { cwd: ROOT_DIR, env });
  runCommand("pnpm", ["--filter", "@dap/desktop", "format"], {
    cwd: ROOT_DIR,
    env,
  });
}
