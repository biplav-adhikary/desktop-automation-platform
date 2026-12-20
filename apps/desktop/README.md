# Desktop Application (`@dap/desktop`)

Tauri 2 desktop host and React + TypeScript user interface (Linear / Raycast / Arc-inspired design system per [ADR-0004](../../docs/decisions/0004-desktop-ui-design-system.md) and [Spec 0004](../../specs/features/0004-desktop-ui-foundation.md)).

## Boundaries & Structure

- `src/` — React presentation, state layers, and typed Tauri IPC clients (never calls OS/native capability endpoints directly or embeds orchestration logic):
  - `api/` — Typed Tauri `invoke` / event wrappers (`backendClient.ts`, `workflowClient.ts`, `modelClient.ts`).
  - `stores/` — Global UI & app chrome state via `zustand` (`persist` under `dap.ui.store.v1`) (`useAppStore.ts`).
  - `hooks/queries/` — `@tanstack/react-query` hooks for IPC queries, reactive active-execution polling, and cache-invalidating mutations (`useSystemQueries.ts`, `useWorkflowQueries.ts`, `useModelQueries.ts`).
  - `styles/` — Tailwind CSS v4 (`index.css`) + Dark-first & Light semantic CSS tokens (`tokens.css`).
  - `components/` — Shared, domain-agnostic UI primitives and shell chrome:
    - `components/ui/` — Owned, accessible `shadcn/ui` primitives backed by Radix UI (`button`, `badge`, `input`, `switch`, `select`, `tabs`, `collapsible`, `dialog`, `command`, `tooltip`, `scroll-area`, `separator`).
    - `components/effects/` — Curated React Bits-inspired accents (`SpotlightCard`, `AmbientAurora`, `BlurText`), all honoring `prefers-reduced-motion`.
    - `components/layout/` — Collapsible `Sidebar`, `AppShell`, global `ControlLockBanner`, and `⌘K` `CommandPalette`.
  - `features/` — Domain-driven UI feature modules (mirroring `src-tauri/src/features/`):
    - `features/models/` — Centralized `ModelConfigProvider` context managing model catalog, SQLite config, named API keys, and deduplicated lazy Touch ID session unlocking.
    - `features/onboarding/` — 3-step skippable/replayable First-Time Onboarding flow.
    - `features/workflows/` — Huge workflow widget gallery (`WorkflowHomeView`, `WorkflowWidgetCard`, domain `categoryIcons.ts`, `thumbnails/` with custom artwork + automatic schema-driven `DefaultWorkflowThumb`), `WorkflowConfigView` (with inline model switcher), and schema-driven `DynamicWorkflowForm`.
    - `features/execution/` — Master-detail & Focus View `ActivityView`, `ExecutionTimeline`, `ApprovalCard`, `PlanRefinementChat`, reusable `OrganizationPlanPreview` (Privacy Shield summary, ignored files drawer, optional low-confidence triage, 1-click Undo), `ComparisonReportView` & `ComparisonStudioModal`, `FolderAuditReportView`, and animated `AiErrorFallbackCard` for rate-limit / 503 recovery.
    - `features/system/` & `features/settings/` — `SystemReadinessView` (orchestrator health, native macOS permission Settings launcher, capability list) and `SettingsView` + `ModelProviderSection` (multiple named API keys, persistent default selection, instant model switching, Touch ID session lock/unlock).
    - `features/fixture/` — `?fixture=1` sandbox view (`FixtureSandboxView.tsx`) for desktop accessibility smoke tests.
- `src-tauri/src/` — Feature-driven Rust Tauri host:
  - `lib.rs` & `state.rs` — App composition root and shared `AppState` container.
  - `commands/` — Thin Tauri IPC handlers (`backend_commands.rs`, `engine_commands.rs`, `model_commands.rs`, `workflow_commands.rs`); no business logic.
  - `features/backend/` — Spring Boot process lifecycle, bundled GraalVM native binary & `workflows/` resolution, loopback HTTP client (`X-Session-Token`), and health monitoring (`models.rs`, `config.rs`, `client.rs`, `service.rs`).
  - `features/native_bridge/` — Hosts the authenticated `crates/native-interaction` Axum server and shared `SessionCachedSecretStore` vault (`service.rs`).
  - `utils/` — Pure helpers (`time.rs`).
- `src-tauri/tauri.native.conf.json` — Tauri bundle override embedding the compiled GraalVM `orchestrator` native binary and `workflows/` for standalone `.app`/`.dmg` packaging.

## Commands

```bash
pnpm --filter @dap/desktop dev           # Vite UI preview only
pnpm --filter @dap/desktop tauri dev     # Tauri + Vite + managed orchestrator
pnpm --filter @dap/desktop build         # Type-check + production Vite bundle
pnpm --filter @dap/desktop test          # Vitest tests
pnpm --filter @dap/desktop lint          # ESLint
pnpm --filter @dap/desktop format:check  # Prettier verification
```
