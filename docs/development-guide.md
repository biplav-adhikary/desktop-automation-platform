# Developer Guide

This guide explains which commands to run for each development workflow across the **React/TypeScript UI**, **Tauri 2 / Rust host**, and **Spring Boot orchestrator**.

## Quick Recommendation: Normal Development

For day-to-day full-stack work, run one command from the repository root:

```bash
pnpm dev
```

This builds the Spring Boot JAR, starts the Vite dev server (`http://127.0.0.1:1420`), launches the Tauri desktop window, and spawns the Spring Boot orchestrator on a free `127.0.0.1` port with a generated session token. Closing the app stops both Vite and the orchestrator.

---

## Command Matrix by Task

| What you are working on | Recommended command(s) | What runs |
| --- | --- | --- |
| Full app — **regular local dev (fast JVM)** | `pnpm dev` | Builds orchestrator JVM JAR (`~3s`) + starts Vite (`:1420`) + Tauri + Spring Boot on JVM (`ORCHESTRATOR_PREFER_JVM=1`) |
| Full app — **pre-release native AOT test** | `pnpm dev:native` | Compiles GraalVM CE native binary (`~75s`) + starts Vite + Tauri launching the native binary (`ORCHESTRATOR_BIN_PATH`) |
| React UI & Rust/Tauri changes (backend unchanged) | `pnpm dev:tauri` | Skips Maven rebuild; starts Vite + Tauri using latest built backend (automatically ignores stale dev native binary if JAR is newer) |
| Backend Java changes (fast iteration) | Terminal 1: `ORCHESTRATOR_SESSION_TOKEN=dev-token ./scripts/orchestrator.sh run`<br>Terminal 2: `ORCHESTRATOR_DEV_URL=http://127.0.0.1:8080 ORCHESTRATOR_SESSION_TOKEN=dev-token pnpm dev:tauri` | Runs Spring Boot directly via `./mvnw spring-boot:run` and attaches Tauri to it |
| React layout/CSS only (no Tauri or Java) | `pnpm dev:desktop` | Starts Vite (`http://127.0.0.1:1420`) in browser preview mode |
| Regular full build check (**JVM mode**) | `pnpm build` | Packages orchestrator JVM JAR, type-checks + builds Vite bundle, compiles Rust host |
| Pre-release full build (**GraalVM native**) | `pnpm build:native` | Compiles GraalVM AOT native binary + builds Vite bundle + compiles Rust host |
| Run all tests & ESLint | `pnpm test` | Runs Maven tests, `cargo test`, `vitest run`, and `eslint .` |
| Auto-format everything | `pnpm format` | Runs Spotless (Java), `cargo fmt` (Rust), and Prettier (TS/CSS/HTML) |
| Check formatting (CI-style) | `pnpm format:check` | Verifies Java, Rust, and frontend formatting without editing files |

---

## How Dev Processes & Ports Work

- **Development (`pnpm dev` / `pnpm dev:tauri`):**
  1. **Vite dev server** serves the React frontend at `http://127.0.0.1:1420` (started automatically by Tauri via `beforeDevCommand` in `apps/desktop/src-tauri/tauri.conf.json`).
  2. **Tauri host (Rust)** runs as a native macOS desktop window pointing at `http://127.0.0.1:1420` — it is not an HTTP server.
  3. **Spring Boot orchestrator** runs as a separate HTTP server on `127.0.0.1:<ephemeral-port>`, launched and health-monitored by Tauri.
- **Production bundle (`tauri build`):**
  - No Vite server runs. React assets are compiled into `apps/desktop/dist` and embedded inside the app bundle.
  - Only the Tauri desktop app and the Spring Boot orchestrator run.

---

## Per-Stack Commands (Independent Execution)

Each layer can be built, tested, and formatted independently:

### Frontend (`apps/desktop`)
```bash
pnpm --filter @dap/desktop dev           # Vite dev server only
pnpm --filter @dap/desktop build         # TypeScript check + Vite production bundle
pnpm --filter @dap/desktop test          # Vitest unit/component tests
pnpm --filter @dap/desktop lint          # ESLint
pnpm --filter @dap/desktop format        # Prettier write
pnpm --filter @dap/desktop format:check  # Prettier check
```

### Native Host (`apps/desktop/src-tauri`)
```bash
cd apps/desktop/src-tauri
cargo test                               # Rust unit tests
cargo clippy --all-targets -- -D warnings
cargo fmt -- --check
cargo build
```

### Orchestrator Backend (`services/orchestrator`)
Using the wrapper script (automatically sets `JAVA_HOME` / `GRAALVM_HOME` if unset):
```bash
./scripts/orchestrator.sh build          # Package JAR (skips tests)
./scripts/orchestrator.sh build-native   # Compile GraalVM CE AOT native binary (requires GraalVM)
./scripts/orchestrator.sh test           # Run JUnit + MockMvc tests
./scripts/orchestrator.sh run            # Run standalone with ephemeral session token
./scripts/orchestrator.sh format         # Apply Spotless formatting
./scripts/orchestrator.sh format:check   # Check Spotless formatting
```
Or directly inside `services/orchestrator/`:
```bash
cd services/orchestrator
./mvnw test
./mvnw package -DskipTests
./mvnw spotless:check
```

---

## Environment Variables

| Variable | Purpose |
| --- | --- |
| `ORCHESTRATOR_DEV_URL` | Optional loopback URL (e.g. `http://127.0.0.1:8080`) telling Tauri to attach to an already-running backend instead of spawning a JAR |
| `ORCHESTRATOR_SESSION_TOKEN` | Shared local session token checked in `X-Session-Token` on `/api/**` |
| `ORCHESTRATOR_JAR_PATH` | Optional explicit path to the orchestrator `.jar` for Tauri to launch (forces JVM mode) |
| `ORCHESTRATOR_BIN_PATH` | Optional explicit path to a compiled GraalVM native `orchestrator` binary for Tauri to launch |
| `ORCHESTRATOR_PREFER_JVM` | Set to `1` to force Tauri to launch `java -jar` even when a native binary exists in `services/orchestrator/target/` |
| `GRAALVM_HOME` | Optional GraalVM CE JDK home for `build-native` (auto-detected at `/opt/homebrew/opt/graalvm/libexec/graalvm.jdk/Contents/Home` on Apple Silicon) |
| `SERVER_ADDRESS` / `SERVER_PORT` | Overrides Spring Boot bind address/port (defaults: `127.0.0.1` and `8080` when run standalone) |
| `JAVA_HOME` | JDK path (auto-detected by `scripts/env.sh` and Rust if Temurin 25 is installed at the standard macOS path) |

---

## Recommended Pre-Commit Check

Before committing changes:

```bash
pnpm format:check && pnpm build && pnpm test
```
