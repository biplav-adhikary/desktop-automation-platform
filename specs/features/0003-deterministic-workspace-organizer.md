# Feature Specification: Deterministic Workspace Organizer & Reversible Batch Runtime

- **Spec ID:** `0003`
- **Status:** `Implemented`
- **Milestone:** `Milestone 4`
- **Related Docs:** [AGENTS.md](../../AGENTS.md), [product-vision.md](../../docs/product-vision.md), [high-level-architecture.md](../../docs/high-level-architecture.md)
- **Related ADRs:** [ADR-0001](../../docs/decisions/0001-local-backend-lifecycle-and-ipc.md), [ADR-0002](../../docs/decisions/0002-desktop-execution-engine-and-native-ipc.md), [ADR-0003](../../docs/decisions/0003-workflow-package-format-and-sqlite-persistence.md)

---

## 1. Objective & Context

Deliver the platform's first flagship **Deterministic Workflow** — **Smart Workspace Organizer** (`workspace-organizer`) — built around a clean, reusable **4-stage pipeline** (**Signal & Tag Extraction -> Category Resolution & Deduplication -> Reusable Plan Preview -> Fault-Tolerant Execution & Rollback**) together with the desktop Workflow UI.

A basic "sort by extension / date / name" tool cannot tell whether `passport_scan.pdf`, `NDA_signed.docx`, `github-export.csv`, or `IMG_4012.png` belongs under **Govt & Official**, **Finance**, **Work**, **Personal**, or **Screenshots**, and breaks when files have missing/mismatched extensions or active browser downloads. This specification solves that 100% locally and deterministically without an LLM while making the preview, execution, and rollback layers **directly reusable by future AI/Hybrid workflows (Milestone 6)**:

1. **Signal & Tag Layer:** Extracts scored tags (`context:govt`, `context:finance`, `context:work`, `context:personal`, `flag:private`, `kind:screenshot`, `kind:installer`, `type:*`) from filename pattern packs, magic-byte sniffing, macOS extended attributes (`kMDItemWhereFroms` hostname, `kMDItemIsScreenCapture`, Finder tags), and a bounded local 8 KB text-header peek.
2. **Category & Duplicate Layer:** Maps tags to human-meaningful categories, assigns confidence (`HIGH` | `MEDIUM` | `LOW`), runs two-stage SHA-256 deduplication (`sizeBytes` pre-group -> stream SHA-256 on collisions), and skips active partial downloads (`.crdownload`, `.part`, `.download`, `.tmp`).
3. **Reusable `OrganizationPlan` & Zero-Friction UI Preview:** Presents the proposed folder tree, tags, duplicates, and reclaimable space before any file moves. Low-confidence files follow the user's selected default action automatically with an **optional, non-blocking review drawer** (never slowing down users who want one-click approval).
4. **Fault-Tolerant Execution & One-Click Undo (`COMPENSATING`):** Uses Write-Ahead SQLite `action_journal` (`PLANNED` -> `RECORDED`) + standalone JSON rollback manifests + atomic same-volume moves + conflict-safe `POST /api/v1/executions/{id}/undo` so no file is ever overwritten or lost.

---

## 2. Scope & Explicit Non-Goals

### In Scope
- **New Scoped Rust Capabilities (`crates/native-interaction`):**
  - `native.fs.scan@1` — Bounded directory scan (`maxDepth`, hidden-file handling, symlink escape protection, partial-download flagging).
  - `native.fs.inspect@1` — Magic-byte MIME sniffing & mismatch detection, macOS `xattr` provenance (`kMDItemWhereFroms` hostname only, `kMDItemIsScreenCapture`, `_kMDItemUserTags`), and bounded 8 KB local text-header peek.
  - `native.fs.hash@1` — Bounded streaming SHA-256 hashing for size-colliding duplicate candidates.
  - `native.fs.mkdir@1` — Idempotent scoped directory creation returning `{ created, alreadyExisted }`.
  - `native.fs.rmdir_if_empty@1` — Safe cleanup of empty newly created directories during rollback (refuses non-empty dirs and scope roots).
- **Orchestrator Runtime & Organizer Modules (`services/orchestrator`):**
  - **Local Capability Provider Registry (`compute.*`, `runtime.*`):** Lets pure deterministic planners (`compute.*`) and reusable runtime batch executors (`runtime.organization.apply_plan@1`) execute inside `WorkflowRuntimeService` with full policy validation and checkpointing.
  - **Async Worker Dispatch (`?async=true`):** Non-blocking background execution on Java virtual threads with live `afterSequence` event streaming and cooperative pause/cancel.
  - **Deterministic File Tagger & Planner (`organizer/`):** Produces the reusable `OrganizationPlan` contract (`proposedTree`, `operations`, `lowConfidenceItems`, `skipped`, `warnings`, `summary`).
  - **Fault-Tolerant Executor & Conflict-Safe Undo (`RollbackService` + `POST /api/v1/executions/{id}/undo` + `GET /api/v1/executions/{id}/plan`):** Write-Ahead journaling, standalone rollback manifest, approval `overrides`, and safe reverse-order `COMPENSATING` rollback.
- **First-Party Workflow Package (`workflows/workspace-organizer/workflow.json`):**
  - Declarative JSON workflow orchestrating `scan_files` -> `hash_candidates` -> `inspect_files` -> `hash_duplicates` -> `build_plan` -> `check_dry_run` -> `approve_plan` -> `apply_plan` -> `verify_result`.
- **Thin Rust Relay & Reusable Desktop UI (`apps/desktop`):**
  - Rust Tauri commands forwarding `/api/v1/workflows`, `/api/v1/executions`, approvals, events, journal, and undo (`X-Session-Token` kept strictly in Rust).
  - Reusable React components (`WorkflowCataloguePanel`, `DynamicWorkflowForm`, `OrganizationPlanPreview` with optional low-confidence triage, `ExecutionWorkspacePanel` with live timeline & one-click Undo).

### Out of Scope / Non-Goals
- **LLM classification, semantic search, or visual NSFW inference** (Milestone 5 & 6).
- **Permanent file deletion (`rm -rf`)** — never performed; duplicates route to `_Duplicates/`.
- **EXIF JPEG/HEIC crate parsing** — Milestone 4 uses filesystem timestamps + macOS screenshot tags cleanly without adding heavy EXIF parser dependencies.
- **Background folder watchers or cron schedules**.

---

## 3. Architecture Boundaries & Component Ownership

| Layer | Responsibilities | Explicit Prohibitions |
| --- | --- | --- |
| **Rust Native Layer**<br>(`crates/native-interaction`) | • All OS & filesystem I/O: `native.fs.scan@1`, `inspect@1`, `hash@1`, `mkdir@1`, `move@1`, `rmdir_if_empty@1`<br>• Canonical path & symlink escape checks against `scope.allowedPaths`<br>• Magic-byte sniffing, bounded 8 KB text peek, and macOS `xattr` provenance | • Must **not** contain categorization rules, confidence logic, or SQLite state |
| **Orchestration Backend**<br>(`services/orchestrator`) | • Deterministic signal tagging (`DeterministicFileTagger`), category resolution, canonical duplicate winner selection, and `OrganizationPlan` generation<br>• Reusable `runtime.organization.apply_plan@1` batch execution with Write-Ahead `action_journal` & rollback manifest<br>• Optional async execution, approval overrides, verification (`VERIFY`), and `COMPENSATING` rollback (`undo`) | • Must **not** directly read, hash, inspect, or move user files outside `DesktopExecutionEngine` -> Rust |
| **Desktop Host & UI**<br>(`apps/desktop`) | • Thin Rust relay keeping `X-Session-Token` out of the WebView<br>• Workflow-agnostic reusable UI (`DynamicWorkflowForm`, `OrganizationPlanPreview` with optional low-confidence review, `ExecutionWorkspacePanel` with Undo) | • Must **not** embed categorization heuristics or bypass Rust/Orchestrator permission gates |

---

## 4. Deterministic Intelligence & Low-Confidence Flow

### 4.1 Multi-Signal Tagging Rules
- **Filename Pattern Packs:** Matches normalized keywords for `Govt & Official`, `Finance`, `Work`, `Personal`, `Screenshots`, `Installers`, plus optional user-supplied `privateKeywords`.
- **Magic-Byte Content Sniffing:** Detects PDF, PNG, JPEG, GIF, WebP, ZIP/Office, GZIP, DMG/PKG, MP4, MP3, JSON/HTML/CSV/text; sets `extensionMismatch` when binary magic contradicts extension.
- **macOS Provenance (`xattr`):** Reads `kMDItemWhereFroms` (retaining **hostname only** for privacy, mapping `.gov`, `github.com`, `figma.com`, `stripe.com`, etc.), `kMDItemIsScreenCapture`, and `_kMDItemUserTags`.
- **Bounded Text-Header Peek (<= 8 KB):** Reads UTF-8 header snippets from plain text/CSV/JSON/HTML/Markdown and basic PDF header literals so poorly named files like `scan_01.txt` or `doc_918.pdf` are accurately tagged locally.
- **Two-Stage SHA-256 Deduplication:** Groups by `sizeBytes > 0`, hashes only size collisions, keeps the cleanest/oldest file in place/category, and routes exact duplicates to `_Duplicates/`.

### 4.2 Confidence Triage & Zero-Friction Approval
- Every planned file gets `HIGH`, `MEDIUM`, or `LOW` confidence.
- `LOW` confidence is assigned to ambiguous files (`scan_999.pdf`, extension mismatches, or conflicting tags) and populated into `plan.lowConfidenceItems`.
- Users pick `defaultLowConfidenceAction` (`LEAVE_IN_PLACE` by default, `MOVE_TO_NEEDS_REVIEW`, or `FALLBACK_BY_TYPE`).
- In `<OrganizationPlanPreview />`, users can click **Apply Changes** immediately with zero friction, or optionally expand **"Review N low-confidence files (optional)"** to reclassify any ambiguous file inline before applying.

---

## 5. Security, Permissions & Trust Boundaries

1. **Zero Silent Mutation:** Mutating runs pause at `AWAITING_APPROVAL` with the itemized `OrganizationPlan` (`dryRunOnly=true` skips mutation).
2. **Symlink & Traversal Defense:** Rust canonicalizes paths and rejects symlinks escaping `allowedPaths`; user-overridden category names in `overrides` are strictly allowlist-sanitized (`^[A-Za-z0-9 _&-]{1,64}$`).
3. **Privacy-Safe Provenance:** `kMDItemWhereFroms` strips URL paths and query strings, preserving only validated `[a-z0-9.-]` hostnames.
4. **Zero-Data-Loss Rollback:** Moves never overwrite existing files (`overwrite=false` + deterministic `-2` suffix). Rollback checks `destination` safety before moving files back and removes created folders only when empty (`native.fs.rmdir_if_empty@1`).
5. **Strict Tenant Isolation:** `/plan` and `/undo` enforce `X-Profile-Id` isolation matching Milestone 3.

---

## 6. Phased Delivery Plan & Acceptance Criteria

- **Phase 4A:** Rust `native.fs.*` capabilities & unit tests (`cargo test --workspace`, `cargo clippy --workspace --all-targets -- -D warnings`).
- **Phase 4B:** Java tagger, planner, Write-Ahead `action_journal` + rollback manifest, `RollbackService`, async execution, and `workflows/workspace-organizer/workflow.json`.
- **Phase 4C:** Tauri relay commands + reusable React UI components + Vitest UI tests.
- **Phase 4D:** Full Java (`./mvnw spotless:check package`) + live Rust/Java end-to-end fixture round-trip (Organize -> Verify -> Undo -> 100% original tree restored + conflict-safe non-clobber check) + frontend build/lint/test.

---

## 7. Resolved Decisions (From Spec Review)

1. **Text-Header Peek:** Included locally in Rust (`native.fs.inspect@1`, capped at first 8 KB for text / 32 KB PDF metadata header).
2. **Backup Strategy:** Atomic same-volume moves + Write-Ahead SQLite `action_journal` (`PLANNED` -> `RECORDED`) + standalone JSON rollback manifest + zero overwrites.
3. **UI Scope:** Included via workflow-agnostic reusable components (`OrganizationPlanPreview` with optional zero-friction low-confidence drawer, `ExecutionWorkspacePanel` with live timeline & one-click Undo).
4. **EXIF Parsing:** Deferred; uses filesystem timestamps + macOS screenshot tags cleanly.
5. **Async Mode:** `?async=true` on `POST /executions` & approval decisions (`false` default keeps existing synchronous tests & CLI callers simple).
