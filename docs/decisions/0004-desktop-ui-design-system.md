# ADR-0004: Desktop UI Design System, Component Stack, and Motion Discipline

- **Status:** Accepted
- **Date:** 2026-12-11
- **Related Spec:** [0004-desktop-ui-foundation.md](../../specs/features/0004-desktop-ui-foundation.md)
- **Context:** Milestones 1–4 delivered functional end-to-end orchestration, native macOS capabilities, and the Smart Workspace Organizer using a minimal hand-rolled CSS prototype (`apps/desktop/src/index.css`). Before building Milestone 5 (AI Document Finder + Model Provider Settings) and Milestone 6 (Hybrid Smart Document Organizer), the desktop application needs a consistent, accessible, high-craft UI foundation inspired by Linear, Raycast, and Arc that both human contributors and AI coding agents can extend cleanly.

---

## Decisions

### 1. Core Frontend UI Stack (`apps/desktop`)
- **Tailwind CSS v4 (`tailwindcss` + `@tailwindcss/vite`):** CSS-first styling and semantic design tokens (`@theme` mapped to CSS custom properties in `src/styles/tokens.css`).
- **shadcn/ui (Radix UI primitives + `class-variance-authority` + `clsx` + `tailwind-merge` + `cmdk`):** Primary component library for all functional interactive controls (`Button`, `Dialog`, `Command`, `Select`, `Switch`, `Collapsible`, `Tabs`, `Tooltip`, `ScrollArea`, `Separator`, `Badge`, `Input`). Components live as owned, readable source files under `src/components/ui/`.
- **Lucide React (`lucide-react`):** Sole icon library (`1.5px` stroke weight default) for consistent desktop iconography.
- **Motion (`motion`):** Optional, selective animation engine for layout/drawer transitions and view continuity, globally wrapped in `<MotionConfig reducedMotion="user">`.
- **React Bits (curated copy-in primitives under `src/components/effects/`):** Used selectively for high-craft visual accents (`SpotlightCard`, `AmbientAurora`, `BlurText`), never as heavy or distracting animation overload.
- **State & Server Data Architecture:**
  - **`@tanstack/react-query`:** Owns all Tauri IPC / orchestrator server state (`workflows`, `workflow detail`, `suggestedFolders`, `executions`, `events`, `journal`, `engineStatus`), reactive polling while executions are active (`RUNNING` / `VALIDATING` / `QUEUED` / `COMPENSATING`), and mutations with automatic cache invalidation.
  - **`zustand` (with `persist` middleware under `dap.ui.store.v1`):** Owns global UI & app chrome state — persisted preferences (`theme`, `sidebarCollapsed`, `onboardingCompleted`) and ephemeral shell state (`activeView`, `selectedWorkflowId`, `selectedExecutionId`, `modeFilter`, `offlineOnly`, `commandPaletteOpen`, pushed `backendStatus` snapshots).
  - **Local `useState`:** Reserved strictly for ephemeral drafts (`DynamicWorkflowForm` values, `OrganizationPlanPreview` exclude/override selections and collapsed drawers, `ApprovalCard` notes, `OnboardingFlow` active step, `FixtureSandboxView`).
- **Explicit Prohibition:** Do **not** introduce competing component libraries (MUI, Mantine, Chakra UI, Ant Design, Blueprint, etc.).

### 2. Why Copy-In Primitives (`shadcn/ui` + `React Bits`) Over Monolithic UI Kits
- **Full source transparency:** Both human developers and AI coding agents can inspect and refine exact Tailwind classes, ARIA attributes, and state hooks directly in `src/components/ui/` without fighting opaque library theme overrides.
- **Accessibility by default:** Radix UI handles focus trapping, keyboard navigation, roving tabindex, screen-reader roles, and portal layering cleanly inside Tauri WebViews.
- **Small bundle & fast WebView startup:** Only the primitives actually used are included, keeping the desktop app responsive and lightweight.

### 3. Dark-First Semantic Token Architecture
- Default to a **Dark** desktop palette (`#0B0C0F` app canvas, `#14161B` surface, `#6366F1` indigo accent, crisp 1px hairlines and subtle top inner highlights) with full **Light** and **System** theme support via `.dark` / `.light` root classes persisted in `localStorage`.
- Components must consume semantic CSS tokens (`--bg-surface`, `--text-primary`, `--border-default`, `--status-warning`, etc.) rather than hardcoded hex colors so Light and Dark modes remain consistent across all future workflows.

### 4. Strict Motion & Visual Effects Budget
- Visual effects are capped to a small, intentional set (`SpotlightCard` on Home workflow widgets, `AmbientAurora` + `BlurText` on first-time onboarding, and subtle `Motion` transitions for drawers/views).
- Every animated component must honor `prefers-reduced-motion: reduce` (instant opacity transitions, no pointer-tracking or keyframe drift).

### 5. UI Independence, Friendly Labeling & Schema-Driven Workflow Presentation
- Consistent with `AGENTS.md` §3–§4, React remains a strict presentation layer communicating exclusively via typed Tauri IPC clients (`src/api/backendClient.ts`, `src/api/workflowClient.ts`).
- User-facing UI labels translate internal technical enums into plain language (for example, `DETERMINISTIC` in JSON/API contracts renders as **`Rule-Based`** in badges, filters, and onboarding copy) without altering backend contracts.
- Workflow configuration (`DynamicWorkflowForm`) and workflow gallery thumbnails (`DefaultWorkflowThumb` fallback in `thumbnailRegistry.tsx`) derive cleanly from declarative `workflow.json` metadata so adding a new workflow never requires editing core UI routing or layout code.

---

## Trade-offs & Consequences

- **Positive:** Uniform Linear/Raycast/Arc desktop feel; high accessibility; zero vendor lock-in; reusable foundation ready for Milestone 5 (Document Finder & Model Settings) and Milestone 6 (Hybrid Organizer).
- **Trade-off:** Owned `src/components/ui/` files require disciplined conventions so contributors do not duplicate primitives or drift from design tokens. Mitigated by documenting exact folder roles in `apps/desktop/README.md` and `specs/features/0004-desktop-ui-foundation.md`.
