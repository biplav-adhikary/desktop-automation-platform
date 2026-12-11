# ADR-0002: Desktop Execution Engine Boundary and Java-to-Rust Native IPC

- **Status:** Accepted
- **Date:** 2026-12-06
- **Related Spec:** [0001-desktop-execution-engine.md](../../specs/features/0001-desktop-execution-engine.md)
- **Context:** The Desktop Execution Engine spans workflow orchestration, LLM reasoning, policy validation, and verification in Java (`services/orchestrator`) and all operating-system interactions (macOS Accessibility, window discovery, screenshot capture, mouse/keyboard control, scoped OS primitives, and desktop control locking) in Rust (`crates/native-interaction`). Per `AGENTS.md` §3–§6, only the Rust layer interacts with the operating system, and privileged native operations must never be exposed directly to arbitrary React frontend input.

---

## Decisions

### 1. Strict Java vs. Rust Responsibility Boundary
- **Java / Spring Boot (Orchestration Layer)** owns workflow execution, agent reasoning, LangChain4j/LLM integration, capability discovery, execution strategy selection (`Headless` -> `Accessibility` -> `Visual`), task state, permission validation, retry/recovery/verification logic, and execution events.
- **Rust (Native Execution Layer)** owns all OS interactions, window/application discovery, macOS Accessibility APIs, screenshot capture (both independent observation and visual execution), mouse/keyboard control, OS permission checks, exclusive desktop control locking, platform adapters (macOS first, Windows future), and native process lifecycle management.

### 2. Java ↔ Rust Native IPC via Authenticated Loopback HTTP/JSON (Axum)
- **Transport:** Loopback HTTP/JSON bound strictly to `127.0.0.1:<ephemeral>` using **Axum** on the Rust side and Java's HTTP client on the orchestrator side.
- **Security:**
  - Rust selects an available ephemeral loopback port at startup and generates a cryptographically random 32-byte per-launch token (`ORCHESTRATOR_NATIVE_TOKEN`).
  - Port URL (`ORCHESTRATOR_NATIVE_URL`) and `ORCHESTRATOR_NATIVE_TOKEN` are passed to the Java process exclusively via process environment variables (never CLI arguments).
  - Every `/native/v1/**` request must supply `X-Native-Token`, verified in constant time; missing/invalid tokens return `401 Unauthorized`.
  - The native HTTP server is never exposed through Tauri `#[tauri::command]` handlers or React APIs.
- **Trade-offs vs. Unix Domain Sockets (UDS):** Loopback HTTP/JSON is natively uniform across macOS and future Windows targets (where UDS requires switching to named pipes), integrates cleanly with Spring Boot and Axum, and is straightforward to inspect, test, and version. Control-plane messages are small relative to OS operations, screenshot capture, and LLM inference, so HTTP overhead is negligible.

### 3. Host `crates/native-interaction` Inside `apps/desktop/src-tauri`
- Interaction contracts, control locking, and platform adapters live in a reusable library crate (`crates/native-interaction`), while its Axum capability server runs inside the existing `apps/desktop/src-tauri` process.
- **Trade-offs vs. Separate Native Daemon:** Avoids managing a third standalone OS process and extra packaging complexity during MVP milestones while preserving clean crate boundaries if a headless background daemon is ever needed later.

### 4. Lease-Based Exclusive Desktop Control Locking
- Visual/interactive input capabilities (`native.input.*`) require acquiring a time-bounded exclusive control lease (`leaseId`, TTL + heartbeat, user-interruption detection) owned by Rust's `ControlLockManager`.
- Independent observation capabilities (`native.screen.capture@1`, window listing, AX inspection) do **not** require a control lock.
