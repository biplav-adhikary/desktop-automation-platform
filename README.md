# Desktop Automation Platform

Open-source, local-first desktop automation platform built with **Tauri 2**, **React + TypeScript**, **Rust**, and **Java + Spring Boot**.

> See [AGENTS.md](./AGENTS.md), [docs/development-guide.md](./docs/development-guide.md), [docs/product-vision.md](./docs/product-vision.md), [docs/high-level-architecture.md](./docs/high-level-architecture.md), and [docs/decisions/0001-local-backend-lifecycle-and-ipc.md](./docs/decisions/0001-local-backend-lifecycle-and-ipc.md).

## Repository Layout

```text
desktop-automation-platform/
├── AGENTS.md
├── apps/
│   └── desktop/
│       ├── src/                 # React + TypeScript UI
│       └── src-tauri/           # Tauri 2 Rust host & backend lifecycle manager
├── services/
│   └── orchestrator/            # Spring Boot 4 backend (Maven Wrapper)
├── docs/
│   ├── product-vision.md
│   ├── high-level-architecture.md
│   └── decisions/
├── scripts/                     # Build, dev, format, and test scripts
├── package.json
└── pnpm-workspace.yaml
```

## Prerequisites (macOS)

- **Node.js** (v22+ recommended) and **pnpm** (`12.x`)
- **Rust** (`rustc` / `cargo` via `rustup`)
- **Java JDK 21+** (verified with Temurin 25 LTS at `/Library/Java/JavaVirtualMachines/temurin-25.jdk/Contents/Home`)
- **Xcode Command Line Tools** (`xcode-select --install`)

Maven is bundled via the Maven Wrapper (`services/orchestrator/mvnw`).

## Setup

```bash
pnpm install
```

## Running in Development

Start the full desktop application (builds the orchestrator JAR if needed, launches Tauri, spawns the Spring Boot backend on an ephemeral loopback port with a per-launch session token, and streams connection status to React):

```bash
pnpm dev
```

### Independent Component Execution

Each stack remains independently buildable and runnable:

- **Orchestrator backend only:**
  ```bash
  ./scripts/orchestrator.sh run
  ```
  Or attach Tauri to a separately running backend during development:
  ```bash
  ORCHESTRATOR_SESSION_TOKEN=dev-token ./scripts/orchestrator.sh run
  ORCHESTRATOR_DEV_URL=http://127.0.0.1:8080 ORCHESTRATOR_SESSION_TOKEN=dev-token pnpm dev:tauri
  ```
- **Frontend UI preview only:**
  ```bash
  pnpm dev:desktop
  ```

## Build, Test, Format, and Lint

```bash
# Build backend JAR, frontend bundle, and Rust host
pnpm build

# Run Java, Rust, and React/TypeScript test suites + ESLint
pnpm test

# Check formatting across Java, Rust, and TypeScript
pnpm format:check

# Auto-format Java, Rust, and TypeScript
pnpm format
```

## Security Model (Initial Foundation)

- The Spring Boot orchestrator binds strictly to `127.0.0.1`.
- Tauri generates a 32-byte random per-launch `ORCHESTRATOR_SESSION_TOKEN` passed via environment variable.
- Requests to `/api/**` validate loopback remote address, allowed origins, and `X-Session-Token` via `LocalBoundaryFilter`.
- The React UI communicates with the backend via typed Tauri IPC commands (`get_backend_status`, `check_backend_health`, `restart_backend`) and events (`backend://status-changed`), keeping the session token inside Rust.
