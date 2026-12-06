# ADR-0001: Local Backend Lifecycle and IPC Boundary

- **Status:** Accepted
- **Date:** 2026-12-06
- **Context:** The platform pairs a Tauri 2 + React/TypeScript desktop shell (`apps/desktop`) with a local Java Spring Boot orchestration backend (`services/orchestrator`). Per `AGENTS.md` §3, §4, and §6, the UI must remain decoupled from orchestration and OS internals, the backend must bind strictly to loopback, and cross-process requests must be authenticated.

## Decisions

### 1. Tauri-Managed Backend Process Lifecycle
- `apps/desktop/src-tauri` owns starting, health-monitoring, restarting, and terminating the local `orchestrator` Spring Boot process.
- On startup, Rust binds a temporary listener on `127.0.0.1:0` to allocate a free ephemeral loopback port, generates a cryptographically random 32-byte hex session token (`ORCHESTRATOR_SESSION_TOKEN`), and launches the backend process with `SERVER_ADDRESS=127.0.0.1`, `SERVER_PORT=<port>`, and `ORCHESTRATOR_SESSION_TOKEN` passed via environment variables (never CLI arguments).
- In development, setting `ORCHESTRATOR_DEV_URL` (e.g., `http://127.0.0.1:18080`) allows Rust to attach to an externally running `./mvnw spring-boot:run` instance without spawning a second JVM; otherwise Rust launches the built executable JAR (or packaged resource JAR).
- On application exit (`RunEvent::Exit`), Rust terminates any managed child process cleanly.

### 2. Loopback Authentication & Origin Hardening
- Spring Boot binds exclusively to `127.0.0.1`.
- When `ORCHESTRATOR_SESSION_TOKEN` is configured (required by default outside explicit local test overrides), a servlet filter validates the `X-Session-Token` header using constant-time comparison for `/api/**` routes.
- When an `Origin` header is present, non-loopback / unapproved origins are rejected with `403 Forbidden`.

### 3. Rust-Mediated Frontend-to-Backend Communication
- React communicates with the backend through typed Tauri commands (`get_backend_status`, `check_backend_health`, `restart_backend`) and listens for `backend://status-changed` events.
- Rust executes the authenticated loopback HTTP calls (`GET /api/v1/health`) and maps responses into normalized frontend DTOs.
- **Trade-off:** Keeping the session token inside Rust avoids exposing credentials to WebView JavaScript and removes browser CORS complexity for initial health/control requests. If high-volume SSE/streaming is needed in a later milestone, direct WebView streaming can be evaluated separately.

### 4. Java Runtime Deferral
- For initial scaffolding, Rust invokes the local `java` runtime (Java 25+ / Temurin). Bundling an application-private runtime via `jlink`/`jpackage` so end users do not install Java manually is deferred to the packaging milestone.
