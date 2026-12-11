# Feature Specifications

This directory holds the formal feature specifications for the **Desktop Automation Platform**.

Before implementing a feature, its specification should satisfy the **Definition of Ready** in [AGENTS.md](../AGENTS.md) (§8): clear objective, documented behavior, explicit scope and non-goals, testable acceptance criteria, identified dependencies, architecture boundaries, and resolved design decisions.

## Lifecycle Statuses

- **Draft:** Initial authoring or active design discussion.
- **Ready:** All open questions resolved and Definition of Ready satisfied; awaiting implementation.
- **In Progress:** Actively being implemented according to the approved plan.
- **Implemented:** Acceptance criteria verified, tests passing, and Definition of Done satisfied.
- **Superseded:** Replaced by a newer specification or ADR.

## Structure

- `templates/` — Reusable specification templates ([feature-spec.md](./templates/feature-spec.md)).
- `features/` — Numbered feature specifications (`NNNN-short-name.md`).

## Specification Index

| ID | Title | Status | Milestone | Related ADRs |
| --- | --- | --- | --- | --- |
| [0001](./features/0001-desktop-execution-engine.md) | Desktop Execution Engine | In Progress | Milestone 2 | [ADR-0001](../docs/decisions/0001-local-backend-lifecycle-and-ipc.md), [ADR-0002](../docs/decisions/0002-desktop-execution-engine-and-native-ipc.md) |
