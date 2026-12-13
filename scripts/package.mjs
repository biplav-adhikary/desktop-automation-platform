#!/usr/bin/env node
import fs from "node:fs";
import path from "node:path";
import {
  IS_MACOS,
  IS_WINDOWS,
  ROOT_DIR,
  buildEnv,
  findExecutable,
  formatBytes,
  getOrchestratorBinaryPath,
  getPathSizeBytes,
  runCommand,
  runNodeScript,
} from "./lib/env.mjs";

const args = process.argv.slice(2);
let skipOrchestrator = false;
let stripNative = true;
let bundles = "";
let target = "";

for (let i = 0; i < args.length; i += 1) {
  const arg = args[i];
  if (arg === "--skip-orchestrator") {
    skipOrchestrator = true;
  } else if (arg === "--no-strip") {
    stripNative = false;
  } else if (arg === "--bundles") {
    bundles = args[i + 1] || "";
    i += 1;
  } else if (arg === "--target") {
    target = args[i + 1] || "";
    i += 1;
  } else if (arg === "-h" || arg === "--help") {
    console.log(
      "Usage: node scripts/package.mjs [--bundles app|dmg|app,dmg|nsis,msi] [--target <rust-triple>] [--skip-orchestrator] [--no-strip]"
    );
    process.exit(0);
  } else {
    console.error(`Unknown option: ${arg}`);
    process.exit(1);
  }
}

const env = buildEnv();
const nativeBin = getOrchestratorBinaryPath();

if (!skipOrchestrator || !fs.existsSync(nativeBin)) {
  console.log("==> [1/3] Compiling GraalVM CE AOT native orchestrator binary...");
  runNodeScript("orchestrator.mjs", ["build-native"], { env });
} else {
  console.log(
    `==> [1/3] Reusing compiled native orchestrator binary: ${nativeBin}`
  );
}

if (!fs.existsSync(nativeBin)) {
  console.error(`Error: Expected executable native binary at ${nativeBin}`);
  process.exit(1);
}

if (stripNative && IS_MACOS && findExecutable("strip", env)) {
  console.log(
    "==> Stripping non-global debug symbols from native orchestrator binary..."
  );
  runCommand("strip", ["-x", nativeBin], { env, allowFailure: true });
}

console.log("==> [2/3] Building production React + TypeScript bundle...");
runCommand("pnpm", ["--filter", "@dap/desktop", "build"], {
  cwd: ROOT_DIR,
  env,
});

const tauriConfig = IS_WINDOWS
  ? "src-tauri/tauri.native.windows.conf.json"
  : "src-tauri/tauri.native.conf.json";

console.log(
  `==> [3/3] Packaging standalone Tauri native bundle (${tauriConfig})...`
);
const tauriArgs = [
  "--filter",
  "@dap/desktop",
  "tauri",
  "build",
  "--config",
  tauriConfig,
];
if (bundles) {
  tauriArgs.push("--bundles", bundles);
}
if (target) {
  tauriArgs.push("--target", target);
}

runCommand("pnpm", tauriArgs, { cwd: ROOT_DIR, env });

const bundleDir = target
  ? path.join(ROOT_DIR, "target", target, "release", "bundle")
  : path.join(ROOT_DIR, "target", "release", "bundle");

console.log("");
console.log("==========================================================");
console.log(" Native Bundle Ready");
console.log("==========================================================");

const reportDirs = [
  { sub: "macos", ext: ".app" },
  { sub: "dmg", ext: ".dmg" },
  { sub: "nsis", ext: ".exe" },
  { sub: "msi", ext: ".msi" },
];

for (const { sub, ext } of reportDirs) {
  const dir = path.join(bundleDir, sub);
  if (!fs.existsSync(dir)) continue;
  for (const entry of fs.readdirSync(dir)) {
    if (!entry.toLowerCase().endsWith(ext)) continue;
    const fullPath = path.join(dir, entry);
    const size = formatBytes(getPathSizeBytes(fullPath));
    console.log(`  ${size.padStart(10)}  ${fullPath}`);
  }
}

console.log(`Bundle output directory: ${bundleDir}`);
