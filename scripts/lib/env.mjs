import { spawn, spawnSync } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { fileURLToPath } from "node:url";

const LIB_DIR = path.dirname(fileURLToPath(import.meta.url));
export const SCRIPTS_DIR = path.resolve(LIB_DIR, "..");
export const ROOT_DIR = path.resolve(SCRIPTS_DIR, "..");
export const IS_WINDOWS = process.platform === "win32";
export const IS_MACOS = process.platform === "darwin";

function prependToPath(env, dir) {
  if (!dir || !fs.existsSync(dir)) return;
  const current = env.PATH || env.Path || "";
  const parts = current.split(path.delimiter).filter(Boolean);
  if (!parts.includes(dir)) {
    const next = [dir, ...parts].join(path.delimiter);
    env.PATH = next;
    if (IS_WINDOWS && "Path" in env) {
      env.Path = next;
    }
  }
}

export function buildEnv(extraEnv = {}) {
  const env = { ...process.env, ...extraEnv };
  const home = os.homedir();

  if (IS_MACOS) {
    prependToPath(env, path.join(home, "Library", "pnpm", "bin"));
  }
  prependToPath(env, path.join(home, ".cargo", "bin"));

  if (!env.JAVA_HOME && IS_MACOS) {
    const temurin25 =
      "/Library/Java/JavaVirtualMachines/temurin-25.jdk/Contents/Home";
    if (fs.existsSync(temurin25)) {
      env.JAVA_HOME = temurin25;
    } else if (fs.existsSync("/usr/libexec/java_home")) {
      const res = spawnSync("/usr/libexec/java_home", [], {
        encoding: "utf8",
      });
      if (res.status === 0 && res.stdout.trim()) {
        env.JAVA_HOME = res.stdout.trim();
      }
    }
  }

  if (!env.JAVA_HOME && IS_WINDOWS) {
    const programFiles = env.ProgramFiles || "C:\\Program Files";
    const vendorRoots = [
      path.join(programFiles, "Eclipse Adoptium"),
      path.join(programFiles, "Microsoft"),
    ];
    for (const root of vendorRoots) {
      if (!fs.existsSync(root)) continue;
      const jdks = fs
        .readdirSync(root)
        .filter((name) => name.toLowerCase().startsWith("jdk-"))
        .sort()
        .reverse();
      for (const jdk of jdks) {
        const candidate = path.join(root, jdk);
        if (fs.existsSync(path.join(candidate, "bin", "java.exe"))) {
          env.JAVA_HOME = candidate;
          break;
        }
      }
      if (env.JAVA_HOME) break;
    }
  }

  if (env.JAVA_HOME) {
    prependToPath(env, path.join(env.JAVA_HOME, "bin"));
  }

  return env;
}

export function findExecutable(name, env = process.env) {
  if (!name) return null;
  if (path.isAbsolute(name) || name.includes(path.sep)) {
    return fs.existsSync(name) ? name : null;
  }

  const pathVar = env.PATH || env.Path || "";
  const dirs = pathVar.split(path.delimiter).filter(Boolean);
  const extensions = IS_WINDOWS
    ? (env.PATHEXT || ".COM;.EXE;.BAT;.CMD")
        .split(";")
        .filter(Boolean)
        .map((ext) => ext.toLowerCase())
    : [""];

  const hasExt = IS_WINDOWS && path.extname(name) !== "";
  const candidates = hasExt ? [""] : extensions;

  for (const dir of dirs) {
    for (const ext of candidates) {
      const fullPath = path.join(dir, `${name}${ext}`);
      try {
        const stat = fs.statSync(fullPath);
        if (stat.isFile()) {
          if (!IS_WINDOWS) {
            fs.accessSync(fullPath, fs.constants.X_OK);
          }
          return fullPath;
        }
      } catch {
        // Continue searching PATH
      }
    }
  }
  return null;
}

export function runCommand(cmd, args = [], options = {}) {
  const { cwd = ROOT_DIR, env = buildEnv(), allowFailure = false } = options;

  // On Windows, .cmd/.bat scripts (like pnpm.cmd, mvnw.cmd) require shell execution.
  const needsShell = IS_WINDOWS && !cmd.toLowerCase().endsWith(".exe");

  const result = spawnSync(cmd, args, {
    cwd,
    env,
    stdio: "inherit",
    shell: needsShell,
  });

  if (result.error) {
    console.error(`Failed to run '${cmd}': ${result.error.message}`);
    process.exit(1);
  }

  const code = result.status ?? 1;
  if (code !== 0 && !allowFailure) {
    process.exit(code);
  }
  return code;
}

export function runNodeScript(scriptFile, args = [], options = {}) {
  const scriptPath = path.join(SCRIPTS_DIR, scriptFile);
  return runCommand(process.execPath, [scriptPath, ...args], options);
}

export function spawnDetached(cmd, args = [], options = {}) {
  const { cwd = ROOT_DIR, env = buildEnv() } = options;
  const child = spawn(cmd, args, {
    cwd,
    env,
    detached: true,
    stdio: "ignore",
  });
  child.unref();
}

export function getOrchestratorBinaryPath() {
  const binName = IS_WINDOWS ? "orchestrator.exe" : "orchestrator";
  return path.join(ROOT_DIR, "services", "orchestrator", "target", binName);
}

export function getPathSizeBytes(targetPath) {
  const stat = fs.lstatSync(targetPath);
  if (!stat.isDirectory()) {
    return stat.size;
  }
  let total = 0;
  for (const entry of fs.readdirSync(targetPath)) {
    total += getPathSizeBytes(path.join(targetPath, entry));
  }
  return total;
}

export function formatBytes(bytes) {
  const units = ["B", "KiB", "MiB", "GiB"];
  let value = bytes;
  let idx = 0;
  while (value >= 1024 && idx < units.length - 1) {
    value /= 1024;
    idx += 1;
  }
  return `${value.toFixed(idx === 0 ? 0 : 1)} ${units[idx]}`;
}
