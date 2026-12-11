# Feature Specification: [Title]

- **Spec ID:** `NNNN`
- **Status:** `Draft | Ready | In Progress | Implemented | Superseded`
- **Milestone:** `Milestone N`
- **Related Docs:** [AGENTS.md](../../AGENTS.md), [product-vision.md](../../docs/product-vision.md), [high-level-architecture.md](../../docs/high-level-architecture.md)
- **Related ADRs:** `ADR-XXXX` (`../../docs/decisions/XXXX-title.md`)

---

## 1. Objective & Context

Describe the problem being solved, the user or platform outcome, and how this feature fits into the product architecture.

## 2. Scope & Explicit Non-Goals

### In Scope
- ...

### Out of Scope / Non-Goals
- ...

## 3. Architecture Boundaries & Component Ownership

Clarify which responsibilities belong to **Desktop UI (React)**, **Native Execution Layer (Rust)**, and **Orchestration Layer (Java / Spring Boot)**, including any strict boundaries.

## 4. Domain Contracts & Interfaces

Define capability IDs, request/response schemas, IPC endpoints, error codes, and invariants.

## 5. Security, Permissions & Trust Boundaries

Document authentication, origin/loopback rules, OS permissions, runtime policy gates, untrusted-input handling, and logging redaction.

## 6. Reliability, Verification & Failure Handling

Describe retry/idempotency rules, state verification requirements, timeouts, cancellation, and recovery behavior.

## 7. Phased Delivery Plan

Break implementation into small, independently verifiable slices where appropriate.

## 8. Acceptance Criteria & Verification Plan

- **Unit Tests:** ...
- **Contract Tests:** ...
- **Integration / Fixture Tests:** ...
- **Manual / End-to-End Verification:** ...

## 9. Open Questions / Deferred Decisions

List any unresolved questions (must be resolved before transitioning status to `Ready`).
