# High-Level Technical Architecture

Deskflow — Open-Source, Local-First Desktop Automation Platform

Version 1.0  |  Architecture baseline for MVP planning

This document defines the proposed high-level architecture for a local-first desktop automation platform. It translates the product vision into component boundaries, runtime flows, and implementation choices without locking the project into premature low-level designs.

# Document Status

| Label | Meaning |
| --- | --- |
| Confirmed decision | A product or technology decision already made in the prior product discussion. |
| Proposal | A recommended technical direction that should be validated during implementation. |
| Open question | A decision intentionally deferred because it depends on evidence, team preference, or MVP learning. |

# Executive Summary

The platform is a desktop application that lets users run reusable workflows across files, applications, and system resources. It combines deterministic automation, AI-assisted reasoning, and universal desktop interaction while keeping orchestration, state, credentials, and execution local by default.

The recommended MVP is a vertical slice: a Tauri 2 desktop shell with a React/TypeScript interface; a Rust native layer for desktop and macOS interaction; and a local Java Spring Boot process for workflow orchestration. The UI presents workflow discovery, configuration, execution status, approvals, and results. The backend owns durable workflow execution and policy evaluation. Rust owns privileged native interaction. Each boundary is explicit and testable.

CONFIRMED: The user-facing application is Tauri 2 with React and TypeScript; the native layer is Rust; the local orchestration backend is Java Spring Boot; and LangChain4j is used behind framework-independent contracts.

CONFIRMED: MacOS is the first native target. Cross-platform support is achieved by stable interfaces plus platform adapters, not by pretending every operating system has identical automation primitives.

PROPOSAL: Start as a single local product with three cooperating processes/modules, then evolve package and repository boundaries only when evidence warrants it.

# 1. Goals and Architectural Principles

| Goal | Architectural implication |
| --- | --- |
| Local-first | Workflow runtime, state, logs, workflow packages, and secrets remain on the device. External AI or APIs are opt-in and disclosed per execution. |
| Workflow-first | The primary product unit is a versioned workflow package with inputs, permissions, logic, completion criteria, and presentation metadata. |
| Appropriate AI | Use deterministic code for predictable actions; use models only for interpretation, classification, planning, or ambiguity. |
| Universal interaction | Prefer semantic desktop accessibility. Fall back to visual interaction only with verification. Prefer application APIs when they are safer and available. |
| Extensibility | New workflows, capabilities, providers, and platform adapters can be added without rewriting the shell or runtime. |
| Transparency | All executions emit human-readable lifecycle events, a result summary, and an audit trail of material actions. |
| Safety | Capabilities declare their effects and permissions; policy and user approval gate sensitive, destructive, external, or high-impact actions. |

## Non-goals for the first MVP

- A fully autonomous general-purpose computer-use agent that can operate every desktop application without workflow constraints.
- Enterprise multi-user tenancy, cloud synchronization, distributed workers, and a marketplace with untrusted third-party code.
- Feature parity across macOS, Windows, and Linux on day one.
# 2. Decision Register

| Area | Status | Decision or direction |
| --- | --- | --- |
| Product model | Confirmed | Open-source, local-first desktop automation platform with reusable workflows. |
| MVP coverage | Confirmed | Ship one deterministic, one AI-powered, and one hybrid workflow. |
| Desktop shell | Confirmed ([ADR-0004](./decisions/0004-desktop-ui-design-system.md)) | Tauri 2 + React/TypeScript with Tailwind CSS v4, shadcn/ui (Radix UI), Lucide React, Motion, selective React Bits accents, `@tanstack/react-query` (server/IPC state), and `zustand` (UI/chrome state). |
| Native layer | Confirmed | Rust (`crates/native-interaction`), with isolated native adapters for **macOS** (`AXUIElement`, CoreGraphics, Vision OCR, Touch ID, Keychain) and **Windows** (`IUIAutomation` mapped to canonical `AX*` roles, Win32 GDI/`SendInput`, `Windows.Media.Ocr`, NTFS Mark-of-the-Web, Windows Hello, Credential Manager). |
| Orchestration | Confirmed | Local Java Spring Boot backend. |
| Agent framework | Confirmed ([ADR-0005](./decisions/0005-llm-abstraction-and-os-credential-storage.md)) | LangChain4j `1.24.1` raw provider modules isolated behind a framework-independent `ModelGateway` domain contract. |
| Data store | Confirmed ([ADR-0003](./decisions/0003-workflow-package-format-and-sqlite-persistence.md)) | SQLite (`WAL` mode) accessed via Spring JDBC (`JdbcClient`) + `sqlite-jdbc` + Flyway migrations, with local `profile_id` tenancy and composite/partial indexes. |
| Desktop engine | Confirmed | Accessibility-first, visual fallback, application APIs when appropriate. |
| LLMs | Confirmed ([ADR-0005](./decisions/0005-llm-abstraction-and-os-credential-storage.md)) | Provider/model abstraction (Google Gemini, OpenAI, Ollama); BYO keys in OS Keychain via Rust `SecretStore`; Settings-time Cloud privacy disclosure & consent. |
| Repository layout | Confirmed (MVP) | Monorepo (`apps/desktop`, `services/orchestrator`, `crates/native-interaction`, `docs/`, `specs/`, `scripts/`) with independently buildable modules. |
| Backend ↔ Rust IPC | Confirmed ([ADR-0002](./decisions/0002-desktop-execution-engine-and-native-ipc.md)) | Loopback HTTP/JSON (`127.0.0.1:<ephemeral>`) hosted via Axum inside `apps/desktop/src-tauri` with per-launch `X-Native-Token` via environment variables. |
| Plugin trust model | Open question | Define in-process versus isolated plugin execution before accepting untrusted packages. |

# 3. System Context and Component Topology

The architecture separates interaction, orchestration, and native effects. No component should quietly absorb another component’s responsibility: the UI does not directly perform privileged operations, the model does not receive raw native privileges, and the Rust layer does not own workflow policy.

| Layer | Primary components | Responsibility |
| --- | --- | --- |
| Desktop experience | Tauri 2 host; React/TypeScript UI | Workflow catalogue, configuration forms, live execution view, control-lock indicators, approvals, results, provider settings. |
| Local orchestration | Spring Boot service; workflow runtime; strategy selector; policy engine; event hub | Workflow execution & agent reasoning, LangChain4j/LLM integration, capability discovery & strategy selection (`Headless` -> `Accessibility` -> `Visual`), task state, permission validation, retry/recovery/verification, execution events. |
| Native execution | Rust (`apps/desktop/src-tauri` + `crates/native-interaction` Axum capability server); platform adapters | Sole layer interacting with the OS: window/app discovery, macOS Accessibility APIs, independent & visual screenshot capture, mouse/keyboard control, desktop permissions & exclusive control locking, scoped headless OS ops, native process lifecycle. |
| Extensions | Workflow packages; capability providers; model providers; platform adapters | Versioned additions constrained by declared contracts and permissions. |
| Local data | SQLite; encrypted secret storage; execution artifacts | Durable state, audit trail, package metadata, configuration, credentials references, replay/debug evidence. |
| External optional | LLM APIs; application APIs; websites | Used only by workflows and permissions that explicitly allow them. |

## Logical Request Flow

| Step | Flow |
| --- | --- |
| 1. Configure | React collects declared workflow inputs and shows required permissions/model needs. |
| 2. Start | Tauri sends a local authenticated IPC request to Spring Boot to create an execution. |
| 3. Plan and run | Runtime resolves the workflow, policy, capabilities, and provider; emits events while executing steps. |
| 4. Effect | Backend requests a capability. Rust performs allowed native work through a typed, local channel. |
| 5. Observe | Rust returns normalized observations/results; backend verifies progress and persists the journal. |
| 6. Present | Events stream to React; approval-required events pause progress until the user decides. |
| 7. Finish | Runtime writes final status, artifacts, verification evidence, and a human-readable summary. |

# 4. Desktop UI: Tauri 2, React, and TypeScript

CONFIRMED: Use Tauri 2 with React/TypeScript for the desktop UI.

Tauri is the desktop host, not the workflow engine. Its role is to package the application, expose narrow native commands, manage the webview lifecycle, and establish local communication. React renders schema-driven workflow forms and event-driven execution views.

| UI area | Responsibility | Boundary |
| --- | --- | --- |
| Workflow catalogue | Browse installed packages, show capability/permission/model requirements, launch configuration. | Reads package metadata and availability; never executes native actions directly. |
| Workflow configuration | Render inputs from workflow schemas; validate local form state; preview declared impact. | Sends validated request to backend. |
| Execution center | Timeline, current state, logs fit for users, pause/cancel, approvals. | Subscribes to durable execution events; can reconnect after a window reload. |
| Results and journal | Summaries, changed resources, skipped items, verification, open-in-Finder/app shortcuts. | Reads backend result data; requests safe native reveal/open actions. |
| Settings | Provider setup, key management handoff, permission settings, package administration. | Key values are not retained in React state longer than needed. |

## UI design constraints

- Build forms from workflow-declared JSON-schema-like input definitions; avoid workflow-specific UI forks when a generic control will do.
- Show meaningful progress such as “Scanning Downloads” and “Waiting for approval”; do not expose private chain-of-thought or raw model internals.
- An execution continues if the UI window is hidden or recreated. The UI reconnects using execution ID and last event sequence number.
- Use a typed client generated or hand-maintained from an explicit local API contract; do not share backend implementation objects into React.
# 5. Native and Desktop Interaction Layer

CONFIRMED: Rust owns native/macOS interaction and sits behind capability contracts.

The Universal Desktop Interaction Engine is an adapter-based service that chooses the safest viable interaction method for each action. A capability request expresses intent and target criteria; it does not prescribe a brittle coordinate script unless the workflow explicitly requires a visual fallback.

| Interaction route | Use when | Strengths | Controls |
| --- | --- | --- | --- |
| Headless / Background | Filesystem, document processing, APIs, or Playwright browser automation suffice. | Zero UI intrusion, deterministic, fastest and safest. | Scoped path/domain grants, capability policy, canonicalized OS access via Rust. |
| Accessibility-Based | Target GUI app exposes an accessibility tree. | Semantic roles, labels, values, and actions without taking over physical mouse/keyboard. | macOS Accessibility permission, bounded tree traversal, target validation, post-action verification. |
| Visual / Interactive | Headless and accessibility routes are insufficient. | Works on custom-rendered or poorly exposed UIs; screenshot capture also works independently as read-only observation. | Exclusive desktop control lock (`ControlLockManager`), user notification & interruption hook, `Screen Recording` + input permissions, post-action verification. |

## Engine contracts

| Contract | Example responsibilities |
| --- | --- |
| DesktopObservationPort | List windows, inspect focused app, query accessibility elements, capture bounded screenshots, return normalized element identities. |
| DesktopActionPort | Focus window, invoke accessible action, enter text, select menu item, scroll, click visual target, wait for state change. |
| ApplicationIntegrationPort | Perform app-specific authenticated operations where APIs are better than UI automation. |
| PlatformAdapter | Implement macOS first; later provide Windows and Linux equivalents without changing workflow semantics. |
| Verifier | Confirm expected UI, file, API, or semantic state after a material action. |

macOS implementation should start with window discovery, Accessibility API inspection, element lookup by role/name/value, click/press/set-value, focused-app checks, and permission diagnostics. Screen-based interaction belongs behind an explicit adapter and must always produce enough evidence to verify the expected state.

# 6. Orchestration Backend and Framework Boundary

CONFIRMED: Use a local Java Spring Boot backend and LangChain4j behind framework-independent contracts.

Spring Boot is the long-lived local runtime. It owns execution state, scheduling, policy, package resolution, events, persistence, and the orchestration of deterministic code, model calls, and capabilities. LangChain4j is an implementation detail for AI-assisted work, not the workflow runtime’s public API.

| Domain contract | Purpose | Framework mapping (proposal) |
| --- | --- | --- |
| WorkflowExecutor | Starts/resumes/cancels a workflow and advances state deterministically. | Spring service coordinating workflow nodes. |
| PlanningService | Converts an allowed goal and context into a constrained plan or decision. | LangChain4j agent/service or a non-AI planner. |
| ModelGateway | Requests completion, structured output, embeddings, or tool-oriented responses. | LangChain4j model adapters. |
| CapabilityInvoker | Requests an allowed capability and returns typed result/evidence. | Local IPC clients to Rust or Java capability implementations. |
| PolicyEvaluator | Decides allow, deny, or require approval based on capability, arguments, workflow, and user grants. | Pure domain service with persistence-backed grants. |
| ExecutionEventPublisher | Writes ordered lifecycle events for UI and diagnostics. | Transactional outbox/event stream within Spring Boot. |

## Why the boundary matters

LangChain4j is Java-specific even though its concepts are portable. Keeping framework classes at the adapter edge lets the project replace it, add a simpler structured-output path, or move selected services to another language without rewriting workflows or UI contracts.

# 7. Workflow Runtime and Extensible Packages

CONFIRMED: Workflows are extensible, reusable platform units supporting deterministic (`DETERMINISTIC`) and AI-powered (`AI_POWERED`) execution (where AI-powered workflows may combine LLM reasoning with deterministic local execution steps).

A workflow package contains user-facing metadata, typed input/output schemas, required capabilities and permissions, execution graph or code entry point, policy constraints, completion criteria, test fixtures, and version metadata. Packages specify intent and requirements; implementations bind those requirements to installed capabilities.

| Package manifest field | Purpose |
| --- | --- |
| identity and version | Stable workflow ID, semantic version, publisher/trust metadata. |
| presentation | Name, category, descriptions, icon, input form schema, result summary schema. |
| execution mode | Deterministic (`DETERMINISTIC`) or AI-powered (`AI_POWERED`); connectivity requirement. |
| capability requirements | Named capability contracts, minimum versions, declared effect classes. |
| model requirements | Optional capabilities such as structured output, vision, tool use, context size; not a fixed vendor model. |
| policy declaration | Filesystem scopes, application targets, network domains, destructive/external actions, approval points. |
| verification and recovery | Success assertions, compensations where feasible, retry/idempotency hints. |

## Runtime model

- Treat execution as a durable state machine: queued, validating, awaiting-permission, running, awaiting-approval, paused, compensating, succeeded, failed, cancelled.
- Each step receives an execution context with workflow inputs, granted permissions, scoped handles, cancellation token, event emitter, and journal writer.
- Deterministic nodes execute code or capability calls. AI nodes ask the ModelGateway for constrained structured decisions and can compose with deterministic nodes to keep filesystem/system effects predictable and reversible.
- Store checkpoints before external or material effects so cancellation, retry, and recovery have a known boundary.
# 8. Capability Registry and Policy

The capability registry is the platform’s control plane for what can be done. It maps stable, framework-neutral capability names to available implementations, eligibility, effect metadata, platform support, and permission requirements.

| Registry record | Example |
| --- | --- |
| Capability ID | desktop.accessibility.invoke@1, filesystem.move@1, model.structured-output@1 |
| Contract and schema | Typed request/result contracts, semantic version, validation rules. |
| Effects | Read, write, delete, execute, network, external communication, credential access. |
| Constraints | Supported OS, app target, path/domain scope, rate/retry limits, user-grant requirements. |
| Implementation | Rust native provider, Java local provider, app API adapter, or later sandboxed plugin. |
| Health and availability | Installed/versioned, permission state, provider connection state, self-test result. |

## Policy decision sequence

1. Workflow requests a capability with typed arguments and declared purpose.
1. Registry resolves a compatible local implementation and checks platform availability.
1. Policy evaluates workflow declaration, user grants, resource scope, effect class, and current execution state.
1. If allowed, invoke; if approval is required, emit an approval event and suspend; if denied, return a structured denial.
1. Record the decision and material effect in the execution journal.
# 9. Model and Provider Abstraction

CONFIRMED: Model providers must be plug-and-play, allow BYO keys, and recommend suitable models by required capabilities rather than hard-coding a vendor.

The model layer chooses among configured providers without leaking vendor-specific SDK types into workflows. A workflow asks for capabilities and quality/cost/latency preferences; the resolver offers eligible configured models and explains its recommendation.

| Abstraction | Responsibility |
| --- | --- |
| ProviderAdapter | Authenticates, discovers supported models where practical, invokes vendor/local runtime, normalizes errors and usage. |
| ModelDescriptor | Declares capabilities: text, vision, structured output, tool calling, context window, locality, cost tier, privacy note. |
| ModelGateway | Offers typed operations: generate structured decision, classify, extract, summarize, embed, vision analysis. |
| RecommendationEngine | Ranks compatible models using workflow requirements, user preference, configured providers, privacy mode, and observed reliability. |
| SecretProvider | Stores references to BYO API keys in OS secure storage; SQLite holds metadata/reference only. |

## MVP recommendations

| Need | Recommended model properties | MVP position |
| --- | --- | --- |
| Simple classification/extraction | Fast, low-cost, reliable structured output | Support a cloud free-tier provider for synthetic/non-sensitive testing; make limits visible. |
| Document understanding | Strong structured output; adequate context; optionally vision | Offer a clear data-disclosure notice and human review for uncertain results. |
| Visual desktop fallback | Vision, low latency, reliable grounding/tool use | Treat as experimental; require verification and conservative confidence thresholds. |
| Offline/private work | Local runtime compatibility and acceptable quality | Design adapter now; implementation may follow after core MVP. |

The provider recommendation is advisory. Users select a configured provider/model and can override recommendations. Workflows must degrade clearly when no eligible model is available.

# 10. Persistence, IPC, Security, and Permissions

CONFIRMED: SQLite is the durable local store.

| Data class | Storage approach |
| --- | --- |
| Execution metadata and state | SQLite with schema migrations, transaction boundaries, execution IDs, checkpoint/version fields. |
| Events and audit journal | SQLite append-oriented event table; retain enough structured detail for support and result reconstruction. |
| Workflow/package metadata | SQLite index plus immutable package files on local disk. |
| Large artifacts | Filesystem object/artifact directory referenced by SQLite; integrity hash and retention policy. |
| Credentials | OS keychain/credential manager. SQLite stores opaque key references and provider settings only. |
| Sensitive logs/screenshots | Opt-in/minimized capture, encrypted where practical, retention controls, redaction before UI display. |

## Local IPC proposal

Use a local authenticated control channel between Tauri/UI and Spring Boot, and a separate typed local channel between Spring Boot and Rust native services. Bind loopback-only or use an OS-local transport; generate a per-install or per-launch secret; verify peer identity where the platform supports it; and do not expose an unauthenticated network listener.

| Boundary | Recommended protection |
| --- | --- |
| UI ↔ backend | Rust-mediated Tauri IPC + loopback `127.0.0.1` HTTP with per-launch `X-Session-Token` kept in Rust ([ADR-0001](./decisions/0001-local-backend-lifecycle-and-ipc.md)). |
| Backend ↔ Rust | Authenticated loopback `127.0.0.1:<ephemeral>` HTTP/JSON (Axum) with per-launch `X-Native-Token` via env vars; never exposed to React/Tauri commands ([ADR-0002](./decisions/0002-desktop-execution-engine-and-native-ipc.md)). |
| Workflow ↔ capability | Policy gate, argument validation, scoped resource handles, exclusive control lock for visual input, user approvals, audit event. |
| Model provider | BYO key via OS secret store; outbound disclosure indication; provider-specific TLS/SDK protections. |

## Permission experience

- Explain why a workflow asks for access before it runs, in user language.
- Separate one-time operating-system permissions (for example macOS Accessibility) from workflow-scoped grants (for example a selected folder).
- Require confirmation for destructive, external, or wide-scope actions; allow users to grant a narrowly-scoped remembered policy where appropriate.
- Make denied permissions recoverable: detect, explain, deep-link to settings where safe, and resume instead of forcing a restart.
# 11. Execution Lifecycle and Events

| State | Meaning | UI behavior |
| --- | --- | --- |
| Queued | Request has been persisted. | Show accepted execution and estimated next prerequisite. |
| Validating | Inputs, package version, capabilities, and policy are checked. | Show concise preflight progress. |
| Awaiting permission | Required OS/user permission is missing. | Explain the exact missing grant and offer recovery action. |
| Running | Runtime is advancing nodes and emitting ordered events. | Show meaningful activity, cancel/pause where supported. |
| Awaiting approval | A gated action needs an explicit user decision. | Show impact, target, and available choices; preserve context. |
| Paused | User or policy paused execution. | Allow resume/cancel; retain checkpoint. |
| Compensating | Runtime is applying safe rollback/cleanup actions. | Show what is being undone and any irrecoverable effects. |
| Succeeded / failed / cancelled | Terminal outcome with artifacts and verification. | Show summary, exceptions, and retry/next actions. |

Events should carry execution ID, monotonically increasing sequence, timestamp, state, user-readable message, structured payload type, and correlation/step ID. The backend persists events before or atomically with the state transition so the UI can replay after reconnecting.

# 12. Failure Handling and Reliability

| Failure category | Expected handling |
| --- | --- |
| Permission missing or revoked | Enter awaiting-permission; preserve checkpoint; guide user; revalidate after grant. |
| Target application changes or element not found | Re-observe state; retry within bounded policy; use alternate selector; escalate to user rather than blind clicking. |
| Visual ambiguity | Reject below confidence threshold; collect minimal evidence; request confirmation or fail safely. |
| Model unavailable/invalid output | Retry only when safe; provider fallback if configured; validate structured response; surface a recoverable workflow error. |
| Backend/UI restart | SQLite restores execution and event history; resume only from explicitly safe checkpoints. |
| Partial external effect | Journal idempotency keys and compensation options; mark uncertainty honestly when rollback cannot be guaranteed. |
| Package/capability version conflict | Resolve against manifest constraints; refuse unsafe substitution; communicate required update. |

## Reliability rules

- Every effectful capability has an idempotency/retry classification: safe to retry, retry with key, or never retry automatically.
- Never treat a model’s claim as proof of success. Verify observable filesystem, application, or API state.
- Use timeouts, cancellation propagation, circuit breakers for failing providers, and bounded retries with visible retry events.
- Prefer fail-closed for unknown targets, insufficient permissions, uncertain visual grounding, and undeclared network actions.
# 13. Cross-Platform Adapter Strategy

CONFIRMED: Start on macOS but design the contracts so Windows and Linux adapters can be added without changing workflows.

Workflow semantics should refer to capabilities such as “inspect accessible element” or “move file,” not AXUIElement, UI Automation, or a specific Linux accessibility library. Platform adapters translate contract requests and advertise supported features to the registry.

| Concern | macOS first | Future Windows | Future Linux |
| --- | --- | --- | --- |
| Accessibility | AX/Accessibility APIs and permission diagnostics | UI Automation adapter | AT-SPI adapter; desktop-environment variability |
| App/window discovery | macOS workspace/window APIs | Win32/UIA integration | Desktop-environment-specific adapters |
| Credential storage | Keychain | Credential Manager | Secret Service/keyring variants |
| Packaging | Tauri macOS bundle/notarization path | MSI/MSIX/code signing | AppImage/deb/rpm choices |
| MVP expectation | First-class implementation | Capability-by-capability parity | Best-effort after adapter validation |

# 14. Repository Organization: Decision to Make

OPEN QUESTION: Do not commit prematurely to monorepo or multi-repo. Make this decision after establishing build, release, and contribution needs.

| Option | Advantages | Costs / risks | Best fit |
| --- | --- | --- | --- |
| Monorepo | Atomic cross-layer changes; shared contracts; simpler coordinated releases; one contributor experience. | Heavier toolchain setup; language-specific builds may become noisy; access controls are coarse. | Early MVP with tightly coupled UI, Rust, Java, and packages. |
| Multi-repo | Independent release cycles; focused tooling; clearer ownership and external reuse. | Version coordination, contract drift, slower cross-layer changes, more release automation. | Mature ecosystem with independently adopted SDKs/adapters. |
| Hybrid | Core monorepo plus separately versioned SDK/package repos later. | Needs disciplined versioning and publishing; can become complex too early. | Likely evolution path if an external extension ecosystem grows. |

Recommended starting posture: use a monorepo for the MVP, with explicit module contracts and independently buildable folders. This is a proposal, not a locked architecture decision. Revisit when third-party extension authors, separate release cycles, or independent adoption of SDKs create clear pressure.

## Illustrative monorepo layout

| Path | Contents |
| --- | --- |
| apps/desktop | Tauri 2 host and React/TypeScript UI. |
| services/orchestrator | Spring Boot runtime, workflow engine, policy, persistence, provider adapters. |
| crates/native-interaction | Rust interaction contracts, macOS adapter, visual fallback abstractions. |
| contracts | Versioned API schemas and capability/workflow contracts; generated clients where useful. |
| packages/workflows | First-party workflow packages and fixtures. |
| packages/capabilities | Built-in non-native capability providers. |
| tests | End-to-end harnesses, fake apps, contract fixtures, security regression tests. |
| docs | Architecture decision records, package author guidance, threat model, release notes. |

# 15. Testing Strategy

| Level | Focus | Examples |
| --- | --- | --- |
| Unit | Pure policy, state transitions, selectors, package validation, provider normalization. | Deny undeclared filesystem scope; parse structured model response. |
| Contract | Cross-language request/result compatibility and capability versioning. | Java capability client ↔ Rust server schema fixtures. |
| Component | Adapter behavior using mock accessibility trees and fake provider servers. | Retry only idempotent operations; map missing AX permission. |
| Integration | Local stack with SQLite, IPC, and first-party packages. | Resume execution after backend restart; approval state persists. |
| End-to-end | Real packaged app against controlled fixtures/test applications. | Run a workflow from React and verify file/UI output. |
| Security/reliability | Permission bypass, path traversal, secret leakage, cancellation, crash recovery. | Workflow cannot invoke unregistered native command. |
| Golden/evaluation | AI prompts and workflow outcomes with curated non-sensitive datasets. | Classification confidence and structured-output validity. |

Desktop automation tests should avoid using uncontrolled production applications as the primary oracle. Build a small test fixture app or controlled sample documents/windows with stable accessibility identifiers. Maintain a manual compatibility matrix for the apps that matter to MVP users.

# 16. Deployment and Packaging

| Area | MVP approach |
| --- | --- |
| Desktop distribution | Tauri bundle packages the React assets and Rust host; launches the GraalVM CE AOT native `orchestrator` binary (with JVM JAR fallback for fast inner-loop dev — [ADR-0006](./decisions/0006-graalvm-aot-native-packaging.md)). |
| Backend lifecycle | Tauri starts, health-checks, and shuts down/restarts the local orchestrator process (native binary preferred, JVM fallback); runtime can continue independently while the UI is closed when policy permits. |
| Native service lifecycle | Run in-process with Tauri or as a constrained companion service based on IPC/sandboxing needs; expose only registered operations. |
| Updates | Signed application updates; version compatibility checks between UI, backend, native layer, contracts, and workflow packages. |
| Database migration | Transactional SQLite migrations with backup/rollback plan and schema compatibility gate. |
| macOS requirements | Code signing/notarization path, Accessibility permission onboarding, clear privacy/permission explanation. |
| Open-source release | Reproducible builds where possible, dependency/license inventory, contributor setup, security reporting channel. |

# 17. MVP Vertical Slices and Phased Milestones

CONFIRMED: The MVP demonstrates the platform through one deterministic, one AI-powered, and one hybrid workflow.

| Milestone | Outcome and acceptance focus |
| --- | --- |
| 0. Architecture spike | Define contracts, local IPC choice, package manifest, state machine, and macOS permission proof. Demonstrate UI → backend → Rust → UI round trip. |
| 1. Desktop foundation | Tauri + React shell; workflow catalogue/config form; Spring Boot health-managed local runtime; SQLite migration baseline; event stream UI. |
| 2. Native interaction foundation | macOS window/accessibility discovery, semantic element lookup/action, permission diagnostics, controlled test fixture app. |
| 3. Workflow/runtime foundation | Package loader, registry, policy gate, execution journal, pause/cancel/approval, durable checkpoints. |
| 4. Deterministic workflow | Example: Downloads tidy-up using explicit rules and folder/file scopes. Verify planned and actual moves; provide journal and safe retry. |
| 4.5. Desktop UI foundation | Linear/Raycast/Arc-inspired design system (`shadcn/ui`, Tailwind CSS v4, Lucide, Motion, selective React Bits), first-time onboarding, huge workflow widget thumbnails, `⌘K` command palette, and Activity/Approvals center ([Spec 0004](../specs/features/0004-desktop-ui-foundation.md)). |
| 5. AI-powered workflow | Implemented ([Spec 0005](../specs/features/0005-ai-document-finder.md)): `Document Finder` with LangChain4j `ModelGateway`, OS Keychain secrets, local PDF/Office/Apple Vision OCR extraction, Settings-time Cloud consent, and deterministic citation verification. |
| 6. Hybrid workflow | Example: Classify selected documents with AI, present a proposed organization plan, obtain approval, then move files deterministically and verify results. |
| 7. Hardening and packaging | Crash recovery, permission denial paths, provider failures, end-to-end suite, signed local package, installation/onboarding. |

## Representative MVP workflows

| Mode | Workflow | Why it proves the platform |
| --- | --- | --- |
| Deterministic | Downloads Tidy-Up: organize a user-selected Downloads scope using declarative rules for file type/date/name, with preview and undo journal where feasible. | Tests schema-driven configuration, filesystem capabilities, scoped permissions, execution journal, verification, and no-model operation. |
| AI-powered | Document Finder: search a selected folder using a natural-language description and return ranked documents with short summaries/reasons. | Tests provider abstraction, BYO key flow, local privacy disclosure, semantic extraction, and results presentation without risky side effects. |
| Hybrid | Smart Document Organizer: AI classifies documents into user-approved categories; deterministic code proposes and performs moves after approval. | Tests structured AI decisions, approval gates, capability policy, durable state, compensation/journal, and verification. |

# 18. Open Questions and Next Decisions

| Question | Why it matters | Recommended next action |
| --- | --- | --- |
| Backend-to-Rust transport | Decided ([ADR-0002](./decisions/0002-desktop-execution-engine-and-native-ipc.md)) | Loopback HTTP/JSON (`127.0.0.1:<ephemeral>`) via Axum with `X-Native-Token`. |
| In-process vs companion native engine | Decided ([ADR-0002](./decisions/0002-desktop-execution-engine-and-native-ipc.md)) | Host `crates/native-interaction` Axum server inside `apps/desktop/src-tauri` for MVP; extract standalone daemon only if headless-without-UI execution requires it. |
| Workflow package execution format | Decided ([ADR-0003](./decisions/0003-workflow-package-format-and-sqlite-persistence.md)) | Declarative JSON packages (`workflows/<id>/workflow.json`) with built-in primitives (`TOOL`, `CONDITION`, `APPROVAL`, `VERIFY`, reserved `LLM`); defer untrusted executable plugins. |
| Model recommendation inputs | Affects user trust and reproducibility. | Define transparent static capability rules first; add telemetry-based ranking only with explicit opt-in. |
| Undo semantics | Decided ([ADR-0003](./decisions/0003-workflow-package-format-and-sqlite-persistence.md)) | Every workflow declares `REVERSIBLE`, `COMPENSATABLE`, or `IRREVERSIBLE`; mutating actions are recorded in SQLite `action_journal` with compensation metadata. |
| Backend runtime packaging | Decided ([ADR-0006](./decisions/0006-graalvm-aot-native-packaging.md)) | Platform-native GraalVM CE AOT executable (`-Pnative`) for release builds (zero bundled JRE, ~3.5× faster startup, -65% RAM), keeping JVM JAR for fast dev loops. |
| Repository topology | Decided (MVP) | Monorepo with independently buildable modules; revisit only if third-party SDK adoption warrants splitting. |
| Data retention/privacy defaults | Affects user trust and disk usage. | Write a threat model and retention policy before visual capture or remote-model workflows ship. |

# Conclusion

This architecture creates a deliberate separation between intent, policy, orchestration, and privileged desktop effects. It is ambitious enough to support an extensible open-source automation platform, but narrow enough to validate with three workflows. The first engineering objective is not a universal agent; it is a reliable vertical slice with explicit contracts, visible permissions, durable state, and verifiable results.
