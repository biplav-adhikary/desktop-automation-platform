# Desktop Application (`@dap/desktop`)

Tauri 2 desktop host and React + TypeScript user interface.

## Boundaries & Structure

- `src/` — React presentation, typed Tauri IPC client (`src/api/`), and UI components (`src/components/`, including `ConnectionStatusPanel`, `EngineReadinessPanel`, and `?fixture=1` `FixtureSandboxView`). Does **not** contain orchestration logic or call OS/native capability endpoints directly.
- `src-tauri/src/` — Feature-driven Rust Tauri host:
  - `lib.rs` & `state.rs` — App composition root and shared `AppState` container.
  - `commands/` — Thin Tauri IPC handlers (`backend_commands.rs`, `engine_commands.rs`); no business logic.
  - `features/backend/` — Spring Boot process lifecycle, config/JAR discovery, loopback HTTP client (`X-Session-Token`), and health monitoring (`models.rs`, `config.rs`, `client.rs`, `service.rs`).
  - `features/native_bridge/` — Hosts the authenticated `crates/native-interaction` Axum server and handles control-lock interruption/cleanup on backend exit (`service.rs`).
  - `utils/` — Pure helpers (`time.rs`).

## Commands

```bash
pnpm --filter @dap/desktop dev           # Vite UI preview only
pnpm --filter @dap/desktop tauri dev     # Tauri + Vite + managed orchestrator
pnpm --filter @dap/desktop build         # Type-check + production Vite bundle
pnpm --filter @dap/desktop test          # Vitest tests
pnpm --filter @dap/desktop lint          # ESLint
```
