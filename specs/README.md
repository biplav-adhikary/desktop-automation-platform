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
| [0002](./features/0002-workflow-runtime-and-persistence.md) | Workflow Runtime & SQLite Persistence | Implemented | Milestone 3 | [ADR-0001](../docs/decisions/0001-local-backend-lifecycle-and-ipc.md), [ADR-0002](../docs/decisions/0002-desktop-execution-engine-and-native-ipc.md), [ADR-0003](../docs/decisions/0003-workflow-package-format-and-sqlite-persistence.md) |
| [0003](./features/0003-deterministic-workspace-organizer.md) | Deterministic Workspace Organizer & Reversible Batch Runtime | Implemented | Milestone 4 | [ADR-0001](../docs/decisions/0001-local-backend-lifecycle-and-ipc.md), [ADR-0002](../docs/decisions/0002-desktop-execution-engine-and-native-ipc.md), [ADR-0003](../docs/decisions/0003-workflow-package-format-and-sqlite-persistence.md) |
| [0004](./features/0004-desktop-ui-foundation.md) | Desktop UI Design System, Onboarding & Workflow Home | Implemented | Milestone 4.5 | [ADR-0001](../docs/decisions/0001-local-backend-lifecycle-and-ipc.md), [ADR-0004](../docs/decisions/0004-desktop-ui-design-system.md) |
| [0005](./features/0005-ai-document-finder.md) | AI-Powered Workflow (Document Finder) & LLM Foundation | Foundation Implemented · Workflow Parked | Milestone 5 | [ADR-0001](../docs/decisions/0001-local-backend-lifecycle-and-ipc.md), [ADR-0002](../docs/decisions/0002-desktop-execution-engine-and-native-ipc.md), [ADR-0003](../docs/decisions/0003-workflow-package-format-and-sqlite-persistence.md), [ADR-0004](../docs/decisions/0004-desktop-ui-design-system.md), [ADR-0005](../docs/decisions/0005-llm-abstraction-and-os-credential-storage.md) |
| [0006](./features/0006-intelligent-folder-audit.md) | Intelligent Folder & Workspace Audit (Offline-First + Optional AI Brief) | Implemented | Milestone 6 (Audit Upgrade) | [ADR-0002](../docs/decisions/0002-desktop-execution-engine-and-native-ipc.md), [ADR-0003](../docs/decisions/0003-workflow-package-format-and-sqlite-persistence.md), [ADR-0004](../docs/decisions/0004-desktop-ui-design-system.md), [ADR-0005](../docs/decisions/0005-llm-abstraction-and-os-credential-storage.md), [ADR-0006](../docs/decisions/0006-graalvm-aot-native-packaging.md) |
| [0007](./features/0007-ai-folder-organizer.md) | AI Folder Organizer (Hybrid Conversational Planning + Deterministic Execution) | Implemented | Milestone 6 | [ADR-0002](../docs/decisions/0002-desktop-execution-engine-and-native-ipc.md), [ADR-0003](../docs/decisions/0003-workflow-package-format-and-sqlite-persistence.md), [ADR-0004](../docs/decisions/0004-desktop-ui-design-system.md), [ADR-0005](../docs/decisions/0005-llm-abstraction-and-os-credential-storage.md), [ADR-0006](../docs/decisions/0006-graalvm-aot-native-packaging.md) |
| [0008](./features/0008-biometric-credential-vault-and-named-api-keys.md) | Biometric Credential Vault, Lazy Session Unlock & Named API Keys | Implemented | Milestone 6.5 | [ADR-0001](../docs/decisions/0001-local-backend-lifecycle-and-ipc.md), [ADR-0002](../docs/decisions/0002-desktop-execution-engine-and-native-ipc.md), [ADR-0004](../docs/decisions/0004-desktop-ui-design-system.md), [ADR-0005](../docs/decisions/0005-llm-abstraction-and-os-credential-storage.md), [ADR-0006](../docs/decisions/0006-graalvm-aot-native-packaging.md) |
| [0009](./features/0009-cross-window-compare-and-decide.md) | Cross-Window Compare & Decide (Accessibility-First Hybrid Workflow) | Implemented | Milestone 7 | [ADR-0001](../docs/decisions/0001-local-backend-lifecycle-and-ipc.md), [ADR-0002](../docs/decisions/0002-desktop-execution-engine-and-native-ipc.md), [ADR-0003](../docs/decisions/0003-workflow-package-format-and-sqlite-persistence.md), [ADR-0004](../docs/decisions/0004-desktop-ui-design-system.md), [ADR-0005](../docs/decisions/0005-llm-abstraction-and-os-credential-storage.md), [ADR-0006](../docs/decisions/0006-graalvm-aot-native-packaging.md) |
| [0010](./features/0010-scoped-visual-object-and-face-indexer.md) | Scoped Visual Object & Face Indexer Workflows | Draft | Milestone 8 | [ADR-0001](../docs/decisions/0001-local-backend-lifecycle-and-ipc.md), [ADR-0002](../docs/decisions/0002-desktop-execution-engine-and-native-ipc.md), [ADR-0003](../docs/decisions/0003-workflow-package-format-and-sqlite-persistence.md), [ADR-0004](../docs/decisions/0004-desktop-ui-design-system.md), [ADR-0006](../docs/decisions/0006-graalvm-aot-native-packaging.md), [ADR-0007](../docs/decisions/0007-portable-visual-index-and-local-onnx-runtime.md) |
