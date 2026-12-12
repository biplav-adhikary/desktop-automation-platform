# Development Scripts (`scripts/`)

Cross-stack helper scripts invoked directly or through root `package.json`.

- [env.sh](./env.sh) — Shared environment bootstrap (`PATH` for `pnpm`/`cargo` and `JAVA_HOME` detection).
- [dev.sh](./dev.sh) — Builds the orchestrator JAR (unless `ORCHESTRATOR_DEV_URL` is set) and starts `tauri dev`.
- [orchestrator.sh](./orchestrator.sh) — Runs orchestrator `build`, `test`, `run`, `format`, or `format:check`.
- [build.sh](./build.sh) — Builds orchestrator JAR, React bundle, and Tauri Rust host.
- [test.sh](./test.sh) — Runs Java, Rust, and React/TypeScript test suites plus ESLint.
- [format.sh](./format.sh) — Applies or checks formatting (`--check`) across Java, Rust, and TypeScript.
- [db.sh](./db.sh) — Opens an interactive `sqlite3` shell (`shell`), prints a read-only summary (`inspect`), or launches DBeaver connected to local `orchestrator.db` (`dbeaver`).
