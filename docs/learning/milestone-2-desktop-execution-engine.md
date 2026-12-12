# Milestone 2: Desktop Execution Engine & Rust Native Bridge

## What We Built
The three-strategy desktop execution engine (`Headless` → `Accessibility` → `Visual`) with a strict boundary: **only Rust touches the operating system** (`crates/native-interaction`), hosted via an authenticated Axum loopback server inside Tauri.

## Problems We Tackled & How We Solved Them

### 1. Choosing IPC transport between Java (Orchestrator) and Rust (Native OS Layer)
- **Problem:** We considered Unix Domain Sockets vs. Loopback HTTP/JSON.
- **Solution:** Chose **Loopback HTTP/JSON (`127.0.0.1:<ephemeral>`) via Axum** with a separate `X-Native-Token` because it works identically on macOS and future Windows (no named-pipe divergence), integrates naturally with Java `RestClient`, and is trivial to inspect and test. Control messages are small, so HTTP overhead (<1 ms) is negligible.

### 2. Keeping Rust maintainable for a Java-first developer
- **Problem:** Dumping all Tauri commands, HTTP clients, and native bridge logic into flat files inside `src-tauri/src/` quickly becomes unreadable.
- **Solution:** Refactored `apps/desktop/src-tauri/src/` into a **feature-driven layout** mirroring Java/Spring structure: `commands/` (controllers), `features/backend/` & `features/native_bridge/` (services, models, config, clients), and `utils/`. Isolated platform-specific macOS code inside `crates/native-interaction/src/platform/macos/`.

### 3. Preventing visual automation from fighting the user's mouse & keyboard
- **Problem:** Visual mouse/keyboard automation can collide with the user moving their mouse, whereas read-only screenshots should still work without taking over the desktop.
- **Solution:** Separated **independent read-only screen capture** from **exclusive desktop control locking** (`ControlLock` lease with user-interruption detection and automatic lock release if the backend crashes).

## Key Takeaways
- **One OS boundary:** Keeping all OS APIs inside Rust gives you one clear place to enforce canonicalized path scopes, app allowlists, and permission checks.
- **Prefer the least intrusive strategy:** Always try Headless first, then Accessibility, and fall back to Visual mouse/keyboard only as a last resort.
