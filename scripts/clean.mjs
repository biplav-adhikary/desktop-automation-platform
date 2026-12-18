#!/usr/bin/env node
import fs from "node:fs";
import path from "node:path";
import { ROOT_DIR, formatBytes, getPathSizeBytes } from "./lib/env.mjs";

const args = new Set(process.argv.slice(2));
const dryRun = args.has("--dry-run");
const rustOnly = args.has("--rust");
const pruneOnly = args.has("--prune");

if (args.has("--help") || args.has("-h")) {
  console.log(`Usage: node scripts/clean.mjs [--prune | --rust] [--dry-run]

Modes:
  (default)   Remove all build outputs and caches (Rust, Java, Vite). Keeps node_modules/.
  --rust      Remove only Rust target/ directories (root + orphaned nested targets).
  --prune     Remove orphaned nested Rust targets, incremental caches, and temp dirs while
              keeping compiled Cargo dependencies intact for fast rebuilds.
  --dry-run   Report paths and sizes without deleting anything.`);
  process.exit(0);
}

const PRUNE_TARGETS = [
  "apps/desktop/src-tauri/target",
  "crates/native-interaction/target",
  "target/debug/incremental",
  "target/tmp",
  "apps/desktop/node_modules/.vite",
  "apps/desktop/node_modules/.vite-temp",
];

const RUST_TARGETS = [
  "target",
  "apps/desktop/src-tauri/target",
  "crates/native-interaction/target",
];

const ALL_TARGETS = [
  "target",
  "apps/desktop/src-tauri/target",
  "crates/native-interaction/target",
  "services/orchestrator/target",
  "apps/desktop/dist",
  "apps/desktop/node_modules/.vite",
  "apps/desktop/node_modules/.vite-temp",
];

const targets = pruneOnly
  ? PRUNE_TARGETS
  : rustOnly
    ? RUST_TARGETS
    : ALL_TARGETS;

const modeLabel = pruneOnly ? "prune" : rustOnly ? "rust" : "all";
console.log(
  `==> Cleaning workspace build artifacts (mode: ${modeLabel}${dryRun ? ", dry-run" : ""})...`
);

let totalBytes = 0;
let removedCount = 0;

for (const relPath of targets) {
  const fullPath = path.join(ROOT_DIR, relPath);
  if (!fs.existsSync(fullPath)) {
    continue;
  }

  let sizeBytes = 0;
  try {
    sizeBytes = getPathSizeBytes(fullPath);
  } catch {
    // Ignore transient unreadable entries
  }

  const verb = dryRun ? "Would remove" : "Removing";
  console.log(`  ${verb} ${relPath} (${formatBytes(sizeBytes)})`);

  if (!dryRun) {
    fs.rmSync(fullPath, {
      recursive: true,
      force: true,
      maxRetries: 5,
      retryDelay: 200,
    });
  }

  totalBytes += sizeBytes;
  removedCount += 1;
}

if (removedCount === 0) {
  console.log("==> Nothing to clean.");
} else {
  const summaryVerb = dryRun ? "Would reclaim" : "Reclaimed";
  console.log(
    `==> ${summaryVerb} ~${formatBytes(totalBytes)} across ${removedCount} path(s).`
  );
}
