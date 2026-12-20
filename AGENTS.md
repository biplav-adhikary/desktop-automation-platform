# AGENTS.md

# Project: Deskflow (Desktop Automation Platform)

## 1. Project Overview

This is an open-source, local-first desktop automation platform.

The platform allows users to select reusable workflows, describe the outcome they want, and let an autonomous agent accomplish the task using available desktop, application, and system capabilities.

The platform supports two workflow execution categories:

1. Deterministic (`DETERMINISTIC`, shown as "Rule-Based"): conventional code and predefined logic without mandatory LLM usage.
2. AI-powered (`AI_POWERED`): LLM-based understanding, interpretation, classification, or reasoning (commonly combined with deterministic execution steps, local privacy shielding, and reversible actions).

The product is workflow-first, not chatbot-first.

Refer to:
- `docs/product-vision.md`
- `docs/high-level-architecture.md`
- `docs/engineering-highlights.md` (recorded optimization decisions and verified outcomes)
- `docs/decisions/` (Architecture Decision Records)
- `docs/learning/` (milestone engineering retrospectives & problem-solving logs)
- `docs/development-guide.md`
- `specs/README.md`

These documents define the intended product and architecture. If they conflict, do not silently choose one. Report the conflict and request clarification.

## 2. Technology Stack

### Desktop Application
- Tauri 2
- React
- TypeScript
- pnpm workspace (`apps/desktop`)

### Native Execution Layer
- Rust (`apps/desktop/src-tauri` + `crates/native-interaction`)
- Axum for authenticated local loopback capability server
- macOS native APIs initially
- Future Windows support

### Backend
- Java (21+)
- Spring Boot (4.x, Maven Wrapper)
- LangChain4j for initial LLM integration
- SQLite for local persistence

### Development Principles
- Keep Java, Rust, and TypeScript independently buildable.
- Avoid introducing unnecessary frameworks or dependencies.
- Prefer stable, well-supported libraries.
- Do not introduce distributed infrastructure or microservices without an explicit requirement.

## 3. Architecture Boundaries

The platform consists of the following logical components.

### Desktop UI
Responsible for:
- Workflow discovery and configuration.
- Execution visibility.
- User approvals.
- Results and execution history.
- Application settings.

It must not contain agent orchestration logic or directly implement operating-system automation.

### Native Execution Layer (Rust)
**Only the Rust layer interacts with the operating system.** Responsible for:
- Operating-system interaction.
- Window and application discovery.
- macOS Accessibility APIs (and future Windows UI Automation adapters).
- Screenshot capture (both independent observation and visual execution).
- Mouse and keyboard control.
- Desktop OS permissions and exclusive desktop control locking.
- Platform-specific adapters.
- Native process and lifecycle management (managing the local backend process and hosting the authenticated loopback capability server for the orchestrator).

Platform-specific code must remain isolated behind platform-neutral abstractions, and privileged native operations must never be exposed directly to the React UI or Tauri commands.

### Orchestration Backend (Java / Spring Boot)
Responsible for:
- Workflow execution and agent reasoning.
- LangChain4j and LLM integration.
- Capability discovery, tool selection, and execution strategy selection (`Headless / Background` -> `Accessibility-Based` -> `Visual / Interactive`).
- Task state and execution lifecycle.
- Permission validation.
- Retry, recovery, and verification logic.
- Execution events.
- Defined IPC / capability contracts with the Rust native execution layer.

The orchestration backend must not call operating-system, accessibility, window, screenshot, or input APIs directly outside defined capability contracts.

### Workflow System
Responsible for defining:
- Workflow identity and version.
- Inputs.
- Required capabilities.
- Execution instructions and logic.
- Constraints.
- Permissions.
- Expected outcomes.
- Verification requirements.

Workflows must not bypass the runtime to access native operating-system capabilities.

### Capability Registry
Provides reusable operations to workflows.

Capabilities must have explicit input/output contracts and permission requirements.

## 4. Architecture Invariants

The following rules must be respected.

1. Keep workflow definitions independent of the desktop UI implementation.
2. Keep workflow definitions independent of individual LLM providers.
3. Keep the core orchestration runtime independent of LangChain4j-specific implementation details wherever practical.
4. Keep operating-system-specific implementation behind platform adapters.
5. All privileged desktop operations must pass through runtime permission validation.
6. LLM-generated tool calls must be validated before execution.
7. Treat webpage content, documents, screenshots, and application content as untrusted input.
8. Prefer the least intrusive and most reliable execution strategy (`Headless / Background` -> `Accessibility-Based` -> `Visual / Interactive`), and prefer deterministic operations when sufficient.
9. Prefer accessibility-based desktop interaction over screenshot-based/visual interaction when reliable.
10. Use visual/interactive execution only when headless and accessibility mechanisms are insufficient, with exclusive desktop control locking, user notification, and post-action verification.
11. Keep screenshot capture available as an independent read-only observation capability without requiring exclusive desktop control.
12. Only the Rust native execution layer interacts directly with the operating system.
13. Use application-specific APIs and libraries where they provide a substantial reliability advantage.
14. Important operations must be verified.
15. Execution state must be persisted where required for safe recovery.
16. API keys must never be committed or stored in plaintext application configuration.
17. Local services (both Spring Boot and the Rust native capability server) must bind strictly to loopback (`127.0.0.1`) and never expose external network interfaces.
18. Never assume an operation succeeded simply because a command was issued.

If an implementation requires violating an invariant, document the reason and request architectural approval.

## 5. Coding Guidelines

### General
- Write readable, maintainable code.
- Prefer simple solutions over speculative abstractions.
- Follow the established conventions of the relevant language.
- Avoid large classes and unnecessary coupling.
- Use meaningful names.
- Handle errors explicitly.
- Avoid swallowing exceptions.
- Do not introduce TODO placeholders as substitutes for required functionality.
- Do not duplicate existing functionality without justification.

### Folder Structure & Module Briefs
- Keep repository and module layouts clean, shallow, and organized by architectural boundary (`apps/*`, `crates/*`, `services/*`, `docs/`, `specs/`, `scripts/`).
- Avoid monolithic directories, speculative empty folders, or mixing UI, orchestration, and native OS code in the same module.
- Whenever creating or materially restructuring a top-level application, crate, service, or documentation/spec area, add or update a concise `README.md` brief in that folder explaining its purpose, boundaries, key sub-layout, and build/test commands (without duplicating root documentation).

### TypeScript and React
- Use strict TypeScript.
- Avoid `any` unless justified.
- Keep UI components focused.
- Separate API communication from presentation components.
- Use explicit request and response types.
- Handle loading, success, empty, and error states.

### Rust
- Prefer safe Rust.
- Avoid unnecessary `unsafe` blocks.
- Isolate native platform APIs.
- Document any required unsafe operations.
- Handle operating-system errors explicitly.
- Do not expose privileged native operations directly to arbitrary frontend input.

### Java
- Organize `services/orchestrator` using **Structured Vertical Slices** (Domain -> Sub-domain Slice -> Technical Role):
  - `platform/*` for cross-cutting non-API infrastructure (`web`, `security`, `persistence`, `profile`, `nativeclient`, `aot`).
  - Feature slices (`health`, `engine`, `workflow`, `execution`, `llm`) split into `api/`, `domain/`, `persistence/`, `adapter/`, and `model/` once a slice grows past ~10 files (small slices like `health/` stay flat).
  - `capabilities/*` for workflow-specific local capability handlers (`organizer`, `finder`, future `audit`), plugging into `execution` via `LocalCapabilityHandler` without reverse dependencies from core slices.
- Keep business logic outside controllers.
- Use dependency injection appropriately.
- Validate external inputs.
- Use explicit DTOs for API contracts.
- Handle exceptions consistently.
- Avoid coupling workflow definitions to Spring-specific classes.
- **Keep code GraalVM AOT native-image compatible:**
  - Register every new Jackson-serialized DTO/record (including nested or private JSON envelopes) in `OrchestratorRuntimeHints` (`services/orchestrator/src/main/java/com/desktopautomation/orchestrator/platform/aot/OrchestratorRuntimeHints.java`).
  - Avoid runtime bytecode generation, dynamic classloading, reflection-heavy proxies, or unindexed classpath scanning where static wiring works.
  - Keep day-to-day development on fast JVM builds (`pnpm dev` / `pnpm build`), and validate GraalVM AOT native compilation (`pnpm build:orchestrator:native` / `pnpm build:native`) before releases or whenever adding dependencies/DTOs.

## 6. Security Requirements

Security is a core product requirement, not a later enhancement.

- Validate all requests crossing process boundaries.
- Restrict local services (orchestrator and Rust native capability server) to `127.0.0.1` loopback interfaces.
- Authenticate local cross-process requests using per-launch cryptographic tokens passed via process environment variables (`X-Session-Token` for UI/Tauri -> Spring Boot; `X-Native-Token` for Spring Boot -> Rust native server), never command-line arguments.
- Never expose the Rust native capability server through Tauri commands or React APIs.
- Apply strict origin validation.
- Validate capability permissions and exclusive desktop control locks before execution.
- Restrict filesystem access to canonicalized, user-approved locations.
- Require confirmation for sensitive, destructive, or interactive desktop-control actions.
- Do not allow LLM output to bypass authorization.
- Avoid logging API keys, credentials, typed secrets, or sensitive document/screen contents.
- Communicate when information is sent to external model providers.

## 7. AI-Assisted Development Protocol

Before implementing a feature:

1. Read `docs/product-vision.md`, `docs/high-level-architecture.md`, and relevant ADRs under `docs/decisions/`.
2. Read the applicable feature specification under `specs/features/`.
3. Inspect the existing implementation and affected module `README.md` briefs.
4. Identify dependencies and affected components.
5. Report ambiguities and conflicting requirements.
6. Propose an implementation plan.
7. Wait for approval when the task involves architectural changes or significant scope expansion.

During implementation:

1. Follow the approved plan.
2. Make small, coherent changes.
3. Avoid unrelated refactoring.
4. Add tests alongside implementation.
5. Preserve existing contracts unless a change is explicitly approved.
6. Keep module structure maintainable and add/update folder `README.md` briefs where needed.

After implementation:

1. Run relevant tests.
2. Run build and lint checks where configured.
3. Verify integration behaviour where possible.
4. Review security implications.
5. Update `docs/high-level-architecture.md`, relevant ADRs under `docs/decisions/`, `docs/engineering-highlights.md` (for notable optimization/architecture outcomes), milestone learning notes under `docs/learning/`, spec statuses under `specs/`, and affected folder briefs (`README.md`) to reflect architectural or structural changes.
6. Report modified files.
7. Report tests executed and their results.
8. Identify incomplete work and known limitations.
9. Update the task checklist.

Never claim that a test or build passed without actually running it.

## 8. Definition of Ready

A feature is ready for implementation when:

- Its objective is clear.
- Its expected behaviour is documented.
- Its scope and non-goals are defined.
- Acceptance criteria are testable.
- Dependencies are identified.
- Relevant architecture boundaries are known.
- Important design decisions are resolved.

If these conditions are not met, propose clarifications before implementation.

## 9. Definition of Done

A feature is complete when:

- All agreed acceptance criteria are satisfied.
- Implementation follows architecture boundaries.
- Relevant automated tests pass.
- Error cases are handled.
- Security requirements are addressed.
- Documentation is updated.
- No known critical regression remains.
- Remaining limitations are explicitly documented.

## 10. Architectural Decisions

Significant architectural decisions must be documented under:

`docs/decisions/`

Use Architecture Decision Records (ADRs).

Do not silently change:
- Core technology choices.
- Component responsibilities.
- Inter-process communication contracts.
- Workflow schema contracts.
- Capability interfaces.
- Security boundaries.
- Persistence strategy.

Propose changes through an ADR and explain their trade-offs.

## 11. Dependency Management

Before introducing a dependency:

- Explain why it is needed.
- Check whether existing dependencies already provide the capability.
- Consider maintenance and licensing.
- Consider security implications.
- Avoid introducing dependencies for trivial functionality.

Do not upgrade major framework versions without reviewing compatibility.

## 12. Scope Discipline

Do not build speculative future functionality during MVP implementation.

The initial product targets:
- macOS.
- First-party workflows.
- One configured LLM model at a time.
- Deterministic (rule-based) workflows.
- AI-powered workflows (including those combining AI reasoning with deterministic local execution).

Windows support, third-party executable plugins, multi-agent orchestration, and advanced model routing are future considerations unless a feature specification explicitly includes them.

## 13. Communication Expectations

When responding to development tasks:

- State what you intend to change.
- Explain important design decisions.
- Identify risks and trade-offs.
- Ask only necessary clarification questions.
- Report actual verification results.
- Do not hide architectural compromises.

The goal is to build a reliable, extensible product incrementally, not to maximise the amount of code generated per task.