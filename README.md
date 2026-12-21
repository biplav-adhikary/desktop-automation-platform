<div align="center">

# Deskflow

**Workflow-first, local-first desktop automation for macOS & Windows.**  
*Pick a reusable workflow, describe the outcome you want, preview every change safely, and undo in one click.*

[![Tauri 2](https://img.shields.io/badge/Tauri-2.x-24C8D8?logo=tauri&logoColor=white)](https://tauri.app/)
[![Rust](https://img.shields.io/badge/Rust-Native_Layer-DEA584?logo=rust&logoColor=black)](https://www.rust-lang.org/)
[![Spring Boot 4](https://img.shields.io/badge/Spring_Boot-4.2-6DB33F?logo=springboot&logoColor=white)](https://spring.io/projects/spring-boot)
[![GraalVM AOT](https://img.shields.io/badge/GraalVM-Native_Image-F29111?logo=openjdk&logoColor=white)](https://www.graalvm.org/)
[![React 19](https://img.shields.io/badge/React-19_+_TypeScript-61DAFB?logo=react&logoColor=black)](https://react.dev/)
[![SQLite](https://img.shields.io/badge/SQLite-Local_WAL-003B57?logo=sqlite&logoColor=white)](https://www.sqlite.org/)

[User Guide](./docs/user-guide.md) · [Architecture](./docs/high-level-architecture.md) · [Developer & Packaging Guide](./docs/development-guide.md) · [Engineering Highlights](./docs/engineering-highlights.md) · [ADRs](./docs/decisions/) · [Releases](https://github.com/biplav-adhikary/desktop-automation-platform/releases)

<p>
  <img src="./docs/assets/screenshots/workflows-home.webp" alt="Deskflow Workflows Home showing AI-Powered and Rule-Based workflow cards" width="840" />
</p>

<details>
<summary><strong>More screenshots</strong> — Guided Setup, Activity History &amp; Comparison Studio</summary>

<br />

<table>
  <tr>
    <td align="center" width="50%">
      <img src="./docs/assets/screenshots/compare-wizard.webp" alt="Guided 3-step workflow configuration with disclosure consent and Touch ID unlock" width="100%" />
      <br />
      <sub><strong>Guided Workflow Setup</strong> — 3-step wizard with disclosure consent &amp; Touch ID unlock</sub>
    </td>
    <td align="center" width="50%">
      <img src="./docs/assets/screenshots/activity-runs.webp" alt="Activity and run history view with embedded versioned report and Privacy Shield status" width="100%" />
      <br />
      <sub><strong>Activity &amp; Run History</strong> — Live execution log, verified sources &amp; Privacy Shield</sub>
    </td>
  </tr>
  <tr>
    <td align="center" colspan="2">
      <img src="./docs/assets/screenshots/comparison-studio.webp" alt="Full-screen Comparison Studio rendering sandboxed pure HTML and CSS with split follow-up Q&A" width="760" />
      <br />
      <sub><strong>Comparison Studio</strong> — Full-screen sandboxed HTML+CSS report with versioned split Q&amp;A</sub>
    </td>
  </tr>
</table>

</details>

</div>

---

## Why This Exists

Most AI desktop tools drop you into a blank chatbot or ask for blanket shell access. **Deskflow** takes a different approach:

- **Workflow-first, not chatbot-first** — Choose focused, reusable workflows (`Rule-Based` or `AI-Powered`), configure simple inputs, and review a clear execution plan before anything changes on disk.
- **Local-first & privacy-hardened** — Run 100% offline with Rule-Based workflows or local **Ollama**, or use cloud models (**Google Gemini**, **OpenAI**) protected by an automatic **Local Privacy Shield** that anonymizes source code and sensitive keys/IDs before anything leaves your machine.
- **Reversible by default** — Every file move, rename, and emptied-folder cleanup is recorded in a local SQLite action journal with **1-click Undo**.
- **Native speed, tiny footprint** — Built with a **Tauri 2 + Rust** native host and a **GraalVM AOT** compiled Spring Boot orchestrator that starts in ~110 ms without requiring end users to install Java.

---

## Built-In Workflows

| Workflow | Mode | Category | What It Does | Safety & Undo |
| --- | --- | --- | --- | --- |
| **Smart Workspace Organizer** | `Rule-Based` | `Cleanup` | Multi-signal file tagging (filename patterns, magic bytes, text headers, macOS download provenance), exact SHA-256 duplicate isolation, interactive preview tree, and bottom-up empty subfolder cleanup. | Preview + 1-click Undo · Zero LLM calls |
| **AI Folder Organizer** | `AI-Powered` | `Cleanup` | Combines a local **Privacy Shield** (redacting code & sensitive keys/IDs) and custom ignore patterns with AI-designed folder trees, **conversational refinement** in preview, opt-in smart renaming, and deterministic execution. | Preview + Privacy Shield + 1-click Undo |
| **Cross-Window Compare & Decide** | `AI-Powered` | `Decisions` | Captures live browser tabs & open windows via macOS Accessibility alongside optional local PDFs/quotes, scrubs secrets with Privacy Shield, and renders interactive HTML+CSS comparisons inside a sandboxed **Comparison Studio** with versioned follow-up Q&A. | Read-only · Privacy Shield · Zero-JS Sandboxed Iframe |
| **Folder & Workspace Audit** | `AI-Powered` *(Offline-First)* | `Insights` | Deterministic 0–100 Workspace Health Score, reclaimable space & exact SHA-256 duplicate analysis, privacy/hygiene & version-sprawl alerts, optional Privacy-Shielded AI Executive Brief, and 1-click handoff to Organize workflows. | Read-only · Offline-first · 1-click workflow handoffs |

---

## Architecture at a Glance

Only the **Rust native execution layer** interacts with macOS APIs, Keychain, Touch ID, Accessibility, and the filesystem. The **Java/Spring Boot orchestrator** owns workflow state, AI reasoning, policy validation, and local SQLite persistence, communicating strictly over authenticated `127.0.0.1` loopback channels.

```mermaid
flowchart LR
    subgraph Desktop["Desktop App (Tauri 2 + React 19)"]
        UI["React + TypeScript UI<br/>(TanStack Query · Zustand · shadcn/ui)"]
        Tauri["Tauri Rust Host<br/>(IPC Bridge · Process Lifecycle · Touch ID Vault)"]
    end

    subgraph Native["Native Execution Layer (Rust)"]
        NativeSrv["Axum Loopback Server<br/>127.0.0.1:&lt;ephemeral&gt;<br/>X-Native-Token"]
        Adapters["macOS Adapters<br/>FS · Vision OCR · AXUIElement ·<br/>LocalAuthentication · SecItem Keychain"]
    end

    subgraph Orchestrator["Orchestration Backend (Java 21 / GraalVM AOT)"]
        API["Spring Boot 4 REST API<br/>127.0.0.1:&lt;ephemeral&gt;<br/>X-Session-Token"]
        Runtime["Workflow Runtime · Policy Validator ·<br/>Privacy Shield · ModelGateway"]
        DB[("Local SQLite (WAL)<br/>Flyway V1–V3")]
    end

    LLM["AI Providers<br/>Gemini · OpenAI · Local Ollama"]

    UI <-->|"Typed Tauri IPC"| Tauri
    Tauri <-->|"Loopback HTTP + X-Session-Token"| API
    API <--> Runtime
    Runtime <--> DB
    Runtime <-->|"Loopback HTTP + X-Native-Token"| NativeSrv
    NativeSrv <--> Adapters
    Runtime -.->|"Structured JSON (Opt-in Consent)"| LLM
```

### Three-Tier Desktop Execution Strategy

Every workflow declares required capabilities and interaction constraints; the runtime always chooses the least intrusive reliable mechanism:

1. **Headless / Background** — Scoped filesystem operations, document parsing, on-device Vision OCR, and local compute (zero desktop interruption).
2. **Accessibility-Based** — Window & UI element inspection via macOS `AXUIElement` without hijacking the physical pointer.
3. **Visual / Interactive** — Screenshot observation + mouse/keyboard fallback gated behind an **Exclusive Desktop Control Lock** with TTL lease and an emergency **Interrupt** banner.

---

## Security & Privacy Model

| Layer | Guarantee |
| --- | --- |
| **Loopback Isolation** | Both the Spring Boot orchestrator and Rust native server bind strictly to `127.0.0.1` on ephemeral ports — never `0.0.0.0`. |
| **Per-Launch Auth Tokens** | 32-byte random `X-Session-Token` and `X-Native-Token` injected exclusively via process environment variables (never CLI args or React state). |
| **Touch ID Biometric Vault** | Named API keys are stored in macOS Keychain (`Security.framework` `SecItem*`) and unlocked **lazily on workflow run** via `LocalAuthentication` (`LAContext` Touch ID / Apple Watch / password fallback), cached in Rust `zeroize::Zeroizing` memory only until app exit, manual Lock, or key deletion. |
| **Local Privacy Shield** | Before AI organization, source code files and files containing API keys, secrets, or sensitive IDs are anonymized locally into safe placeholders and mapped back deterministically after AI responds. |
| **Canonical Path Jail** | All filesystem capabilities canonicalize paths, block symlink escapes, reject sensitive OS bundles, and stay strictly inside user-approved directories. |
| **Reversible Action Journal** | File moves, renames, and emptied-subfolder removals are persisted in SQLite with LIFO compensations for reliable 1-click Undo. |

---

## Verified Engineering Benchmarks

Measured on Apple Silicon (macOS) — see [docs/engineering-highlights.md](./docs/engineering-highlights.md) for full details:

| Metric | JVM Dev Mode | GraalVM AOT Native Mode |
| --- | --- | --- |
| **Orchestrator Cold Start** | ~1.4 s | **~110 ms** (~12x faster) |
| **End-User JDK Requirement** | Requires JDK 21+ | **Zero** (self-contained binary) |
| **Keychain Prompts on Boot** | 0 (SQLite metadata only) | **0** (lazy Touch ID on AI run) |
| **Automated Test Suites** | 45 Java + 36 Rust + 30 Frontend tests | Full AOT verification (`process-aot`) |

---

## Quick Start (Development)

### Prerequisites (macOS)
- **Node.js** `22+` and **pnpm** `12.x`
- **Rust** (`rustup` / `cargo`)
- **Java JDK 21+** (for fast JVM dev builds; Maven Wrapper is bundled)
- **GraalVM CE 25+** *(only required for AOT native builds & standalone `.app`/`.dmg` packaging: `brew install graalvm`)*
- **Xcode Command Line Tools** (`xcode-select --install`)

### Run Locally
```bash
# 1. Install workspace dependencies
pnpm install

# 2. Launch the full desktop app (fast JVM dev mode)
pnpm dev
```

### Everyday & Packaging Commands

| Command | Purpose |
| --- | --- |
| `pnpm dev` | Fast full-stack dev (rebuilds Spring Boot JAR + Vite + Tauri) |
| `pnpm dev:native` | Full-stack dev backed by the GraalVM AOT native binary |
| `pnpm dev:tauri` | Fast UI/Rust restart without rebuilding Java |
| `pnpm build` | Full JVM build check (JAR + Vite bundle + Rust host) |
| `pnpm build:native` | Full GraalVM AOT native build check |
| `pnpm package:app` | Build standalone macOS `.app` bundle (bundled GraalVM `orchestrator` + `workflows/`) |
| `pnpm package:native` | Build standalone macOS `.app` + `.dmg` installer |
| `pnpm package:app:reuse` | Fast `.app` re-bundle reusing an already-compiled native `orchestrator` binary |
| `pnpm package:dmg:reuse` | Fast `.dmg` re-bundle reusing an already-compiled native `orchestrator` binary |
| `pnpm test` | Run all Java, Rust, Vitest, and ESLint checks |
| `pnpm format` / `pnpm format:check` | Format or verify Java (Spotless), Rust (`rustfmt`), and TypeScript (Prettier) |
| `pnpm db:inspect` / `pnpm db:dbeaver` | Inspect local SQLite database in terminal or open in DBeaver |

---

## Repository Map

```text
desktop-automation-platform/
├── apps/desktop/                 # Tauri 2 host (src-tauri/) + React 19 UI (src/)
├── crates/native-interaction/    # Sole OS execution layer, Axum server, Touch ID vault, Vision OCR
├── services/orchestrator/        # Spring Boot 4 / GraalVM AOT orchestrator (Structured Vertical Slices)
├── workflows/                    # Declarative first-party JSON workflow packages
├── scripts/                      # Dev, build, native packaging, formatting, test, and SQLite helpers
├── docs/                         # User guide, architecture, ADRs, engineering highlights, learning notes
└── specs/                        # Detailed feature specifications (0001–0008)
```

---

## Documentation Index

- **[User Guide](./docs/user-guide.md)** — Setup, AI provider & Touch ID key setup, workflow walkthroughs, Privacy Shield, and Undo.
- **[High-Level Architecture](./docs/high-level-architecture.md)** — System boundaries, execution model, and persistence design.
- **[Developer & Packaging Guide](./docs/development-guide.md)** — Stack commands, environment variables, native `.app`/`.dmg` packaging, and debugging tips.
- **[Engineering Highlights](./docs/engineering-highlights.md)** — Recorded architectural trade-offs and verified performance benchmarks.
- **[Architecture Decision Records](./docs/decisions/)** — ADR-0001 through ADR-0006.
- **[Feature Specifications](./specs/README.md)** — Complete specs for every milestone.
- **[Milestone Learning Notes](./docs/learning/README.md)** — Engineering retrospectives and problems solved along the way.
