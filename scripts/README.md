# Development Scripts (`scripts/`)

Cross-platform Node.js (`.mjs`, zero external dependencies) helper scripts invoked directly (`node scripts/<name>.mjs`) or through root `package.json`. They run natively on macOS, Linux, and Windows (PowerShell, `cmd.exe`, or Git Bash).

- [lib/env.mjs](./lib/env.mjs) — Shared cross-platform environment bootstrap (`PATH` for `pnpm`/`cargo`, `JAVA_HOME` detection, executable lookup, subprocess runner, and bundle size formatting).
- [dev.mjs](./dev.mjs) — Builds the orchestrator (JVM JAR by default, or GraalVM native binary with `--native`) and starts `tauri dev`.
- [orchestrator.mjs](./orchestrator.mjs) — Runs orchestrator `build`, `build-native`, `test`, `run`, `format`, or `format:check` via `mvnw` / `mvnw.cmd`.
- [build.mjs](./build.mjs) — Builds orchestrator (JVM or `--native`), React bundle, and Tauri Rust host.
- [package.mjs](./package.mjs) — Compiles GraalVM AOT `orchestrator` native binary (stripping non-global debug symbols by default on macOS), builds React production assets, and bundles standalone installers via `tauri.native.conf.json` (macOS/Linux) or `tauri.native.windows.conf.json` (Windows).
- [version.mjs](./version.mjs) — Checks (`check [X.Y.Z]`), prints (`print`), or atomically bumps (`set <X.Y.Z>`) the SemVer version across all 6 polyglot manifests (`package.json`, `apps/desktop/package.json`, `tauri.conf.json`, both `Cargo.toml` files, and `services/orchestrator/pom.xml`).
- [smoke-test-native.mjs](./smoke-test-native.mjs) — Launches the compiled GraalVM native `orchestrator` (`orchestrator.exe` on Windows) binary against a temporary SQLite DB and ephemeral `127.0.0.1` port to verify `/api/v1/health`, `401` auth rejection, 4-workflow catalog indexing, and `/api/v1/system/logging`.
- [test.mjs](./test.mjs) — Runs Java, Rust, and React/TypeScript test suites plus Clippy and ESLint.
- [format.mjs](./format.mjs) — Applies or checks formatting (`--check`) across Java, Rust, and TypeScript.
- [db.mjs](./db.mjs) — Opens an interactive `sqlite3` shell (`shell`), prints a read-only summary (`inspect`), or launches DBeaver connected to local `orchestrator.db` (`dbeaver`) across macOS, Linux, and Windows.
- [clean.mjs](./clean.mjs) — Cleans workspace build artifacts and caches (full build clean by default, `--rust` for Rust `target/` dirs only, `--prune` for orphaned targets and incremental/temp caches, `--dry-run` to preview).
