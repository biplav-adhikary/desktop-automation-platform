# Native Interaction (`crates/native-interaction`)

Platform-neutral desktop execution engine, exclusive control lock manager, macOS native adapters, and authenticated loopback HTTP/JSON (Axum) capability server.

## Responsibilities & Boundaries

- **Sole OS interaction layer:** Owns application/window discovery, macOS Accessibility (`AXUIElement`), independent & visual screenshot capture, mouse/keyboard synthesis, desktop OS permissions, exclusive desktop control locking, and scoped headless filesystem primitives.
- **No orchestration or UI exposure:** Hosted inside `apps/desktop/src-tauri` exclusively for authenticated requests from `services/orchestrator` (`X-Native-Token` over `127.0.0.1:<ephemeral>`). Never exposed via Tauri commands or React APIs.

## Layout

- `src/contract.rs` — Versioned capability DTOs, strategies, effects, and failure taxonomy.
- `src/catalog.rs` — Static registry of exposed capabilities and strategy mappings.
- `src/lock.rs` — Lease-based `ControlLockManager` (`acquire`, `heartbeat`, `release`, `interrupt`, `force_clear`, TTL).
- `src/scope.rs` — Security guards: bundle scope, sensitive roles, hotkey blocklist, canonical path jail, and constant-time token comparison.
- `src/dispatcher/` — Feature-split capability handlers (`observation.rs`, `accessibility.rs`, `visual.rs`, `filesystem.rs`), `element_cache.rs`, and timeout-enforced routing (`mod.rs`).
- `src/server.rs` — Axum loopback HTTP/JSON server with constant-time `X-Native-Token` and origin guard middleware.
- `src/platform/` — `PlatformAdapter` traits (`mod.rs`), shared OS-neutral helpers (`common/`), cross-platform test mock (`mock.rs`), and isolated macOS FFI adapters (`macos/`).

## Commands

```bash
cargo test -p native-interaction
cargo clippy -p native-interaction --all-targets -- -D warnings
```
