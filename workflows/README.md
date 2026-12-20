# Workflows

First-party declarative workflow packages consumed by the orchestration backend (`services/orchestrator`).

## Boundaries

- Each workflow lives in its own versioned directory: `workflows/<workflow-id>/workflow.json`.
- Workflow manifests are **pure declarative definitions** — independent of React/Tauri UI components, operating-system implementation details, and specific LLM providers (`AGENTS.md` §4).
- Every `TOOL` step must declare its required capability in `requiredCapabilities`; the orchestrator validates all manifests before indexing them into SQLite.
- Workflows never bypass the runtime to call OS or filesystem APIs directly.

## Categories

Workflows use concise, outcome-oriented `category` slugs for catalogue discovery:

- `cleanup` — Organizing folders, deduplicating files, and decluttering workspaces.
- `documents` — Finding, reading, and working with PDFs, receipts, notes, and screenshots.
- `insights` — Auditing folders, storage health, and structured reports.
- Future domain slugs supported by the UI taxonomy: `finance`, `routines`, `work`, `research`, `health`.

## Packages

- `folder-audit/` (`insights`, v2.0.0) — Read-only Workspace Intelligence Audit combining a 100% offline deterministic engine (Health Score, reclaimable space, SHA-256 duplicate clusters, storage hotspots, subfolder rollups, hygiene/privacy alerts, version-sprawl detection, and 1-click workflow handoffs) with optional Privacy-Shielded AI Executive Insights.
- `workspace-organizer/` (`cleanup`) — Smart deterministic file organizer extracting multi-signal tags, detecting SHA-256 duplicates, presenting an interactive `OrganizationPlan` preview, and executing reversible moves with conflict-safe rollback.
- `ai-folder-organizer/` (`cleanup`) — AI-powered folder organizer combining a local Privacy Shield, user ignore patterns, conversational folder-structure refinement, opt-in renaming, and deterministic reversible moves.
- `compare-and-decide/` (`decisions`) — Accessibility-first hybrid workflow comparing captured browser tabs, live desktop windows, and optional local files side by side with Privacy Shield scrubbing and strict HTML+CSS sandbox rendering.

*(Note: `document-finder` is currently parked under [Spec 0005](../specs/features/0005-ai-document-finder.md) for a future workflow wave while its shared text extraction & Apple Vision OCR capability `native.fs.extract_text@1` remains active.)*
