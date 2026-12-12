# Documentation (`docs/`)

Architecture, product, developer workflow, and decision documentation for the Desktop Automation Platform.

## Contents

- [user-guide.md](./user-guide.md) — End-user guide covering onboarding, AI provider & Touch ID key setup, built-in workflows, Privacy Shield, 1-click Undo, and rate-limit recovery.
- [product-vision.md](./product-vision.md) — Product principles, workflow model, universal desktop interaction goals, and MVP criteria.
- [high-level-architecture.md](./high-level-architecture.md) — System topology, layer boundaries, security/IPC posture, and MVP milestones.
- [engineering-highlights.md](./engineering-highlights.md) — Core technology rationale, optimization decisions, and verified performance/security outcomes.
- [development-guide.md](./development-guide.md) — Day-to-day commands across React/Tauri, Rust, and Spring Boot (JVM dev, GraalVM native builds, and `.app`/`.dmg` packaging).
- [learning/](./learning/README.md) — Milestone-by-milestone engineering learning notes: problems hit, how we solved them, and architectural takeaways.
- `decisions/` — Architecture Decision Records (ADRs):
  - [0001-local-backend-lifecycle-and-ipc.md](./decisions/0001-local-backend-lifecycle-and-ipc.md)
  - [0002-desktop-execution-engine-and-native-ipc.md](./decisions/0002-desktop-execution-engine-and-native-ipc.md)
  - [0003-workflow-package-format-and-sqlite-persistence.md](./decisions/0003-workflow-package-format-and-sqlite-persistence.md)
  - [0004-desktop-ui-design-system.md](./decisions/0004-desktop-ui-design-system.md)
  - [0005-llm-abstraction-and-os-credential-storage.md](./decisions/0005-llm-abstraction-and-os-credential-storage.md)
  - [0006-graalvm-aot-native-packaging.md](./decisions/0006-graalvm-aot-native-packaging.md)
