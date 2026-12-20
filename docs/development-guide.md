# Developer & Packaging Guide

This guide covers every command for local development, testing, database inspection, GraalVM AOT native compilation, and standalone `.app` / `.dmg` packaging across **React + TypeScript**, **Tauri 2 + Rust**, and **Spring Boot 4 + GraalVM**.

---

## Quick Recommendation: Day-to-Day Development

For normal full-stack iteration, run one command from the repository root:

```bash
pnpm dev
```

This builds the Spring Boot JVM JAR (`~3s`), starts the Vite dev server (`http://127.0.0.1:1420`), launches the Tauri desktop window, and spawns the Spring Boot orchestrator on an ephemeral `127.0.0.1` loopback port with a per-launch cryptographic session token. Dev mode also enables clean LLM prompt/response console logging (`ORCHESTRATOR_LLM_LOG_PROMPTS=true`).

---

## Command Matrix by Task

| Task | Command | What Runs |
| --- | --- | --- |
| **Regular local dev (fast JVM)** | `pnpm dev` | Builds orchestrator JAR (`~3s`) + Vite (`:1420`) + Tauri + Spring Boot on JVM (`ORCHESTRATOR_PREFER_JVM=1`) |
| **Pre-release native AOT dev test** | `pnpm dev:native` | Compiles GraalVM CE native binary (`~75s`) + Vite + Tauri launching the native binary (`ORCHESTRATOR_BIN_PATH`) |
| **UI or Rust changes only** | `pnpm dev:tauri` | Skips Maven rebuild; launches Vite + Tauri using latest built backend |
| **Java backend fast iteration** | Terminal 1: `ORCHESTRATOR_SESSION_TOKEN=dev-token node scripts/orchestrator.mjs run`<br>Terminal 2: `ORCHESTRATOR_DEV_URL=http://127.0.0.1:8080 ORCHESTRATOR_SESSION_TOKEN=dev-token pnpm dev:tauri` | Runs Spring Boot via `spring-boot:run` and attaches Tauri to it |
| **React layout/CSS preview only** | `pnpm dev:desktop` | Starts Vite (`http://127.0.0.1:1420`) in browser preview mode |
| **Full build check (JVM)** | `pnpm build` | Builds orchestrator JAR + Vite bundle + Rust host |
| **Full build check (GraalVM AOT)** | `pnpm build:native` | Compiles GraalVM native binary + Vite bundle + Rust host |
| **Package standalone `.app`** | `pnpm package:app` | Compiles GraalVM native binary + Vite production bundle + bundles `.app` with embedded `orchestrator` & `workflows/` |
| **Package standalone `.app` + `.dmg`** | `pnpm package:native` | Full release packaging producing both macOS `.app` and `.dmg` installer |
| **Fast `.app` + `.dmg` re-bundle (reuse binary)** | `pnpm package:dmg:reuse` | Re-bundles `.app` + `.dmg` after UI/Rust edits without recompiling GraalVM native binary |
| **Fast `.app` re-bundle (reuse binary)** | `pnpm package:app:reuse` | Re-bundles `.app` after UI/Rust edits without recompiling GraalVM native binary |
| **Smoke-test GraalVM native binary** | `pnpm test:native-smoke` | Boots compiled `orchestrator` native binary on a temp DB + loopback port and verifies health, auth, & workflows |
| **Check / bump release version** | `pnpm version:check` / `pnpm version:set 0.2.0` | Verifies or aligns SemVer across all 6 JS, Rust, Tauri, and Maven manifests |
| **Run all tests & ESLint** | `pnpm test` | Runs Maven tests, `cargo test`, `vitest run`, and `eslint .` |
| **Auto-format all stacks** | `pnpm format` | Runs Spotless (Java), `cargo fmt` (Rust), and Prettier (TS/CSS/HTML) |
| **Verify formatting (CI)** | `pnpm format:check` | Checks Java, Rust, and frontend formatting without editing |
| **Inspect local SQLite DB** | `pnpm db:inspect` / `pnpm db:shell` / `pnpm db:dbeaver` | Summarizes tables, opens `sqlite3` CLI, or launches DBeaver on `orchestrator.db` |

---

## Standalone Native Packaging & Release Guide

### How Bundled Native Mode Works
When packaged via `pnpm package:native` or `pnpm package:app`:
1. `scripts/package.mjs` compiles `services/orchestrator/target/orchestrator` (`orchestrator.exe` on Windows) using **GraalVM CE `native-image`** (`mvnw -Pnative native:compile`).
2. `pnpm --filter @dap/desktop build` builds the production React assets into `apps/desktop/dist/` (no Vite server runs at runtime).
3. `tauri build --config src-tauri/tauri.native.conf.json` merges `tauri.native.conf.json` on top of `tauri.conf.json`, embedding:
   - `Contents/Resources/orchestrator` — the standalone GraalVM native binary (zero end-user JDK needed).
   - `Contents/Resources/workflows/` — all declarative first-party `workflow.json` packages.
4. At runtime, Tauri's `BackendLifecycleService` automatically resolves `Contents/Resources/orchestrator` and injects `ORCHESTRATOR_WORKFLOWS_DIR=<resource_dir>/workflows` alongside ephemeral loopback port and token env vars.

### Prerequisites for Native Packaging (macOS)
1. Install GraalVM CE (Apple Silicon Homebrew):
   ```bash
   brew install graalvm
   ```
   `scripts/orchestrator.mjs` auto-detects GraalVM at `/opt/homebrew/opt/graalvm/libexec/graalvm.jdk/Contents/Home` on macOS (or set `GRAALVM_HOME` explicitly on any OS).
2. Verify all unit tests & AOT hints before packaging:
   ```bash
   pnpm format:check
   pnpm test
   ./services/orchestrator/mvnw -f services/orchestrator/pom.xml spring-boot:process-aot
   ```
3. Build the standalone macOS bundle:
   ```bash
   # Fast .app bundle (ideal for local testing in /Applications or Finder)
   pnpm package:app

   # Full distribution bundle (.app + .dmg installer)
   pnpm package:native
   ```
4. Artifacts are written to:
   - `target/release/bundle/macos/Deskflow.app`
   - `target/release/bundle/dmg/Deskflow_0.1.0_aarch64.dmg`

### GraalVM AOT Maintenance Rule
Every new Jackson-serialized DTO/record (including nested or private JSON envelopes) in `services/orchestrator` **must** be registered in:
- `services/orchestrator/src/main/java/com/desktopautomation/orchestrator/platform/aot/OrchestratorRuntimeHints.java`

Always validate with `./services/orchestrator/mvnw -f services/orchestrator/pom.xml spring-boot:process-aot` before cutting a native bundle.

### macOS Signing & Data Protection Keychain Notes
- **Unsigned local builds (`pnpm dev` / unsigned `pnpm package:app`):** `MacOsModernKeychainStore` attempts `kSecUseDataProtectionKeychain = true`, catches `errSecMissingEntitlement (-34018)`, and routes credentials to an owner-only (`0600`) Encrypt-then-MAC encrypted local vault (`credentials.vault`, implemented in `crates/native-interaction/src/platform/macos/vault.rs`) gated by Touch ID (`LAContext`), eliminating repeated Login Keychain password dialogs across rebuilds.
- **Signed release builds:** Configure `APPLE_SIGNING_IDENTITY`, `APPLE_ID` / notary credentials, and an entitlements plist containing `keychain-access-groups` in Tauri's `bundle.macOS` config so macOS activates full Data Protection Keychain without fallback and skips Gatekeeper warnings.

---

## GitHub Actions CI & Manual Release Pipelines

Both GitHub Actions workflows under `.github/workflows/` are configured as **manual `workflow_dispatch` runs** by default so Actions minutes are only consumed when you choose to run them:

| Workflow | File | Purpose |
| --- | --- | --- |
| **CI Verification** | `.github/workflows/ci.yml` | On-demand checks for Frontend (`format:check`, `lint`, `build`, `test`), Orchestrator (`spotless:check`, `test`, `spring-boot:process-aot`), Rust macOS (`fmt`, `clippy`, `test`), and optional Rust Windows (`clippy`, `test`). Commented-out `push`/`pull_request` triggers are included when you want automatic PR checks later. |
| **Release Desktop Installers** | `.github/workflows/release.yml` | On-demand multi-platform release builder supporting selectable targets (`build_macos_arm64`, `build_macos_x64`, `build_windows_x64`), GraalVM CE 25 native compilation, pre-bundle native binary smoke tests, Tauri bundling (`.dmg`/`.app.zip` on macOS via `tauri.native.conf.json`; NSIS `.exe`/`.msi` on Windows via `tauri.native.windows.conf.json`), `SHA256SUMS.txt`, and GitHub Build Provenance attestations. |

### Cutting a Release (Step-by-Step)
1. Align all 6 polyglot manifests to the release version locally, commit, and push to `main`:
   ```bash
   pnpm version:set 0.1.0
   pnpm version:check 0.1.0
   git commit -am "chore(release): prepare v0.1.0"
   git push origin main
   ```
2. Open **GitHub → Actions → Release Desktop Installers → Run workflow**:
   - Choose target platforms (`build_macos_arm64`, `build_macos_x64`, `build_windows_x64`).
   - Run first with `release_mode: dry-run` to validate compilation, native smoke tests, and download/test the workflow artifacts without creating a tag or GitHub Release.
   - Re-run with `release_mode: draft` (recommended) or `publish` to create tag `v0.1.0`, attach installers + `SHA256SUMS.txt`, generate build provenance attestations, and compose release notes from `.github/release.yml`.

### Optional Repository Secrets (macOS Code Signing & Notarization)
The release pipeline builds unsigned open-source macOS bundles out of the box (including Gatekeeper first-launch instructions in release notes). Adding these secrets in **Settings → Secrets and variables → Actions** automatically enables Developer ID signing and notarization with zero workflow changes:

| Secret | Description |
| --- | --- |
| `APPLE_CERTIFICATE` | Base64-encoded `.p12` Developer ID Application certificate |
| `APPLE_CERTIFICATE_PASSWORD` | Password protecting the `.p12` certificate |
| `APPLE_SIGNING_IDENTITY` | Signing identity string (e.g., `Developer ID Application: Name (TEAMID)`) |
| `APPLE_ID` | Apple ID email used for notarization |
| `APPLE_PASSWORD` | App-specific password for notarization |
| `APPLE_TEAM_ID` | 10-character Apple Developer Team ID |

---

## Per-Stack Commands (Independent Execution)

### Frontend (`apps/desktop`)
```bash
pnpm --filter @dap/desktop dev           # Vite dev server only
pnpm --filter @dap/desktop build         # TypeScript check + Vite production bundle
pnpm --filter @dap/desktop test          # Vitest unit/component tests
pnpm --filter @dap/desktop lint          # ESLint
pnpm --filter @dap/desktop format        # Prettier write
pnpm --filter @dap/desktop format:check  # Prettier check
```

### Rust Workspace (`crates/native-interaction` + `apps/desktop/src-tauri`)
```bash
cargo test --workspace --lib
cargo clippy --workspace --all-targets -- -D warnings
cargo fmt --all -- --check
```

### Orchestrator Backend (`services/orchestrator`)
```bash
node scripts/orchestrator.mjs build          # Package JVM JAR (skips tests)
node scripts/orchestrator.mjs build-native   # Compile GraalVM CE AOT native binary
node scripts/orchestrator.mjs test           # Run JUnit + MockMvc tests
node scripts/orchestrator.mjs run            # Run standalone with ephemeral session token
node scripts/orchestrator.mjs format         # Apply Spotless formatting
node scripts/orchestrator.mjs format:check   # Check Spotless formatting
```

---

## Environment Variables

| Variable | Purpose |
| --- | --- |
| `ORCHESTRATOR_DEV_URL` | Loopback URL (e.g., `http://127.0.0.1:8080`) telling Tauri to attach to an external backend |
| `ORCHESTRATOR_SESSION_TOKEN` | Shared local session token validated in `X-Session-Token` on `/api/**` |
| `ORCHESTRATOR_JAR_PATH` | Explicit path to orchestrator `.jar` (forces JVM mode) |
| `ORCHESTRATOR_BIN_PATH` | Explicit path to compiled GraalVM `orchestrator` native binary |
| `ORCHESTRATOR_PREFER_JVM` | Set to `1` to force JVM mode even when a native binary exists in `target/` |
| `ORCHESTRATOR_WORKFLOWS_DIR` | Explicit override for the `workflows/` package directory |
| `ORCHESTRATOR_DB_PATH` | Explicit override for the SQLite database path |
| `ORCHESTRATOR_LLM_LOG_PROMPTS` | Set to `true` in dev mode to log structured LLM request/response summaries |
| `ORCHESTRATOR_BANNER_MODE` | Spring Boot startup banner mode (defaults to `off`) |
| `ORCHESTRATOR_LOG_FILE` | Rolling Logback file path (injected by Rust to `~/Library/Logs/DesktopAutomationPlatform/orchestrator.log`) |
| `ORCHESTRATOR_LOG_LEVEL_ROOT` / `ORCHESTRATOR_LOG_LEVEL_APP` | Startup log levels (`WARN`/`WARN` by default; `INFO`/`DEBUG` when Diagnostic Logging is enabled) |
| `GRAALVM_HOME` | GraalVM CE JDK home for `build-native` and `package:native` |
| `SERVER_ADDRESS` / `SERVER_PORT` | Overrides Spring Boot bind address/port (standalone defaults: `127.0.0.1:8080`) |
| `JAVA_HOME` | JDK path for JVM builds (auto-detected by `scripts/lib/env.mjs` and Rust) |

---

## Recommended Pre-Commit Check

```bash
pnpm format:check && pnpm build && pnpm test
```
