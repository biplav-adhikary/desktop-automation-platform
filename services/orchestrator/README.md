# Orchestrator Service (`services/orchestrator`)

Local Java 21+ / Spring Boot 4 client-agnostic workflow orchestration backend.

## Responsibilities & Boundaries

- Owns workflow discovery and validation, the durable 10-state execution lifecycle, approval gates, crash recovery, SQLite persistence (via `JdbcClient` + Flyway), execution strategy selection (`Headless` -> `Accessibility` -> `Visual`), permission/policy validation, and execution events.
## Package Architecture (Structured Vertical Slices)

Organized as **Domain -> Sub-domain (Vertical Slice) -> Technical Role** (`api/`, `domain/`, `persistence/`, `adapter/`, `model/`) with strict one-way dependencies (`capabilities/* -> execution -> {engine, workflow, llm} -> platform/*`):

- `platform/` — Cross-cutting non-API infrastructure:
  - `platform/web/` — Shared error DTOs (`ApiErrorResponse`), domain exceptions (`ResourceNotFoundException`, `ConflictException`), and centralized `ApiExceptionHandler`.
  - `platform/security/` — Loopback `X-Session-Token` + origin validation (`LocalBoundaryFilter`).
  - `platform/persistence/` — Single-owner SQLite `DataSource` (`WAL`, `foreign_keys=ON`, `busy_timeout=5000`) and Flyway migrations (`src/main/resources/db/migration/`).
  - `platform/profile/` — Local profile tenancy (`profiles` table seeded with `'default'`, `X-Profile-Id` resolver).
  - `platform/nativeclient/` — Authenticated HTTP/JSON (`X-Native-Token`) client and contract DTOs for `crates/native-interaction`.
  - `platform/aot/` — GraalVM AOT native-image reflection/resource hints (`OrchestratorRuntimeHints`).
- **Feature Vertical Slices (REST API owners):**
  - `health/` — Loopback health endpoint (`/api/v1/health`), kept flat as a 3-file slice.
  - `engine/` (`api/`, `domain/`) — `ExecutionStrategySelector`, `CapabilityPolicyValidator`, `ActionVerifier`, `ExecutionEventHub`, `DesktopExecutionEngine`, `EngineDiagnosticsService`, `WindowObservationService`, `WindowSnapshotStore`, `AxContextSerializer`, `WindowObservationPolicy`, and `/api/v1/engine` diagnostics + read-only window observation controller.
  - `workflow/` (`api/`, `domain/`, `model/`, `persistence/`) — Spring-free `WorkflowPackage` models (`model/`), manifest loader/validator (`workflows/*/workflow.json`), SQLite catalog index, and `/api/v1/workflows` controller.
  - `execution/` (`api/`, `domain/`, `persistence/`) — `WorkflowRuntimeService` (10-state machine, optional async worker execution via `?async=true`, transactional checkpointing, approval overrides, pause/resume/cancel, action journaling), `RollbackService` (conflict-safe reverse-order `COMPENSATING` undo), `LocalCapabilityRegistry` (`compute.*` & `runtime.*`), `TemplateResolver`, `ExecutionRecoveryService`, SQLite repositories, and `/api/v1/executions` controller (including `/plan` and `/undo`).
  - `llm/` (`api/`, `domain/`, `adapter/`, `persistence/`) — Model-independent LLM domain contracts, curated `ModelCatalog`, profile-scoped SQLite provider metadata, `/api/v1/models` controller, and isolated external adapters (`LangChain4jModelGateway`, `NativeSecretResolver`).
- **Workflow Capability Packs (no REST controllers; plug into `execution` via `LocalCapabilityHandler` / `PlanRefinerPort`):**
  - `capabilities/organizer/` (`model/`) — Deterministic multi-signal file classifier (`DeterministicFileTagger`), size-collision candidate selector, reusable `OrganizationPlan` planner (`WorkspaceOrganizerPlanHandler`), shared `OrganizationPathSafety` (nested path validation, extension-preserving renames, `" {number}"` collision resolution), and fault-tolerant batch executor (`ApplyOrganizationPlanHandler`).
  - `capabilities/aiorganizer/` (`model/`) — Hybrid AI Folder Organizer capability pack: `IgnorePatternMatcher`, local Privacy Shield (`SensitiveContentRedactor`), target selector & context builder (`compute.ai_organizer.*`), deterministic `AiOrganizationPlanCompiler`, and conversational `AiOrganizationPlanRefiner` implementing `PlanRefinerPort`.
  - `capabilities/finder/` — AI-powered Document Finder local compute handlers (`select_targets`, `prepare`, `verify`).
  - `capabilities/audit/` (`model/`) — Intelligent Folder & Workspace Audit local compute handlers (`compute.folder_audit.analyze@1`, `compute.folder_audit.prepare_ai@1`, `compute.folder_audit.verify_ai@1`), reusing `DeterministicFileTagger` and `SensitiveContentRedactor`.
  - `capabilities/compare/` (`model/`) — Cross-Window Compare & Decide handlers (`compute.compare.collect_sources@1`, `compute.compare.verify_and_sanitize@1`), `jsoup`-backed `HtmlReportSanitizer`, compact `ComparePromptBuilder`, and post-execution `CompareReportRefiner` implementing `ReportRefinerPort`.
- Does **not** call operating-system APIs directly for workflow side effects; all desktop/filesystem operations pass through defined IPC/capability contracts to the Rust native layer.

## Key Environment Variables

- `ORCHESTRATOR_SESSION_TOKEN` — Required per-launch bearer token for `X-Session-Token` on `/api/**`.
- `ORCHESTRATOR_NATIVE_URL` & `ORCHESTRATOR_NATIVE_TOKEN` — Loopback URL and `X-Native-Token` for the Rust native capability server.
- `ORCHESTRATOR_DB_PATH` — Optional SQLite path override (default: `~/Library/Application Support/DesktopAutomationPlatform/orchestrator.db`).
- `ORCHESTRATOR_WORKFLOWS_DIR` — Optional directory override for scanning `workflow.json` packages (default: repo `workflows/`).

## Commands

```bash
./mvnw test                                 # Run unit, persistence, and MockMvc tests
./mvnw package -DskipTests                  # Build executable JAR (fast dev loop)
node ../../scripts/orchestrator.mjs build-native  # Build GraalVM CE AOT native binary
./mvnw spotless:check                       # Verify Java formatting
./mvnw spring-boot:run                      # Run standalone (requires ORCHESTRATOR_SESSION_TOKEN)
```
