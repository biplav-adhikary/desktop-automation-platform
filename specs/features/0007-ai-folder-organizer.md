# Feature Specification 0007 — AI Folder Organizer (Hybrid Workflow)

- **Status:** Implemented
- **Milestone:** Milestone 6
- **Related ADRs:** [ADR-0002](../../docs/decisions/0002-desktop-execution-engine-and-native-ipc.md), [ADR-0003](../../docs/decisions/0003-workflow-package-format-and-sqlite-persistence.md), [ADR-0004](../../docs/decisions/0004-desktop-ui-design-system.md), [ADR-0005](../../docs/decisions/0005-llm-abstraction-and-os-credential-storage.md), [ADR-0006](../../docs/decisions/0006-graalvm-aot-native-packaging.md)

## 1. Objective

Deliver the platform's flagship **Hybrid (`HYBRID`)** workflow (`ai-folder-organizer`) combining:
1. A deterministic local **Privacy Shield** (`SensitiveContentRedactor`) and user **Ignore Pattern Filter** (`IgnorePatternMatcher`) that withhold source code, keys, credentials, and ignored files from external LLMs.
2. AI-designed meaningful nested folder hierarchies (`Finance/2025 Taxes`, `Clients/Acme Corp`) with optional extension-preserving AI file renaming and `" {number}"` collision postfixes.
3. A workflow-first **conversational Plan Refiner** embedded inside `AWAITING_APPROVAL` (`POST /api/v1/executions/{id}/plan/refine`) so users can iterate on the proposed folder structure before committing.
4. **100% deterministic execution & 1-click conflict-safe Rollback** reusing `runtime.organization.apply_plan@1` (`ApplyOrganizationPlanHandler`) and `RollbackService`.

## 2. Architecture Boundaries

- **Rust Native Layer (`crates/native-interaction` & `apps/desktop/src-tauri`):** Sole OS filesystem boundary (`scan`, `inspect`, `hash`, `extract_text`, `mkdir`, `move`, `rmdir_if_empty`) plus thin `refine_execution_plan` IPC relay keeping `X-Session-Token` strictly in Rust.
- **Java Orchestrator (`services/orchestrator`):**
  - `execution/domain/PlanRefinerPort`: Dependency-inversion port keeping core `execution` strictly decoupled from `capabilities/*`.
  - `capabilities/aiorganizer/*`: `IgnorePatternMatcher`, `SensitiveContentRedactor`, `SelectAiOrganizerTargetsHandler`, `PrepareAiOrganizerContextHandler`, `AiOrganizationPlanCompiler`, `BuildAiOrganizationPlanHandler`, and `AiOrganizationPlanRefiner`.
  - `capabilities/organizer/*`: Shared `OrganizationPathSafety` (nested path validation up to depth 4, extension-preserving rename validation, top-down per-level directory expansion, case-insensitive `" {number}"` collision resolution) and upgraded `ApplyOrganizationPlanHandler`.
- **Desktop UI (`apps/desktop`):** `PlanRefinementChat`, upgraded `OrganizationPlanPreview` (Privacy Shield banner, Ignored Files review list, nested folder breadcrumbs, AI rename preview with "Keep original" override, refinement diff highlights), `AiFolderOrganizerThumb`, and 1-click Goal Preset chips.

## 3. Acceptance Criteria

1. Files matching user `ignorePatterns` are excluded from text extraction, LLM prompts, and moves, and are explicitly displayed in the pre-approval review stage with their matched pattern.
2. Source code files and sensitive key/credential/ID files never leak raw content or secret tokens to the LLM; semantic surrogates keyed to `F1..Fn` are passed instead and deterministically mapped back to real filenames locally, with AI renaming suppressed on redacted files.
3. Users can refine the proposed folder tree conversationally while paused at `AWAITING_APPROVAL`, with updates persisted durably in SQLite (`execution_approvals.impact_json`, `executions.checkpoint_json`, and `PLAN_REFINED` events).
4. Opt-in `allowAiRenaming` (default `false`) preserves original extensions and resolves duplicate target filenames with `" 2"`, `" 3"` postfixes.
5. Approval executes zero LLM calls, creates nested directories top-down with individual reversible journal entries, verifies every move, and supports 1-click Undo restoring all files and removing newly created empty nested folders.

## 4. Non-Goals (Parked for Future)

- On-device screenshot OCR during AI folder organization (parked as an optional future toggle).
- Multi-draft plan history revert endpoint (`/plan/revert`).
