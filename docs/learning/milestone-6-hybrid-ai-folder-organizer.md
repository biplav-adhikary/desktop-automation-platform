# Milestone 6 — Hybrid AI Folder Organizer, Local Privacy Shield & Conversational Plan Refinement

## What We Built
- **Structured Vertical Slice Refactor (`services/orchestrator`):** Reorganized 114 Java files into `platform/*`, 5 feature slices (`health`, `engine`, `workflow`, `execution`, `llm`) with `api/` / `domain/` / `persistence/` / `adapter/` subpackages, and `capabilities/*` (`organizer`, `finder`, `aiorganizer`), breaking the hidden `runtime <-> organizer` circular dependency by moving `RollbackService` into `execution/domain/`.
- **Flagship Hybrid Workflow (`workflows/ai-folder-organizer/workflow.json`):** Combines deterministic local scanning, ignore-pattern filtering, Privacy Shield redaction, AI-designed nested folder proposals, conversational refinement inside `AWAITING_APPROVAL`, and 100% deterministic execution with 1-click Undo.

## Key Engineering Problems & How We Solved Them

### 1. Confidentiality Without Breaking AI Classification (Surrogate Substitution + Local Reverse Mapping)
- **Problem:** Users' folders often mix invoices/PDFs with `.java`/`.ts` source code, `.env` files, API keys, or passport scans. Sending raw filenames and text to a cloud LLM leaks confidential data, while skipping them completely leaves them unorganized.
- **Solution:** `SensitiveContentRedactor` runs locally *before* prompt construction:
  - Code and key/credential/ID files skip text extraction and are replaced with safe semantic surrogates (`source_code_java_1.java`, `sensitive_credential_file_2.txt`) keyed to opaque IDs (`F1..Fn`).
  - Inline emails, SSNs, keys, and tokens inside ordinary document excerpts are scrubbed to `[KEY_REDACTED]` / `[EMAIL_REDACTED]`.
  - `AiOrganizationPlanCompiler` maps `F1..Fn` deterministically back to the real local filenames and automatically suppresses AI renaming on redacted files.

### 2. Conversational Refinement Without Breaking Modular Monolith Boundaries
- **Problem:** Adding `POST /api/v1/executions/{id}/plan/refine` to `execution/` could easily re-introduce a reverse dependency from core `execution/` back into `capabilities/aiorganizer/`.
- **Solution:** Introduced `PlanRefinerPort` inside `execution/domain/` (Dependency Inversion, matching `LocalCapabilityHandler`). Core `WorkflowRuntimeService` updates both `execution_approvals.impact_json` and `executions.checkpoint_json.steps.build_plan.result` atomically — **zero Flyway schema migrations** needed — and delegates AI prompting to `AiOrganizationPlanRefiner` via Spring DI.

### 3. Clean Nested-Folder Rollback & `" {number}"` Collision Handling
- **Problem:** Nested AI folders like `Finance/2025 Taxes` create two folder levels at once; if only the leaf is journaled, Undo leaves an orphaned empty `Finance/` directory behind. Also, AI renaming two similar receipts to `Tax Receipt.pdf` would collide.
- **Solution:** `OrganizationPathSafety.collectNestedDirsTopDown(...)` expands nested targets top-down (`Finance` → `Finance/2025 Taxes`) so every newly created level writes its own reversible `rmdir_if_empty` journal entry (replayed deepest-first on Undo), and `resolveSpaceNumberedDestination(...)` resolves collisions case-insensitively with `" 2"`, `" 3"` postfixes while strictly preserving original file extensions.
