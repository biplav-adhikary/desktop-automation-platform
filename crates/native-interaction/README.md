# Native Interaction (`crates/native-interaction`)

Platform-neutral desktop execution engine, exclusive control lock manager, macOS native adapters, and authenticated loopback HTTP/JSON (Axum) capability server.

## Responsibilities & Boundaries

- **Sole OS interaction layer:** Owns application/window discovery, macOS Accessibility (`AXUIElement`), independent & visual screenshot capture, mouse/keyboard synthesis, desktop OS permissions, exclusive desktop control locking, and scoped headless filesystem primitives.
- **No orchestration or UI exposure:** Hosted inside `apps/desktop/src-tauri` exclusively for authenticated requests from `services/orchestrator` (`X-Native-Token` over `127.0.0.1:<ephemeral>`). Never exposed via Tauri commands or React APIs.

## Layout

- `src/contract.rs` — Versioned capability DTOs, strategies, effects, and failure taxonomy.
- `src/catalog.rs` — Static registry of exposed capabilities (`native.app.*`, `native.window.*`, `native.ax.*`, `native.screen.*`, `native.input.*`, `native.control_lock.*`, and headless `native.fs.*` including `scan@1`, `inspect@1`, `hash@1`, `mkdir@1`, `move@1`, `rmdir_if_empty@1`, `extract_text@1`).
- `src/secrets.rs` — `BiometricAuthenticator` trait, `SessionCachedSecretStore` (`zeroize::Zeroizing` in-memory session cache unlocked lazily via Touch ID), strict secret-ref namespace validation (`llm.key.<profile>.<keyId>`), and masked key hints.
- `src/lock.rs` — Lease-based `ControlLockManager` (`acquire`, `heartbeat`, `release`, `interrupt`, `force_clear`, TTL).
- `src/scope.rs` — Security guards: bundle scope, sensitive roles, hotkey blocklist, canonical path jail (`resolve_new_scoped_path`), hostname sanitization (`sanitize_hostname`), and constant-time token comparison.
- `src/dispatcher/` — Feature-split capability handlers (`observation.rs`, `accessibility.rs`, `visual.rs`, `filesystem.rs`), `element_cache.rs`, and timeout-enforced routing (`mod.rs`).
- `src/server.rs` — Axum loopback HTTP/JSON server with constant-time `X-Native-Token`, origin guard middleware, and authenticated `/v1/secrets/*` resolution.
- `src/platform/` — `PlatformAdapter` traits & allowlisted `open_permission_settings()` (`mod.rs`), shared OS-neutral helpers (`common/` — OS-metadata-aware `rmdir_if_empty`, PDF/DOCX text extraction), cross-platform test mock (`mock.rs`), and isolated macOS adapters (`macos/`: `biometrics.rs` via `LocalAuthentication`, `keychain.rs` via `Security.framework` `SecItem*`, `ocr.rs` via Apple Vision, `permissions.rs`, `provenance.rs`, `ax.rs`, `capture.rs`, `input.rs`, `windows.rs`).

## Commands

```bash
cargo test -p native-interaction
cargo clippy -p native-interaction --all-targets -- -D warnings
```
