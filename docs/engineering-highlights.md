# Engineering Highlights & Optimization Outcomes

This document records the core technology choices, architectural optimizations, and verified performance/security outcomes behind the **Desktop Automation Platform**. It is maintained continuously as milestones ship so contributors, evaluators, and users can see *why* each layer is built the way it is and *what measurable value* it delivers.

---

## 1. Why Our Multi-Layer Stack Works Together

| Layer | Technology | Why We Chose It | User-Facing & Product Advantage |
| :--- | :--- | :--- | :--- |
| **Desktop Shell & UI** | **Tauri 2 + React 19 + TypeScript + Tailwind v4 + shadcn/ui** | Native OS WebView instead of bundling Chromium (Electron). React frontend compiles to **~800 KB**. | Lightweight desktop installer, crisp native macOS/Windows feel, zero Chromium RAM bloat. |
| **Native OS Execution** | **Rust** (`crates/native-interaction` + `apps/desktop/src-tauri`) | Memory-safe, zero-GC native binary with direct bindings to macOS Accessibility, Apple Vision OCR, Keychain, and canonicalized filesystem operations. | Sole OS boundary; strict path/app scoping; exclusive desktop control locking; zero native privileges leaked to JavaScript. |
| **Orchestration Backend** | **Java 21+ / Spring Boot 4 + JDBC + Flyway + SQLite (WAL)** | Mature, strongly typed ecosystem for durable state machines, transactional checkpointing, crash recovery, and **LangChain4j** AI orchestration — without Hibernate/ORM overhead. | Crash-safe workflows, ACID undo/rollback journals, client-agnostic REST API (ready for future CLI or mobile companion apps). |
| **Release Compilation** | **GraalVM Community Edition (CE) AOT** (`native-maven-plugin`) | Compiles the Java orchestrator ahead-of-time into a standalone platform-native executable while keeping fast JVM builds for daily development. | **Zero bundled JRE**, native-like startup speed (**~3.5× faster**), and **65% lower idle memory** than JVM. |

---

## 2. Recorded Optimization Decisions & Verified Outcomes

### A. GraalVM CE AOT Native Binary for `services/orchestrator` ([ADR-0006](./decisions/0006-graalvm-aot-native-packaging.md))
- **Problem:** Shipping a desktop app with a Java backend normally requires bundling a `jlink` JRE (~45–55 MiB) and paying ~1.4s cold startup + ~260 MiB idle JVM RAM.
- **Decision:** Compile `services/orchestrator` per target OS/arch using open-source **GraalVM CE** (`GPL-2.0-only WITH Classpath-exception-2.0`) + Spring Boot 4 AOT + explicit `OrchestratorRuntimeHints`, while keeping daily development on standard JVM (`pnpm dev`).
- **Verified Outcome (macOS arm64, 2026-12-12):**
  - **Cold Startup:** `1,185 ms` (JVM) → **`379 ms`** (Native) — **~3.5× faster**
  - **Idle RAM:** `259.6 MiB` (JVM) → **`89.6 MiB`** (Native) — **-65% RAM (-170 MiB saved)**
  - **Post-Request RAM:** `269.4 MiB` (JVM) → **`97.4 MiB`** (Native) — **-64% RAM (-172 MiB saved)**
  - **Size:** **`85.0 MiB` raw / `33.3 MiB` gzipped** — **no JRE required** (with ~10.5 MiB more recoverable in Milestone 7 by stripping foreign-OS binaries from `sqlite-jdbc` and pre-exporting `libsqlitejdbc.dylib` to push startup under ~60 ms).

### B. Spring JDBC (`JdbcClient`) + SQLite WAL + Flyway Instead of JPA / Hibernate ([ADR-0003](./decisions/0003-workflow-package-format-and-sqlite-persistence.md))
- **Problem:** Hibernate/JPA adds heavy reflection/proxy startup cost, fights SQLite dialect quirks, and complicates GraalVM AOT native compilation.
- **Decision:** Use direct `JdbcClient` + `SQLiteDataSource` (`WAL`, `foreign_keys=ON`, `busy_timeout=5000`) + Flyway SQL migrations with tenant-leading (`profile_id`) composite and partial indexes.
- **Outcome:** Sub-millisecond migrations (`1 ms`), zero ORM proxy overhead, atomic checkpoint + event commits, and smooth GraalVM AOT compilation on the first try.

### C. On-Device Apple Vision OCR + Local Document Extraction in Rust ([ADR-0005](./decisions/0005-llm-abstraction-and-os-credential-storage.md))
- **Problem:** Sending raw screenshots or entire folders of PDFs/DOCX files to cloud Vision LLMs is slow, expensive, and a major privacy risk.
- **Decision:** Extract text from `.pdf`, `.docx`, `.xlsx`, `.pptx`, and `.txt`/code files in pure Rust, and run **on-device macOS Apple Vision OCR (`VNRecognizeTextRequest`)** on screenshots/images locally before lexical pre-scoring and bounded excerpting (~28K char budget).
- **Outcome:** **Zero raw image bytes ever leave the user's computer**, dramatically lower token costs (works comfortably on Google Gemini free-tier rate limits), and deterministic citation verification prevents hallucinated file paths.

### D. Zero-Plaintext BYO Credentials in OS Keychain ([ADR-0005](./decisions/0005-llm-abstraction-and-os-credential-storage.md))
- **Problem:** Storing LLM API keys in SQLite, JSON config, or browser `localStorage` exposes user credentials to local malware or accidental backups.
- **Decision:** Rust writes API keys directly into the OS Keychain (`keyring` crate) under a strict allowlisted namespace (`llm.provider.<profile>.<provider>`). SQLite stores only opaque `secret_ref` metadata, and secret resolution routes are excluded from the workflow-callable capability catalog.
- **Outcome:** API keys never touch SQLite, logs, React state, or LLM tool visibility.

### E. Deterministic-First Automation & Fault-Tolerant Rollback (Milestone 4)
- **Problem:** Calling an LLM for every file-organization task is slow, costly, non-deterministic, and risky if a move fails halfway through.
- **Decision:** Build a reusable multi-signal deterministic tagging + SHA-256 duplicate-detection planner (`OrganizationPlan`), interactive dry-run preview, Write-Ahead `action_journal` logging, and conflict-safe `RollbackService`.
- **Outcome:** Zero-AI, instant, 100% offline file organization with guaranteed undo — and the exact same preview/apply/rollback pipeline will be reused directly by Milestone 6's Hybrid AI Organizer.

### F. Strict Process & Security Isolation ([ADR-0001](./decisions/0001-local-backend-lifecycle-and-ipc.md), [ADR-0002](./decisions/0002-desktop-execution-engine-and-native-ipc.md))
- **Problem:** Exposing OS APIs or local services without authentication allows malicious web pages or local processes to hijack desktop automation.
- **Decision:** Bind both local servers strictly to `127.0.0.1` on ephemeral ports, inject per-launch 32-byte cryptographic tokens via environment variables (`X-Session-Token`, `X-Native-Token`), enforce Origin validation, and keep privileged native routes invisible to React/Tauri commands.
- **Outcome:** Defense-in-depth local security boundary with crash isolation between UI, orchestrator, and native host.
