# Feature Specification: Desktop UI Design System, Onboarding & Workflow Home

- **Spec ID:** `0004`
- **Status:** `Implemented`
- **Milestone:** `Milestone 4.5 (Desktop UI Foundation)`
- **Related Docs:** [AGENTS.md](../../AGENTS.md), [product-vision.md](../../docs/product-vision.md), [high-level-architecture.md](../../docs/high-level-architecture.md)
- **Related ADRs:** [ADR-0001](../../docs/decisions/0001-local-backend-lifecycle-and-ipc.md), [ADR-0002](../../docs/decisions/0002-desktop-execution-engine-and-native-ipc.md), [ADR-0003](../../docs/decisions/0003-workflow-package-format-and-sqlite-persistence.md), [ADR-0004](../../docs/decisions/0004-desktop-ui-design-system.md)

---

## 1. Objective & Context

Upgrade `apps/desktop` from its initial functional MVP prototype (`index.css`) into a cohesive, modern, fluid, and accessible macOS desktop experience inspired by **Linear, Raycast, and Arc**.

This milestone establishes the shared design system and workspace shell before Milestone 5 (AI Document Finder & Model Provider Settings) and Milestone 6 (Hybrid Smart Document Organizer), delivering:

1. **A standardized, AI-agent-friendly UI stack:** Tailwind CSS v4, `shadcn/ui` (Radix UI primitives), Lucide React, Motion, and selectively curated React Bits accents — with zero competing UI libraries.
2. **A welcoming First-Time Onboarding Experience:** Explains what the platform does, how outcome-oriented local-first workflows simplify daily tasks, why it is safe and reversible, and surfaces a non-blocking macOS system readiness glimpse.
3. **A Visual Workflow Home Gallery:** Presents workflows as **large, expressive widget thumbnails** with custom visual artwork for flagship workflows (`workspace-organizer`, `folder-audit`) and an automatic schema-driven thumbnail generator for all future JSON workflows.
4. **A Calm, Focused Desktop Shell:** Collapsible Arc/Linear sidebar, `⌘K` Command Palette, dedicated Activity & Approvals Center (upgrading `OrganizationPlanPreview` while preserving zero-friction low-confidence triage and one-click Undo), System & Permissions view, and Settings shell.

---

## 2. Scope & Explicit Non-Goals

### In Scope
- **Design System & Tooling (`apps/desktop`):**
  - Tailwind CSS v4 (`@tailwindcss/vite`), `@/` path alias in `tsconfig.json` and `vite.config.ts`, semantic CSS variables in `src/styles/tokens.css` (Dark-first default + Light & System modes).
  - Owned `shadcn/ui` primitives under `src/components/ui/` (`Badge`, `Button`, `Collapsible`, `Command`, `Dialog`, `Input`, `ScrollArea`, `Select`, `Separator`, `Switch`, `Tabs`, `Tooltip`).
  - Curated React Bits effects under `src/components/effects/` (`SpotlightCard`, `AmbientAurora`, `BlurText`) with strict `prefers-reduced-motion` fallbacks.
  - Global `<MotionConfig reducedMotion="user">` wrapper.
  - State architecture: `@tanstack/react-query` for all Tauri IPC / orchestrator queries, reactive execution polling, and cache-invalidating mutations; `zustand` (`persist` key `dap.ui.store.v1`) for global UI/chrome state and persisted preferences (`theme`, `sidebarCollapsed`, `onboardingCompleted`); local `useState` for ephemeral form and plan-preview drafts.
- **First-Time Onboarding Flow (`src/features/onboarding/`):**
  - 3-step full-canvas guided introduction (Welcome → Trust & Reversibility → Non-blocking System Readiness).
  - Persisted via Zustand `persist` (`dap.ui.store.v1` in `localStorage`), always skippable (`Skip` button / `Esc`), and replayable from `Settings → General → Replay Welcome Tour`.
- **Workflow Home & Huge Widget Thumbnails (`src/features/workflows/`):**
  - Bento/gallery grid (`1` → `2` → `3` columns responsive) of large workflow widget cards (`min-h-[310px]`, `rounded-2xl`) wrapped in `SpotlightCard`.
  - Custom interactive visual thumbnails for `workspace-organizer` (`WorkspaceOrganizerThumb`) and `folder-audit` (`FolderAuditThumb`).
  - Schema-driven `DefaultWorkflowThumb` generator deriving backdrop pattern, icon cluster, and mini capability pipeline from any `WorkflowSummary`.
  - Mode filters (`All`, `Rule-Based`, `AI`, `Hybrid` — mapping internal `DETERMINISTIC` to user-friendly **`Rule-Based`**), `Offline only` filter toggle, and conditional live banner when an execution is `RUNNING` or `AWAITING_APPROVAL`.
- **Workspace Shell & Core Views:**
  - Collapsible Sidebar (`232px` expanded / `64px` icon rail, `⌘\`) with compact live local-engine status footer pill.
  - Global `ControlLockBanner` pinned above content whenever `engineStatus.controlLock.locked === true`.
  - Global `⌘K` Command Palette (`cmdk`) for workflows, recent runs, navigation, and quick actions.
  - Upgraded `WorkflowConfigView` + `DynamicWorkflowForm` (`src/features/workflows/`), `ActivityView` (master-detail runs, `ExecutionTimeline`, `ApprovalCard`, upgraded `OrganizationPlanPreview`, One-Click Undo in `src/features/execution/`), `SystemReadinessView` (`src/features/system/`), and `SettingsView` (`src/features/settings/`).
  - Full preservation of `?fixture=1` (`src/features/fixture/FixtureSandboxView.tsx`) used by desktop automation tests.

### Out of Scope / Non-Goals
- **No Rust (`src-tauri`, `crates/native-interaction`) or Java (`services/orchestrator`) backend changes** — existing 14 workflow relay commands and backend/engine status contracts are sufficient.
- **No LLM provider API key entry or live model testing yet** — `SettingsView` provides a clean placeholder section for Milestone 5.
- **No competing UI libraries** (MUI, Mantine, Chakra UI, Ant Design).
- **No native macOS folder picker dialog change** — continues using the existing scoped path input + `getSuggestedFolders()` quick-chips (native folder picker dialog can be layered later if desired).

---

## 3. Architecture Boundaries

| Layer | Responsibilities | Explicit Prohibitions |
| --- | --- | --- |
| **Presentation (`apps/desktop/src/components/` & `apps/desktop/src/features/`)** | • Shared UI primitives/shell (`components/`) and feature modules (`features/`: onboarding, workflow gallery, schema-driven forms, approval previews, execution timelines, system/settings, keyboard navigation) | • Must **not** contain orchestration logic, categorization rules, or direct HTTP calls to Spring Boot / Rust native server |
| **Typed IPC Layer (`apps/desktop/src/api/`)** | • Typed Tauri `invoke` wrappers (`backendClient.ts`, `workflowClient.ts`) | • Unchanged contracts; `X-Session-Token` remains strictly inside Rust |
| **Native & Orchestration Layers** | • Unchanged in Milestone 4.5 | • No coupling to React UI structure or visual themes |

---

## 4. Visual Design System & Token Specification

### 4.1 Semantic Color Tokens (`src/styles/tokens.css`)

| Semantic Token | Dark Mode (Default) | Light Mode | Usage |
| :--- | :--- | :--- | :--- |
| `--bg-app` | `#0B0C0F` | `#F7F8FA` | Outer window canvas |
| `--bg-sidebar` | `#0F1115` | `#F1F2F6` | Collapsible sidebar |
| `--bg-surface` | `#14161B` | `#FFFFFF` | Cards, workflow widgets, panels |
| `--bg-surface-hover` | `#1A1D24` | `#F8F9FB` | Interactive hover elevation |
| `--bg-canvas` | `#101217` | `#F3F5F9` | Recessed stage inside workflow thumbnails & path wells |
| `--bg-elevated` | `#1C1F27` | `#FFFFFF` | Modals, `⌘K` palette, popovers, selects |
| `--border-subtle` | `rgba(255, 255, 255, 0.06)` | `rgba(15, 23, 42, 0.07)` | Dividers, recessed thumbnail frames |
| `--border-default` | `rgba(255, 255, 255, 0.10)` | `rgba(15, 23, 42, 0.12)` | Cards, inputs, buttons |
| `--border-strong` | `rgba(255, 255, 255, 0.18)` | `rgba(15, 23, 42, 0.22)` | Hover/focus borders |
| `--text-primary` | `#F4F5F8` | `#0F172A` | Titles, primary labels, metrics |
| `--text-secondary` | `#9CA3B4` | `#475569` | Descriptions, metadata |
| `--text-muted` | `#646B7D` | `#64748B` | Captions, shortcuts, timestamps |
| `--accent-primary` | `#6366F1` | `#4F46E5` | Primary CTA, active nav, focus rings |
| `--accent-primary-hover` | `#818CF8` | `#4338CA` | Primary CTA hover |
| `--accent-soft` | `rgba(99, 102, 241, 0.14)` | `rgba(79, 70, 229, 0.10)` | Selected state, active nav pill |
| `--status-success` | `#22C55E` | `#16A34A` | Healthy, Succeeded, Verified, Offline-safe |
| `--status-warning` | `#F59E0B` | `#D97706` | Awaiting Approval, Low-Confidence, Duplicates |
| `--status-danger` | `#EF4444` | `#DC2626` | Failed, Error, Control Lock Interrupt |
| `--status-info` | `#38BDF8` | `#0284C7` | Running, Scanning, Observation |

### 4.2 Typography, Radii & Elevation
- **Sans:** `-apple-system, BlinkMacSystemFont, "SF Pro Text", "Inter", system-ui, sans-serif` (antialiased).
- **Mono:** `"SF Mono", "JetBrains Mono", ui-monospace, monospace` for paths, SHA-256 snippets, execution IDs, and keycaps.
- **Tabular numerals:** `tabular-nums` on all KPI counters, file counts, byte sizes, and timestamps.
- **Radii:** `16px` (`rounded-2xl`) for Huge Workflow Widgets & Onboarding stage; `12px` (`rounded-xl`) for panels, KPI cards, thumbnail stage; `8px` (`rounded-lg`) for inputs, buttons, nav items; `9999px` for status/mode pills.
- **Dark-mode elevation:** 1px crisp borders + subtle top inner highlight (`inset 0 1px 0 rgba(255,255,255,0.06)`) instead of heavy drop shadows.

---

## 5. First-Time Onboarding Experience

### 5.1 Persistence & Controls
- Stored in `localStorage` under `dap.onboarding.v1.completed` (`"true"`) and `dap.onboarding.v1.dismissedAt` (ISO timestamp).
- First launch renders a full-canvas onboarding experience without sidebar clutter.
- Always provides a subtle top-right **`Skip`** button (and `Esc` key) that marks onboarding completed and opens Home immediately.
- Replayable anytime via **`Settings → General → Replay Welcome Tour`**.
- Automatically bypassed in `?fixture=1` sandbox mode so automated tests are unaffected.

### 5.2 3-Step Story Arc
1. **Step 1 — Welcome ("Describe the outcome. Skip the busywork.")**
   - Calm `AmbientAurora` backdrop + centered glassmorphic stage (`max-w-[680px]`).
   - `BlurText` headline reveal (`350ms`) explaining how the platform simplifies everyday computer tasks without macros, scripts, or blank chatboxes.
   - 3 concise mode pills illustrating **Deterministic** (fast & offline), **AI-Powered** (semantic understanding), and **Hybrid** (AI reasoning + safe deterministic execution).
2. **Step 2 — Built for Trust ("Local-first, transparent, and reversible.")**
   - 3-column mini-bento highlighting:
     1. **Scoped Access** (`FolderLock`): Only touches folders you explicitly choose.
     2. **Preview & Approve** (`ListChecks`): Review every planned change before anything moves.
     3. **One-Click Undo** (`RotateCcw`): Reversible runs keep a local rollback journal.
3. **Step 3 — System Readiness Glimpse ("Your Mac is ready.")**
   - Reads live `getBackendStatus()` and `getEngineStatus()` without ever blocking the user:
     - **Local Orchestrator:** Healthy / Starting… / Unavailable (with retry button).
     - **File & Folder Workflows:** Ready now (offline, zero extra macOS permissions required).
     - **Desktop UI Automation (Optional):** Displays macOS `Accessibility` and `Screen Recording` grant state with non-blocking `Open Settings` links for future cross-app workflows.
   - Primary CTA: **`Explore Workflows →`** transitions smoothly into Home.

---

## 6. Home Screen & Huge Workflow Widget Thumbnails

### 6.1 Home Layout (`WorkflowHomeView`)
- **Header (`h-16`):** Title **"Workflows"** + concise subtitle, `⌘K` search trigger pill, mode filter tabs (`All`, `Deterministic`, `AI`, `Hybrid`), and `Offline only` toggle chip.
- **Conditional Active Run Strip:** Appears at the top of Home only when a run is `RUNNING` or `AWAITING_APPROVAL`, offering a 1-click **`Review Now →`** jump to Activity.
- **Huge Workflow Widget Grid:** `grid-cols-1 lg:grid-cols-2 2xl:grid-cols-3 gap-5`, generous widget cards (`min-h-[310px]`, `rounded-2xl`) wrapped in `SpotlightCard`.

### 6.2 Huge Workflow Widget Anatomy (`WorkflowWidgetCard`)
1. **Visual Thumbnail Stage (Top ~58%, `h-48`):** Recessed `rounded-xl` canvas (`--bg-canvas`) displaying rich workflow artwork, floating top-left **Execution Mode** pill (`Deterministic` / `AI-Powered` / `Hybrid`), floating top-right **Connectivity** pill (`Offline` / `Online` / `Offline / Online`), and subtle hover micro-motion.
2. **Details & Action Footer (Bottom ~42%):**
   - Title (`16px` semibold) + version tag on hover.
   - Concise 2-line benefit-oriented description.
   - Footer row: `Undoable` indicator (when `reversibility === "REVERSIBLE"`) + formatted category on the left; `Configure →` affordance on the right.
3. **Accessibility:** Entire card is keyboard-focusable (`Enter`/`Space` opens `WorkflowConfigView`) with visible indigo focus ring.

### 6.3 Thumbnail Registry & Schema-Driven Fallback (`thumbnailRegistry.tsx`)
- **`workspace-organizer` (`WorkspaceOrganizerThumb`):** Stylized "messy files → structured folder tree" graphic showing floating file chips (`IMG_4021.png`, `Invoice_Q3.pdf`, `Archive_copy.zip` with amber duplicate tag) flowing into `/Finance`, `/Screenshots`, and `/_Duplicates`, with subtle lift/alignment on hover.
- **`folder-audit` (`FolderAuditThumb`):** Stylized folder-inspection radar lens paired with a verified 3-row audit summary checklist (`Entries indexed`, `Permissions verified`, `Summary ready`).
- **`DefaultWorkflowThumb` (Automatic Schema-Driven Fallback):** Derives backdrop pattern/glow from `executionMode`, centerpiece icon cluster from `category`/`requiredCapabilities`, and a 3-chip mini capability pipeline strip from `requiredCapabilities` so future JSON workflows (`document-finder`, `hybrid-smart-organizer`, etc.) render high-craft widgets automatically without frontend edits.

---

## 7. Workspace Shell, `⌘K` Palette, Activity Center & `OrganizationPlanPreview`

- **Collapsible Sidebar (`Sidebar.tsx`):** `232px` expanded / `64px` collapsed (`⌘\`), navigation for **Home**, **Activity** (with live amber badge for pending approvals / sky pulse for active runs), **System**, and **Settings**, plus a compact bottom **Local Engine Status Pill** (clicking opens System view).
- **`ControlLockBanner.tsx`:** Global high-contrast strip pinned above main content only when `engineStatus.controlLock.locked === true`, with instant **`Release Control`** action.
- **`CommandPalette.tsx` (`⌘K` / `Ctrl+K`):** Instant fuzzy launcher for all workflows, last 5 executions, view navigation, theme toggle, sidebar toggle, health check, and onboarding replay.
- **`WorkflowConfigView.tsx` & `DynamicWorkflowForm.tsx`:** Centered studio form (`max-w-2xl`) using shadcn `Input`, `Switch`, `Select`, `Button`, suggested folder quick-chips, approved-scope explanation, and context-aware primary CTA (`Run Workflow` vs `Preview Plan (Dry Run)`).
- **`ActivityView.tsx`:** Master-detail split layout with filterable run list (`All`, `Needs Approval`, `Running`, `Completed`), lifecycle controls (`Pause`, `Resume`, `Cancel`), One-Click **Undo All Changes** banner for reversible succeeded runs, stepped human-readable `ExecutionTimeline`, and a collapsible **"Execution Journal & Technical Details"** disclosure.
- **Upgraded `OrganizationPlanPreview.tsx`:** Preserves 100% of Milestone 4 functionality & zero-friction UX:
  - 4-column `tabular-nums` KPI strip (`Analyzed`, `Planned Moves`, `Duplicates / Reclaimable`, `Low Confidence`).
  - **Default-collapsed** amber `Collapsible` triage drawer for low-confidence files (apply immediately with default action or expand to override individual files).
  - Expandable folder cards with per-file include/exclude checkboxes, tag tooltips (`source` + `detail`), duplicate badges, and inline category override `Select`.
  - Sticky bottom approval bar with live selected count, `Cancel Plan`, and `Apply Changes`.

---

## 8. React Bits & Motion Discipline Budget

Maximum **4 curated effects** across the entire application, all respecting `prefers-reduced-motion`:

| # | Primitive | Location | Reduced-Motion Fallback |
| --- | --- | --- | --- |
| 1 | `SpotlightCard` (React Bits) | Home `WorkflowWidgetCard` | Static border highlight; pointer tracking disabled |
| 2 | `AmbientAurora` (React Bits) | Onboarding backdrop only | Static gradient mesh |
| 3 | `BlurText` (React Bits) | Onboarding Step 1 headline only | Immediate opacity `1`, `blur(0px)` |
| 4 | `Motion` (`motion/react`) | Onboarding step transitions, Home grid subtle stagger (`<=240ms`), Sidebar width, Collapsible drawers | Global `<MotionConfig reducedMotion="user">` |

---

## 9. Dependencies (`apps/desktop/package.json`)

- **Production:** `@tanstack/react-query`, `zustand`, `clsx`, `tailwind-merge`, `class-variance-authority`, `lucide-react`, `cmdk`, `motion`, `@radix-ui/react-collapsible`, `@radix-ui/react-dialog`, `@radix-ui/react-scroll-area`, `@radix-ui/react-select`, `@radix-ui/react-separator`, `@radix-ui/react-slot`, `@radix-ui/react-switch`, `@radix-ui/react-tabs`, `@radix-ui/react-tooltip`.
- **Dev:** `tailwindcss`, `@tailwindcss/vite`.

All libraries are MIT/Apache-2.0 licensed, actively maintained, and React 19 compatible.

---

## 10. Acceptance Criteria & Verification

1. **First-Time Onboarding:** Fresh `localStorage` launches the 3-step onboarding flow; `Skip` and `Esc` immediately transition to Home and persist completion; `Settings → Replay Welcome Tour` re-opens onboarding cleanly; `?fixture=1` bypasses onboarding.
2. **Workflow Home & Huge Thumbnails:** Home displays workflows as large widget cards (`WorkflowWidgetCard`) with custom thumbnails for `workspace-organizer` and `folder-audit` and an automatic `DefaultWorkflowThumb` for any arbitrary workflow summary; mode and offline filters work accurately.
3. **Workspace Shell & Keyboard UX:** Sidebar collapses/expands (`⌘\`) with persisted preference; `⌘K` opens the Command Palette and navigates to workflows, recent runs, views, and theme toggle; `ControlLockBanner` appears when `controlLock.locked === true`.
4. **End-to-End Functional Parity:** Dynamic workflow configuration, live execution timeline, `OrganizationPlanPreview` (including collapsed low-confidence drawer, per-file exclude/category overrides, and approval submission), Pause/Resume/Cancel, and One-Click Undo all pass automated tests and preserve existing Tauri IPC contracts.
5. **Accessibility & Reduced Motion:** All interactive controls are keyboard-navigable with visible focus rings; animations respect `prefers-reduced-motion: reduce`; Dark and Light themes maintain readable contrast.
6. **Build & Quality Gates:** `pnpm --filter @dap/desktop format:check && lint && build && test` passes with zero errors or warnings, including updated component tests covering onboarding, Home widget thumbnails, `⌘K` palette, and `OrganizationPlanPreview`.
