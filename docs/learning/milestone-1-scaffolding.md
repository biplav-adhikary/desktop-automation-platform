# Milestone 1: Monorepo Scaffolding & Local Process Lifecycle

## What We Built
The baseline monorepo combining three independently buildable stacks:
- **React + TypeScript** UI inside Tauri 2 (`apps/desktop`)
- **Rust** desktop host (`apps/desktop/src-tauri`)
- **Java 21+ / Spring Boot 4** backend (`services/orchestrator`)

Tauri launches, health-monitors, restarts, and terminates the Spring Boot process automatically.

## Problems We Tackled & How We Solved Them

### 1. How do two local processes talk safely without letting random apps or websites hijack them?
- **Problem:** Binding a server to `127.0.0.1` stops external internet traffic, *not* other processes or malicious browser tabs on the same Mac. Putting secrets in CLI arguments (`--token=...`) leaks them via `ps aux`.
- **Solution:**
  - Rust grabs a free ephemeral port (`127.0.0.1:0`), generates a random 32-byte `ORCHESTRATOR_SESSION_TOKEN`, and passes it to Spring Boot via **environment variables** only.
  - Spring Boot rejects requests without `X-Session-Token` (constant-time check) and rejects untrusted browser `Origin` headers.
  - React never even sees the session token — Rust relays authenticated HTTP calls on React's behalf.

### 2. Keeping dev startup simple when three runtimes exist
- **Problem:** Remembering to start Vite, Tauri, and Spring Boot in the right order with the right `JAVA_HOME` / `PATH` is tedious and error-prone.
- **Solution:** Added thin shell wrappers (`scripts/env.sh`, `scripts/dev.sh`, `scripts/orchestrator.sh`) plus root `package.json` scripts (`pnpm dev`, `pnpm test`, `pnpm build`) and documented them in `docs/development-guide.md`.

## Key Takeaways
- **Loopback (`127.0.0.1`) is not authentication.** Always pair loopback servers with per-launch tokens passed via env vars and Origin checks.
- **Keep stacks independently buildable** so a React tweak doesn't force a Maven build and a Java test doesn't require Tauri.
