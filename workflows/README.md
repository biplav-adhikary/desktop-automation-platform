# Workflows

First-party declarative workflow packages consumed by the orchestration backend (`services/orchestrator`).

## Boundaries

- Each workflow lives in its own versioned directory: `workflows/<workflow-id>/workflow.json`.
- Workflow manifests are **pure declarative definitions** — independent of React/Tauri UI components, operating-system implementation details, and specific LLM providers (`AGENTS.md` §4).
- Every `TOOL` step must declare its required capability in `requiredCapabilities`; the orchestrator validates all manifests before indexing them into SQLite.
- Workflows never bypass the runtime to call OS or filesystem APIs directly.

## Packages

- `folder-audit/` — Deterministic, read-only smoke workflow exercising `native.fs.list@1`, `CONDITION`, `APPROVAL`, and `VERIFY`.
- `workspace-organizer/` — Smart deterministic file organizer extracting multi-signal tags, detecting SHA-256 duplicates, presenting an interactive `OrganizationPlan` preview, and executing reversible moves with conflict-safe rollback.
- `document-finder/` — AI-powered natural-language document & screenshot finder combining local PDF/Office/Apple Vision OCR extraction, framework-isolated `StepType.LLM` ranking, and deterministic post-LLM citation verification.
