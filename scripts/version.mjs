#!/usr/bin/env node
import fs from "node:fs";
import path from "node:path";
import { ROOT_DIR } from "./lib/env.mjs";

const action = process.argv[2] || "check";
const rawArg = (process.argv[3] || "").trim().replace(/^v/, "");

const semverRegex = /^\d+\.\d+\.\d+(?:-[0-9A-Za-z.-]+)?$/;

const manifests = [
  {
    label: "package.json",
    file: path.join(ROOT_DIR, "package.json"),
    type: "json",
  },
  {
    label: "apps/desktop/package.json",
    file: path.join(ROOT_DIR, "apps", "desktop", "package.json"),
    type: "json",
  },
  {
    label: "apps/desktop/src-tauri/tauri.conf.json",
    file: path.join(ROOT_DIR, "apps", "desktop", "src-tauri", "tauri.conf.json"),
    type: "json",
  },
  {
    label: "apps/desktop/src-tauri/Cargo.toml",
    file: path.join(ROOT_DIR, "apps", "desktop", "src-tauri", "Cargo.toml"),
    type: "cargo",
  },
  {
    label: "crates/native-interaction/Cargo.toml",
    file: path.join(ROOT_DIR, "crates", "native-interaction", "Cargo.toml"),
    type: "cargo",
  },
  {
    label: "services/orchestrator/pom.xml",
    file: path.join(ROOT_DIR, "services", "orchestrator", "pom.xml"),
    type: "pom",
  },
  {
    label: "services/orchestrator/src/main/resources/application.yml",
    file: path.join(
      ROOT_DIR,
      "services",
      "orchestrator",
      "src",
      "main",
      "resources",
      "application.yml"
    ),
    type: "yaml",
  },
];

function readVersion(entry) {
  const content = fs.readFileSync(entry.file, "utf8");
  if (entry.type === "json") {
    return JSON.parse(content).version;
  }
  if (entry.type === "cargo") {
    const match = content.match(/\[package\][\s\S]*?^version\s*=\s*"([^"]+)"/m);
    if (!match) {
      throw new Error(`Could not locate [package] version in ${entry.label}`);
    }
    return match[1];
  }
  if (entry.type === "pom") {
    const match = content.match(
      /(<artifactId>orchestrator<\/artifactId>\s*\r?\n\s*<version>)([^<]+)(<\/version>)/
    );
    if (!match) {
      throw new Error(`Could not locate orchestrator <version> in ${entry.label}`);
    }
    return match[2];
  }
  if (entry.type === "yaml") {
    const match = content.match(/(^orchestrator:\s*\r?\n\s*version:\s*)([^\s#]+)/m);
    if (!match) {
      throw new Error(
        `Could not locate orchestrator.version in ${entry.label}`
      );
    }
    return match[2];
  }
  throw new Error(`Unknown manifest type: ${entry.type}`);
}

function writeVersion(entry, nextVersion) {
  const content = fs.readFileSync(entry.file, "utf8");
  if (entry.type === "json") {
    const updated = content.replace(
      /("version"\s*:\s*")([^"]+)(")/,
      `$1${nextVersion}$3`
    );
    if (updated === content && readVersion(entry) !== nextVersion) {
      throw new Error(`Failed to update version in ${entry.label}`);
    }
    fs.writeFileSync(entry.file, updated, "utf8");
    return;
  }
  if (entry.type === "cargo") {
    const updated = content.replace(
      /(\[package\][\s\S]*?^version\s*=\s*")([^"]+)(")/m,
      `$1${nextVersion}$3`
    );
    if (updated === content && readVersion(entry) !== nextVersion) {
      throw new Error(`Failed to update version in ${entry.label}`);
    }
    fs.writeFileSync(entry.file, updated, "utf8");
    return;
  }
  if (entry.type === "pom") {
    const updated = content.replace(
      /(<artifactId>orchestrator<\/artifactId>\s*\r?\n\s*<version>)([^<]+)(<\/version>)/,
      `$1${nextVersion}$3`
    );
    if (updated === content && readVersion(entry) !== nextVersion) {
      throw new Error(`Failed to update version in ${entry.label}`);
    }
    fs.writeFileSync(entry.file, updated, "utf8");
    return;
  }
  if (entry.type === "yaml") {
    const updated = content.replace(
      /(^orchestrator:\s*\r?\n\s*version:\s*)([^\s#]+)/m,
      `$1${nextVersion}`
    );
    if (updated === content && readVersion(entry) !== nextVersion) {
      throw new Error(`Failed to update version in ${entry.label}`);
    }
    fs.writeFileSync(entry.file, updated, "utf8");
    return;
  }
}

if (action === "print") {
  const tauriManifest = manifests.find(
    (m) => m.label === "apps/desktop/src-tauri/tauri.conf.json"
  );
  console.log(readVersion(tauriManifest));
  process.exit(0);
}

if (action === "check") {
  const results = manifests.map((m) => ({
    label: m.label,
    version: readVersion(m),
  }));
  const expected = rawArg || results[0].version;

  if (!semverRegex.test(expected)) {
    console.error(
      `Error: Expected version '${expected}' is not valid SemVer (X.Y.Z).`
    );
    process.exit(1);
  }

  let ok = true;
  for (const row of results) {
    const matches = row.version === expected;
    if (!matches) ok = false;
    const mark = matches ? "OK  " : "DIFF";
    console.log(`  [${mark}] ${row.label.padEnd(42)} ${row.version}`);
  }

  if (!ok) {
    console.error(
      `\nVersion mismatch detected (expected '${expected}'). Run 'node scripts/version.mjs set ${expected}' to align all manifests.`
    );
    process.exit(1);
  }

  console.log(`\nAll ${results.length} manifests match version ${expected}.`);
  process.exit(0);
}

if (action === "set") {
  if (!rawArg || !semverRegex.test(rawArg)) {
    console.error(
      `Usage: node scripts/version.mjs set <X.Y.Z> (got '${rawArg || ""}')`
    );
    process.exit(1);
  }

  for (const entry of manifests) {
    writeVersion(entry, rawArg);
    console.log(`  [SET] ${entry.label.padEnd(42)} -> ${rawArg}`);
  }
  console.log(`\nUpdated all ${manifests.length} manifests to ${rawArg}.`);
  process.exit(0);
}

console.error("Usage: node scripts/version.mjs {check [X.Y.Z]|set <X.Y.Z>|print}");
process.exit(1);
