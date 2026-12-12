# Feature Specification: Intelligent Folder & Workspace Audit

- **Spec ID:** `0006`
- **Status:** `Draft`
- **Milestone:** `Milestone 6 (Audit Upgrade)`
- **Related Docs:** [AGENTS.md](../../AGENTS.md), [product-vision.md](../../docs/product-vision.md), [high-level-architecture.md](../../docs/high-level-architecture.md)
- **Related ADRs:** [ADR-0002](../../docs/decisions/0002-desktop-execution-engine-and-native-ipc.md), [ADR-0003](../../docs/decisions/0003-workflow-package-format-and-sqlite-persistence.md), [ADR-0004](../../docs/decisions/0004-desktop-ui-design-system.md), [ADR-0005](../../docs/decisions/0005-llm-abstraction-and-os-credential-storage.md), [ADR-0006](../../docs/decisions/0006-graalvm-aot-native-packaging.md)

---

## 1. Objective & Context

`workflows/folder-audit/workflow.json` was originally created in Milestone 3 as a minimal smoke-test workflow (`native.fs.list@1` → `CONDITION` → `APPROVAL` → `VERIFY`) to verify runtime primitives. When run by an end user, it only reports raw entry counts and a flat file list—providing no actionable insights and pausing unnecessarily for approval on a read-only inspection.

This specification upgrades **Folder Audit** into a genuinely insightful, first-class **Hybrid (`HYBRID`, `EITHER` connectivity)** read-only workspace intelligence workflow that answers the questions users actually care about:

- *How healthy or cluttered is this folder?*
- *How much disk space can I safely reclaim right now, and from what (exact duplicates, old installers, empty files, stale downloads)?*
- *Which files and subfolders are consuming the most space?*
- *Are there hidden hygiene or privacy risks (e.g., files whose magic bytes don't match their extension, exposed tax/ID/medical/key files, abandoned `.crdownload`/`.part` files)?*
- *(Optional AI Synthesis)* *What projects/themes live in this folder, are there near-duplicate version sprawls (`v1`, `v2_final`, `FINAL_signed`) that exact SHA-256 hashing cannot detect, and what is the smartest cleanup strategy?*
- *What can I do next?* — Direct 1-click handoffs to **Smart Workspace Organizer** or **Document Finder** pre-filled with the audited folder.

Crucially, the workflow follows `AGENTS.md` §4 Invariant 8 (**deterministic first, AI only where it adds semantic value**): the full deterministic audit runs **100% offline with zero LLM requirement**, while optional AI Executive Insights enrich the report when enabled and an active provider is configured.

---

## 2. Scope & Explicit Non-Goals

### In Scope
1. **Upgraded Workflow Package (`workflows/folder-audit/workflow.json` v2.0.0):**
   - `executionMode`: `HYBRID`
   - `connectivity`: `EITHER` (offline deterministic core + optional AI executive synthesis)
   - `reversibility`: `READ_ONLY` (or non-mutating; no rollback journal Undo button shown)
   - Inputs:
     - `targetDirectory` (`DIRECTORY`, required)
     - `includeSubfolders` (`BOOLEAN`, default `true`, scans up to configurable depth, max 3)
     - `staleThresholdDays` (`SINGLE_SELECT`: `30`, `90`, `180`, `365`; default `90`)
     - `includeAiInsights` (`BOOLEAN`, default `false` when no model configured; user-toggleable)
     - `privateKeywords` (`TEXT`, optional comma-separated sensitive/private terms for exposure checks)
   - Removes the unnecessary `APPROVAL` pause for read-only inspection so audit results appear immediately.
2. **Deterministic Audit Analysis Capability (`compute.folder_audit.analyze@1`):**
   - Pure Java compute capability consuming existing Rust outputs (`native.fs.scan@1`, `native.fs.inspect@1`, `native.fs.hash@1`) and reusing `DeterministicFileTagger` from Milestone 4.
   - Computes:
     - **Workspace Health Score (`0–100`) & Grade (`HEALTHY`, `NEEDS_CLEANUP`, `CLUTTERED`, `HIGH_WASTE`)** with transparent score breakdown factors.
     - **Reclaimable Space Summary:** exact SHA-256 duplicate bytes + stale installer bytes + zero-byte/temp clutter counts.
     - **Duplicate Clusters:** grouped by SHA-256 hash with deterministic canonical survivor selection and duplicate copies.
     - **Storage Hotspots:** Top 10 largest files (with % of folder size & age), recursive subfolder rollup (size + file count per top-level child directory), and category distribution (both byte share and file count).
     - **Age & Staleness Buckets:** `< 30d`, `30–90d`, `90–365d`, `> 365d`, plus top stale space hogs exceeding `staleThresholdDays`.
     - **Hygiene, Privacy & Security Findings (`HIGH` / `MEDIUM` / `INFO`):**
       - Magic-byte extension mismatches (`extensionMismatch == true`).
       - Sensitive / credential / private file exposure (tax/passport/medical patterns, `.env`, `.pem`, `.key`, `id_rsa`, custom `privateKeywords`) sitting in unorganized/exposed locations.
       - Abandoned partial downloads (`.crdownload`, `.part`, `.download`), leftover installers (`.dmg`, `.pkg`, `.exe`, `.msi`, `.iso`), zero-byte files, and empty directories.
       - Version-sprawl candidate groups detected deterministically by normalized filename stems (e.g., `Proposal_v1.docx`, `Proposal_v2_final.docx`) to feed both deterministic alerts and optional AI synthesis.
     - **Prioritized Recommended Actions:** Structured recommendations with estimated reclaimable bytes, affected file count, and target workflow handoff hints (`workspace-organizer`, `document-finder`).
3. **Optional AI Synthesis & Post-LLM Verification (`StepType.LLM` + `compute.folder_audit.verify_ai@1`):**
   - Conditional branch (`CONDITION` on `includeAiInsights == true`):
     - Packs a **bounded, privacy-redacted audit digest** (category stats, top filenames, version-sprawl groups, anonymized/non-sensitive excerpts only — files flagged as `SENSITIVE`/`PRIVATE` or `.env`/`.key`/`.pem` have **content excerpts stripped** before prompt assembly).
     - Invokes `StepType.LLM` via `ModelGateway` requesting strict JSON matching `AiAuditBrief`:
       - `executiveSummary` (2–3 concise sentences describing what this workspace contains and its biggest cleanup win)
       - `workspaceThemes[]` (e.g., *"Q4 Client Contracts"*, *"2025 Tax Prep"*, *"Legacy Installers"*)
       - `versionSprawlAdvice[]` (recommended canonical version + older versions to archive/review, referencing scanned `fileId`s)
       - `cleanupRecommendations[]` (3–5 prioritized, workspace-specific actions)
       - `suggestedFolderStrategy` (whether standard categories fit or a project/year-based structure is better)
     - Runs `compute.folder_audit.verify_ai@1` to deterministically verify every cited `fileId` against real scanned entries and strip any hallucinated file references before persisting the checkpoint.
4. **Rich Interactive Report UI (`FolderAuditReportView` v2 in `apps/desktop`):**
   - Health Score gauge + Executive Verdict banner (plus AI Workspace Brief panel when AI synthesis ran, or a subtle "Enable AI Insights next run" note when run offline).
   - 4-card Impact Metric Strip: **Health Score**, **Reclaimable Space**, **Hygiene Alerts**, **Total Footprint** (files / folders / size).
   - Segmented View Tabs:
     - **Overview & Actions:** Prioritized recommendations with **1-click "Organize This Folder →"** handoff (opens `WorkflowConfigView` for `workspace-organizer` pre-populated with `targetDirectory` & `includeSubfolders`) and **"Search Inside Folder →"** handoff to `document-finder`.
     - **Storage Breakdown:** Proportional category bar chart, Top Space Hogs list, Subfolder Rollup table, and Age/Staleness distribution.
     - **Duplicates & Alerts:** Expandable duplicate clusters (showing canonical keeper vs. redundant copies) and severity-badged Hygiene & Privacy findings with scoped **Reveal in Finder**.
     - **All Files:** Searchable, filterable file list with category badge, age, size, and **Reveal**.
   - **Copy / Export Markdown Report** button (client-side clipboard copy of the structured summary).
   - Update `FolderAuditThumb` copy to reflect intelligent health & storage insights.
5. **GraalVM AOT Compatibility (`OrchestratorRuntimeHints`):**
   - Register every new `FolderAuditReport` / `AiAuditBrief` DTO record and array type in `OrchestratorRuntimeHints.java`.

### Out of Scope / Non-Goals
- **Mutating, deleting, or moving files directly inside Folder Audit.** Folder Audit remains strictly **read-only** (`EffectClass.READ`). All mutations are delegated to user-approved workflows (`Smart Workspace Organizer` or future cleanup workflows) with full rollback journaling.
- **Background scheduled folder watching / real-time indexing daemon.** Audits run on-demand when invoked by the user.
- **Full-file OCR on every image in a folder during audit.** Audit uses fast metadata + magic bytes + bounded text headers (`native.fs.inspect@1`) so scanning hundreds of files completes in milliseconds; deep OCR stays in `Document Finder`.
- **Uploading raw file contents or sensitive/private file snippets to cloud LLMs.**

---

## 3. Architecture Boundaries & Component Ownership

| Layer | Responsibility | Strict Boundary |
| --- | --- | --- |
| **Native Execution Layer (Rust — `crates/native-interaction`)** | Provides existing scoped, read-only `native.fs.scan@1`, `native.fs.inspect@1`, `native.fs.hash@1` capabilities and Tauri's scoped `reveal_in_file_manager` command. | Sole OS/filesystem accessor. No new privileged write capabilities required. Enforces canonical scope and depth/entry bounds. |
| **Orchestration Backend (Java — `services/orchestrator`)** | Hosts `compute.folder_audit.analyze@1`, `compute.folder_audit.prepare_ai@1`, and `compute.folder_audit.verify_ai@1`; reuses `DeterministicFileTagger`, `WorkflowRuntimeService`, `StepType.LLM`, and `ModelGateway`. | Zero direct OS/filesystem access. All files read strictly via Rust capability contracts. No LangChain4j types outside `llm/adapter/`. All DTOs registered in `OrchestratorRuntimeHints`. |
| **Workflow Package (`workflows/folder-audit/workflow.json`)** | Declaratively chains `scan → select_candidates → inspect → hash → analyze → condition(includeAiInsights) → [prepare_ai → llm_synthesize → verify_ai] → verify_report`. | Pure JSON manifest; independent of UI components, OS APIs, and specific LLM providers. |
| **Desktop UI (React / TypeScript — `apps/desktop`)** | Renders `FolderAuditReportView` from `checkpoint.steps.analyze_folder.result` and optional `checkpoint.steps.verify_ai_brief.result`; provides workflow handoff navigation (pre-filling `WorkflowConfigView` initial inputs via Zustand ephemeral draft state). | Strictly presentation and navigation. Zero audit scoring, hashing, or filesystem logic in React. |

---

## 4. Domain Contracts & Interfaces

### 4.1 Capabilities Used & Added

| Capability ID | Owner | Effect | Purpose |
| --- | --- | --- | --- |
| `native.fs.scan@1` | Rust (existing) | `READ` | Bounded directory scan (recursive up to depth 3, includes size, mtime, extension, partial-download flag). |
| `compute.workspace_organizer.select_hash_candidates@1` | Java (existing, reused) | `READ` | Selects inspectable files and same-size duplicate hash candidates. |
| `native.fs.inspect@1` | Rust (existing) | `READ` | Reads magic bytes (`detectedMime`, `extensionMismatch`), macOS provenance, and bounded text snippets. |
| `native.fs.hash@1` | Rust (existing) | `READ` | Computes SHA-256 digests only for same-size duplicate candidates. |
| `compute.folder_audit.analyze@1` | Java (new) | `READ` | Computes `FolderAuditReport` (health score, reclaimable bytes, duplicate clusters, hotspots, subfolder rollup, age buckets, hygiene/privacy findings, version-sprawl groups, recommended actions). |
| `compute.folder_audit.prepare_ai@1` | Java (new) | `READ` | Builds bounded, privacy-redacted digest (`fileId -> path` manifest + non-sensitive metadata) for optional `StepType.LLM`. |
| `compute.folder_audit.verify_ai@1` | Java (new) | `READ` | Validates `AiAuditBrief` JSON structure, resolves `fileId` citations against real scanned paths, and drops any hallucinated citations. |

### 4.2 Core Report Contract (`FolderAuditReport`)

```json
{
  "reportId": "audit_...",
  "rootDirectory": "/Users/user/Downloads/project",
  "scannedAt": "2026-12-12T14:30:00Z",
  "health": {
    "score": 64,
    "grade": "NEEDS_CLEANUP",
    "headline": "Reclaim 184 MB by clearing 3 exact duplicates and 2 old installers.",
    "deductions": [
      { "code": "DUPLICATE_WASTE", "points": -14, "summary": "3 exact duplicate files wasting 12.4% of folder size" },
      { "code": "HYGIENE_ALERTS", "points": -12, "summary": "1 extension mismatch and 2 exposed sensitive files" },
      { "code": "CLUTTER_AND_STALE", "points": -10, "summary": "2 legacy installers and 6 files untouched >90 days" }
    ]
  },
  "summary": {
    "totalEntries": 48,
    "regularFiles": 41,
    "subfolders": 7,
    "totalBytes": 1482091200,
    "reclaimableBytes": 192937984,
    "duplicateFilesCount": 3,
    "duplicateWastedBytes": 118400000,
    "staleFilesCount": 9,
    "staleBytes": 420100000,
    "hygieneAlertsCount": 5,
    "highSeverityAlertsCount": 2
  },
  "categoryBreakdown": [
    { "category": "Installers", "fileCount": 2, "totalBytes": 640000000, "percentOfBytes": 43.2 }
  ],
  "largestFiles": [
    { "path": "...", "name": "ZoomInstaller-6.2.dmg", "category": "Installers", "sizeBytes": 320000000, "percentOfBytes": 21.6, "ageDays": 110 }
  ],
  "subfolderRollup": [
    { "relativePath": "Client_Drops", "fileCount": 14, "totalBytes": 412000000, "percentOfBytes": 27.8 }
  ],
  "ageDistribution": [
    { "bucket": "RECENT_30D", "label": "Last 30 days", "fileCount": 12, "totalBytes": 98000000 },
    { "bucket": "AGING_30_90D", "label": "30–90 days", "fileCount": 10, "totalBytes": 210000000 },
    { "bucket": "STALE_90_365D", "label": "90–365 days", "fileCount": 15, "totalBytes": 890000000 },
    { "bucket": "DORMANT_OVER_1Y", "label": "Over 1 year", "fileCount": 4, "totalBytes": 284091200 }
  ],
  "duplicateClusters": [
    {
      "sha256Prefix": "a1b2c3d4",
      "canonicalPath": "...",
      "canonicalName": "Acme_MSA_Contract_2026.pdf",
      "duplicatePaths": ["..."],
      "wastedBytes": 420000
    }
  ],
  "findings": [
    {
      "id": "find_01",
      "severity": "HIGH",
      "code": "EXTENSION_MISMATCH",
      "title": "Extension does not match file content",
      "detail": "'hidden_pdf_as_txt.txt' has a .txt extension but contains application/pdf magic bytes.",
      "paths": [".../Inbox_Unsorted/hidden_pdf_as_txt.txt"]
    }
  ],
  "versionSprawlGroups": [
    {
      "baseStem": "offer_letter",
      "files": [
        { "path": "...", "name": "Offer_Letter_Draft.docx", "sizeBytes": 501, "ageDays": 14 }
      ]
    }
  ],
  "recommendations": [
    {
      "id": "rec_organize",
      "priority": "HIGH",
      "title": "Organize folder & quarantine 3 exact duplicates",
      "impactSummary": "Reclaims 118 MB and sorts 38 files with one-click Undo",
      "actionType": "HANDOFF_WORKFLOW",
      "targetWorkflowId": "workspace-organizer",
      "prefillInputs": { "targetDirectory": "...", "includeSubfolders": true, "deduplicateByContent": true }
    }
  ],
  "files": [
    { "path": "...", "relativePath": "...", "name": "...", "category": "Finance", "sizeBytes": 314, "ageDays": 4, "isDuplicate": false, "hasAlert": false }
  ]
}
```

### 4.3 Optional AI Brief Contract (`AiAuditBrief`)

```json
{
  "generated": true,
  "providerId": "gemini",
  "modelId": "gemini-2.5-flash",
  "executiveSummary": "This folder mixes active Q4 client contracts with older 2025 tax filings and two redundant installer images.",
  "workspaceThemes": ["Q4 Client Contracts", "2025 Tax & Official Records", "Leftover Software Installers"],
  "versionSprawlAdvice": [
    {
      "groupLabel": "Acme MSA Contract",
      "recommendedKeepPath": ".../Acme_MSA_Contract_2026.pdf",
      "reviewPaths": [".../Acme_MSA_Contract_2026 (1).pdf"],
      "rationale": "Exact newer copy exists in nested Attachments folder."
    }
  ],
  "cleanupRecommendations": [
    "Archive or remove the two 110-day-old Zoom installer DMGs to reclaim immediate space.",
    "Move tax and medical records out of the general Downloads workspace into a dedicated Private or Official folder."
  ],
  "suggestedFolderStrategy": "Standard category folders fit well; consider separating 2025 tax documents into a yearly subfolder.",
  "droppedInvalidCitations": 0
}
```

---

## 5. Security, Permissions & Trust Boundaries

1. **Strict Read-Only Guarantee:** `folder-audit` declares only `READ` capabilities (`EffectClass.READ`). It cannot create, modify, move, or delete files.
2. **Canonical Path Scoping:** Every Rust capability (`scan`, `inspect`, `hash`) and Tauri's `reveal_in_file_manager` enforces canonicalized `targetDirectory` containment (`AGENTS.md` §6).
3. **Privacy-Safe Cloud AI Redaction:**
   - When `includeAiInsights: true` and the active LLM provider is a Cloud provider (`gemini` / `openai`), the runtime enforces existing Milestone 5 fail-closed guards (`MODEL_NOT_CONFIGURED`, `PRIVACY_CONSENT_REQUIRED`).
   - `compute.folder_audit.prepare_ai@1` **never includes raw text snippets** for files flagged as `SENSITIVE`/`PRIVATE`, credentials (`.env`, `.pem`, `.key`, `.p12`, `id_rsa`), or matching `privateKeywords`—only sanitized structural metadata (category, size, age, anonymized flag) is passed.
   - All untrusted filenames and safe headers are wrapped in explicit `<untrusted_workspace_metadata>` delimiters to prevent prompt injection (`AGENTS.md` §4 Invariant 7).
4. **No Sensitive Logging:** Audit events and logs record only aggregate counts, health scores, and step timings—never file contents or API keys.

---

## 6. Reliability, Verification & Failure Handling

1. **Graceful Offline Degradation:**
   - When `includeAiInsights` is `false` (default), the workflow executes purely deterministically in <200 ms with zero network or LLM calls.
   - If `includeAiInsights` is `true` and the LLM hits rate limits (`MODEL_RATE_LIMITED`) or is unreachable, the workflow surfaces a clear actionable error (and deterministic audit findings already persisted in checkpoint step `analyze_folder` remain visible so the user never loses the deterministic audit!).
2. **Post-LLM Verification:** `compute.folder_audit.verify_ai@1` verifies that every path/ID returned by the LLM matches a real scanned file and tracks `droppedInvalidCitations`.
3. **Bounded Payloads:** `files[]` returned in the checkpoint report is capped (e.g., top 500 entries sorted by size/alert relevance with `truncated: true` metadata) so huge directories never bloat SQLite checkpoint JSON or slow down React rendering.
4. **Health Score Determinism:** Score calculation is 100% deterministic and pure, making unit tests exact and reproducible across OS runs.

---

## 7. Phased Delivery Plan

- **Phase 1 — Deterministic Audit Engine (`services/orchestrator`):**
  - Implement `FolderAuditReport` DTOs + `OrchestratorRuntimeHints` registrations.
  - Implement `FolderAuditAnalyzeHandler` (`compute.folder_audit.analyze@1`) reusing `DeterministicFileTagger` and `WorkspaceOrganizerPlanHandler` duplicate canonicalization helpers.
  - Add comprehensive unit tests covering health scoring, duplicate clusters, subfolder rollups, age buckets, extension mismatches, credential/sensitive exposure detection, and version-sprawl grouping.
- **Phase 2 — Optional AI Synthesis & Workflow Manifest (`workflows/folder-audit` + `services/orchestrator`):**
  - Implement `FolderAuditPrepareAiHandler` (`compute.folder_audit.prepare_ai@1`) with sensitive-file snippet redaction and `FolderAuditVerifyAiHandler` (`compute.folder_audit.verify_ai@1`) for citation verification.
  - Upgrade `workflows/folder-audit/workflow.json` to v2.0.0 (`HYBRID`, `EITHER` connectivity, no read-only approval pause).
  - Add runtime integration tests for both offline (`includeAiInsights=false`) and mocked AI (`includeAiInsights=true`) runs, plus a fallback test when `folder-audit` smoke tests in Milestone 3 are moved to dedicated test fixtures.
- **Phase 3 — Interactive Audit Insights UI & Workflow Handoff (`apps/desktop`):**
  - Add `workflowPrefillInputs` ephemeral handoff state in `useAppStore` so clicking **"Organize This Folder →"** pre-populates `WorkflowConfigView` (`DynamicWorkflowForm`).
  - Upgrade `FolderAuditReportView` with Health Score gauge, AI Brief card, 4-tab insights view (Overview & Actions, Storage Breakdown, Duplicates & Alerts, All Files), and Copy Markdown Summary.
  - Update `FolderAuditThumb` and add Vitest component tests.
- **Phase 4 — Verification & Documentation:**
  - Run Java (`spotless:check test`), Rust (`fmt`, `clippy`, `test`), Frontend (`format:check`, `lint`, `build`, `test`), and GraalVM AOT native verification (`pnpm build:orchestrator:native`).
  - Update `docs/high-level-architecture.md`, `workflows/README.md`, `specs/README.md`, and `docs/learning/`.

---

## 8. Acceptance Criteria & Verification Plan

- **Unit Tests (Java):**
  - `FolderAuditAnalyzeHandlerTest`: verifies deterministic health score calculation, duplicate cluster grouping & reclaimable bytes, subfolder size rollups, age buckets, magic-byte extension mismatch finding, sensitive/credential file detection (`.env`, `.pem`, medical/tax keywords), empty file/partial download detection, and version-sprawl grouping.
  - `FolderAuditPrepareAiHandlerTest` & `FolderAuditVerifyAiHandlerTest`: verifies sensitive-file snippet redaction and stripping of hallucinated `fileId` citations.
- **Integration Tests (Java):**
  - Offline run (`includeAiInsights=false`) succeeds with zero LLM calls and produces a verified `FolderAuditReport` without blocking on approval.
  - Hybrid run (`includeAiInsights=true`) succeeds with a stubbed `ModelGateway`, produces a verified `AiAuditBrief`, and fails closed when cloud privacy consent is missing.
- **Frontend Tests (Vitest):**
  - `FolderAuditReportView.test.tsx`: renders Health Score, Reclaimable Space, Hygiene Alerts, Duplicate Clusters, AI Brief panel (when present), and triggers workflow handoff callback with pre-filled inputs.
- **Manual / End-to-End Verification:**
  - Run **Folder Audit** against `/Users/biplav/Downloads/test-organizer` (nested clutter) in both **Offline** and **AI Insights** modes, inspect all 4 report tabs, click **Reveal**, and click **Organize This Folder →** to verify seamless handoff to `Smart Workspace Organizer`.

---

## 9. Open Questions / Deferred Decisions

1. **Default for `includeAiInsights`:** Should AI Executive Insights default to `false` (instant zero-token offline audit by default, opt-in toggle per run) or automatically default to `true` when the user has already configured an active LLM model? *(Recommendation: default `false` in the workflow schema so it is always fast and predictable, with a clear one-click toggle + info hint when a model is configured.)*
2. **Existing Milestone 3 runtime smoke tests:** Some backend unit tests in `services/orchestrator` currently test `APPROVAL` pause/resume using `folder-audit`. Moving that minimal approval smoke test to a dedicated test fixture JSON in `src/test/resources/` keeps unit tests clean while letting `folder-audit` drop its unnecessary read-only approval pause. Confirm this is acceptable.
3. **Exporting reports to disk vs. Clipboard Copy:** Should v1 of the upgraded UI ship with **Copy Markdown Summary** (zero write permissions needed) and defer saving `.md`/`.json` audit reports to disk, or also support saving a report file via Tauri save dialog?
