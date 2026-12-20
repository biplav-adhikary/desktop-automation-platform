#!/usr/bin/env node
import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";
import {
  IS_MACOS,
  IS_WINDOWS,
  ROOT_DIR,
  buildEnv,
  findExecutable,
  runCommand,
} from "./lib/env.mjs";

const orchestratorDir = path.join(ROOT_DIR, "services", "orchestrator");
const mvnw = IS_WINDOWS
  ? path.join(orchestratorDir, "mvnw.cmd")
  : path.join(orchestratorDir, "mvnw");

const action = process.argv[2] || "build";
const env = buildEnv();

function resolveGraalvmEnv(baseEnv) {
  const nextEnv = { ...baseEnv };
  const nativeImageName = IS_WINDOWS ? "native-image.cmd" : "native-image";

  if (!nextEnv.GRAALVM_HOME && IS_MACOS) {
    const macCandidates = [
      "/opt/homebrew/opt/graalvm/libexec/graalvm.jdk/Contents/Home",
      "/usr/local/opt/graalvm/libexec/graalvm.jdk/Contents/Home",
    ];
    for (const candidate of macCandidates) {
      if (fs.existsSync(path.join(candidate, "bin", nativeImageName))) {
        nextEnv.GRAALVM_HOME = candidate;
        break;
      }
    }
  }

  if (!nextEnv.GRAALVM_HOME && IS_WINDOWS) {
    const graalRoot = path.join(
      nextEnv.ProgramFiles || "C:\\Program Files",
      "GraalVM"
    );
    if (fs.existsSync(graalRoot)) {
      const entries = fs.readdirSync(graalRoot).sort().reverse();
      for (const entry of entries) {
        const candidate = path.join(graalRoot, entry);
        if (
          fs.existsSync(path.join(candidate, "bin", "native-image.cmd")) ||
          fs.existsSync(path.join(candidate, "bin", "native-image.exe"))
        ) {
          nextEnv.GRAALVM_HOME = candidate;
          break;
        }
      }
    }
  }

  if (nextEnv.GRAALVM_HOME) {
    const binDir = path.join(nextEnv.GRAALVM_HOME, "bin");
    if (
      fs.existsSync(path.join(binDir, nativeImageName)) ||
      fs.existsSync(path.join(binDir, "native-image.exe"))
    ) {
      nextEnv.JAVA_HOME = nextEnv.GRAALVM_HOME;
      const currentPath = nextEnv.PATH || nextEnv.Path || "";
      const updatedPath = `${binDir}${path.delimiter}${currentPath}`;
      nextEnv.PATH = updatedPath;
      if (IS_WINDOWS && "Path" in nextEnv) {
        nextEnv.Path = updatedPath;
      }
    }
  }

  if (!findExecutable("native-image", nextEnv)) {
    console.error(
      "GraalVM native-image not found. Set GRAALVM_HOME or install GraalVM CE (e.g. 'brew install graalvm' on macOS or GraalVM CE JDK 25 on Windows/Linux)."
    );
    process.exit(1);
  }

  return nextEnv;
}

switch (action) {
  case "build":
    runCommand(mvnw, ["package", "-DskipTests"], { cwd: orchestratorDir, env });
    break;
  case "build-native": {
    const graalEnv = resolveGraalvmEnv(env);
    runCommand(mvnw, ["-Pnative", "native:compile", "-DskipTests"], {
      cwd: orchestratorDir,
      env: graalEnv,
    });
    break;
  }
  case "test":
    runCommand(mvnw, ["test"], { cwd: orchestratorDir, env });
    break;
  case "run": {
    const runEnv = { ...env };
    if (!runEnv.ORCHESTRATOR_SESSION_TOKEN) {
      runEnv.ORCHESTRATOR_SESSION_TOKEN = crypto.randomBytes(32).toString("hex");
      console.log(
        "Generated ephemeral ORCHESTRATOR_SESSION_TOKEN for standalone run."
      );
    }
    runCommand(mvnw, ["spring-boot:run"], {
      cwd: orchestratorDir,
      env: runEnv,
    });
    break;
  }
  case "format":
    runCommand(mvnw, ["spotless:apply"], { cwd: orchestratorDir, env });
    break;
  case "format:check":
    runCommand(mvnw, ["spotless:check"], { cwd: orchestratorDir, env });
    break;
  default:
    console.error(
      "Usage: node scripts/orchestrator.mjs {build|build-native|test|run|format|format:check}"
    );
    process.exit(1);
}
