# Development Scripts (`scripts/`)

Cross-stack helper scripts invoked directly or through root `package.json`.

- [env.sh](./env.sh) — Shared environment bootstrap (`PATH` for `pnpm`/`cargo` and `JAVA_HOME` detection).
- [dev.sh](./dev.sh) — Builds the orchestrator (JVM JAR by default, or GraalVM native binary with `--native`) and starts `tauri dev`.
- [orchestrator.sh](./orchestrator.sh) — Runs orchestrator `build`, `build-native`, `test`, `run`, `format`, or `format:check`.
- [build.sh](./build.sh) — Builds orchestrator (JVM or `--native`), React bundle, and Tauri Rust host.
- [package.sh](./package.sh) — Compiles GraalVM AOT `orchestrator` native binary (stripping non-global debug symbols by default on macOS), builds React production assets, and bundles standalone macOS `.app` / `.dmg` via `tauri.native.conf.json`.
- [version.sh](./version.sh) — Checks (`check [X.Y.Z]`), prints (`print`), or atomically bumps (`set <X.Y.Z>`) the SemVer version across all 6 polyglot manifests (`package.json`, `apps/desktop/package.json`, `tauri.conf.json`, both `Cargo.toml` files, and `services/orchestrator/pom.xml`).
- [smoke-test-native.sh](./smoke-test-native.sh) — Launches the compiled GraalVM native `orchestrator` binary against a temporary SQLite DB and ephemeral `127.0.0.1` port to verify `/api/v1/health`, `401` auth rejection, 4-workflow catalog indexing, and `/api/v1/system/logging`.
- [test.sh](./test.sh) — Runs Java, Rust, and React/TypeScript test suites plus ESLint.
- [format.sh](./format.sh) — Applies or checks formatting (`--check`) across Java, Rust, and TypeScript.
- [db.sh](./db.sh) — Opens an interactive `sqlite3` shell (`shell`), prints a read-only summary (`inspect`), or launches DBeaver connected to local `orchestrator.db` (`dbeaver`).
