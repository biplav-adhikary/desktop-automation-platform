# AGENTS.md

# Project: Desktop Automation Platform

## 1. Project Overview

This is an open-source, local-first desktop automation platform.

The platform allows users to select reusable workflows, describe the outcome they want, and let an autonomous agent accomplish the task using available desktop, application, and system capabilities.

The platform supports three workflow execution categories:

1. Deterministic: conventional code and predefined logic without mandatory LLM usage.
2. AI-powered: LLM-based understanding, interpretation, classification, or reasoning.
3. Hybrid: deterministic operations combined with AI-powered reasoning.

The product is workflow-first, not chatbot-first.

Refer to:
- `docs/product-vision.md`
- `docs/high-level-architecture.md`
- `specs/README.md`

These documents define the intended product and architecture. If they conflict, do not silently choose one. Report the conflict and request clarification.

## 2. Technology Stack

### Desktop Application
- Tauri 2
- React
- TypeScript

### Native Integration
- Rust
- macOS native APIs initially
- Future Windows support

### Backend
- Java
- Spring Boot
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

### Native Layer
Responsible for:
- Desktop application lifecycle.
- Native operating-system integration.
- Application and window discovery.
- Accessibility-based interaction.
- Visual interaction primitives.
- Managing the local backend process.

Platform-specific code must remain isolated behind appropriate abstractions.

### Orchestration Backend
Responsible for:
- Workflow execution.
- Agent orchestration.
- Tool and capability invocation.
- Task state.
- Permissions.
- Recovery and retries.
- Verification.
- Execution event generation.
- LLM integration.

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
8. Prefer deterministic operations when they are sufficient.
9. Prefer accessibility-based desktop interaction over screenshot-based interaction when reliable.
10. Use visual interaction when accessibility information is insufficient.
11. Use application-specific APIs and libraries where they provide a substantial reliability advantage.
12. Important operations must be verified.
13. Execution state must be persisted where required for safe recovery.
14. API keys must never be committed or stored in plaintext application configuration.
15. The backend must not expose its local service to external network interfaces.
16. Never assume an operation succeeded simply because a command was issued.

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
- Use clear package boundaries.
- Keep business logic outside controllers.
- Use dependency injection appropriately.
- Validate external inputs.
- Use explicit DTOs for API contracts.
- Handle exceptions consistently.
- Avoid coupling workflow definitions to Spring-specific classes.

## 6. Security Requirements

Security is a core product requirement, not a later enhancement.

- Validate all requests crossing process boundaries.
- Restrict the local backend to loopback interfaces.
- Authenticate local requests using an appropriate session mechanism.
- Apply strict origin validation.
- Validate capability permissions before execution.
- Restrict filesystem access to user-approved locations.
- Require confirmation for sensitive or destructive actions.
- Do not allow LLM output to bypass authorization.
- Avoid logging API keys, credentials, or sensitive document contents.
- Communicate when information is sent to external model providers.

## 7. AI-Assisted Development Protocol

Before implementing a feature:

1. Read the relevant architecture and product documentation.
2. Read the applicable feature specification.
3. Inspect the existing implementation.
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
6. Update documentation where necessary.

After implementation:

1. Run relevant tests.
2. Run build and lint checks where configured.
3. Verify integration behaviour where possible.
4. Review security implications.
5. Report modified files.
6. Report tests executed and their results.
7. Identify incomplete work and known limitations.
8. Update the task checklist.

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
- A deterministic workflow.
- An AI-powered workflow.
- A hybrid workflow.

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