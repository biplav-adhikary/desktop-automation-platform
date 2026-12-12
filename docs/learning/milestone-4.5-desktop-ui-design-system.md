# Milestone 4.5: Desktop UI Design System & State Architecture

## What We Built
A Linear / Raycast / Arc-inspired desktop UI in `apps/desktop` using Tailwind CSS v4, shadcn/ui, Lucide React, Motion, and selective React Bits animations:
- First-time onboarding modal introducing the workflow-first platform
- Workflow gallery with custom animated widget thumbnails & `⌘K` command palette
- Schema-driven workflow configuration with native OS folder picker
- Activity & Approvals center with live execution timeline, dry-run tree preview, and one-click undo

## Problems We Tackled & How We Solved Them

### 1. Separating server/IPC state from UI chrome state and form drafts
- **Problem:** Mixing backend API data, polling timers, theme toggles, and unsaved form fields inside one store causes stale caches and tangled React effects.
- **Solution:** Split state cleanly by ownership:
  - **TanStack Query (`@tanstack/react-query`)** for Tauri IPC / backend server state (caching, reactive polling while `RUNNING`, mutation cache invalidation).
  - **Zustand (persisted)** strictly for global UI chrome (theme, sidebar, onboarding dismissed, active navigation).
  - **Local `useState`** for ephemeral form inputs and unsaved approval plan overrides.

### 2. Real desktop UX gotchas we caught in live testing
- **Window resize & scroll bugs:** Fixed outer shell layout to `h-screen overflow-hidden` with internal scroll containers so it behaves like a native desktop app rather than a web page; stabilized onboarding modal with a consistent `min-height` across steps so the dialog never jumps size on "Next".
- **Light mode contrast:** Dark mode looked crisp immediately, but light mode widgets and accents were washed out — tuned semantic CSS tokens and chart/widget accents separately for high contrast in both themes.
- **OS-specific copy & placeholders:** Centralized OS differences (`Reveal in Finder` vs. `Show in Explorer`, macOS vs. Windows path placeholders) into `src/lib/platform.ts` instead of hardcoding macOS/Windows strings in components.
- **Feature-driven folder hygiene:** Moved UI code out of a flat `components/` dump into `features/{onboarding,workflows,execution,settings,command-palette}/` while keeping `components/ui/` strictly for reusable shadcn primitives.

## Key Takeaways
- **Treat React strictly as presentation + state orchestration.** No business logic or direct OS access ever leaks into React.
- **Always test both Dark and Light themes and small resized windows** — desktop apps get resized constantly.
