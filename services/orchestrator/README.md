# Orchestrator Service (`services/orchestrator`)

Local Java 21+ / Spring Boot 4 client-agnostic workflow orchestration backend.

## Responsibilities & Boundaries

- Owns workflow discovery and validation, the durable 10-state execution lifecycle, approval gates, crash recovery, SQLite persistence (via `JdbcClient` + Flyway), execution strategy selection (`Headless` -> `Accessibility` -> `Visual`), permission/policy validation, and execution events.
- Packages:
  - `api/` — Shared error DTOs (`ApiErrorResponse`), domain exceptions (`ResourceNotFoundException`, `ConflictException`), and centralized `ApiExceptionHandler`.
  - `aot/` — GraalVM AOT native-image reflection/resource hints (`OrchestratorRuntimeHints`).
  - `health/` & `security/` — Loopback health endpoint and `X-Session-Token` + origin validation (`LocalBoundaryFilter`).
  - `llm/` — Model-independent LLM domain contracts, curated `ModelCatalog`, profile-scoped SQLite provider metadata, OS keychain secret resolution (`NativeSecretResolver`), `/api/v1/models` controller, and isolated LangChain4j adapter (`llm/adapter/`).
  - `finder/` — AI-powered Document Finder local compute handlers (`select_targets`, `prepare`, `verify`).
  - `persistence/` — Single-owner SQLite `DataSource` (`SQLiteConfig` with `WAL`, `foreign_keys=ON`, `busy_timeout=5000`) and Flyway migrations (`src/main/resources/db/migration/`).
  - `profile/` — Local profile tenancy (`profiles` table seeded with `'default'`, `X-Profile-Id` resolver).
  - `workflow/` — Pure-domain `WorkflowPackage` models (`workflow/model/`), manifest loader/validator (`workflows/*/workflow.json`), SQLite catalog index, and `/api/v1/workflows` controller.
  - `runtime/` — `WorkflowRuntimeService` (10-state machine, optional async worker execution via `?async=true`, transactional checkpointing, approval overrides, pause/resume/cancel, action journaling), `LocalCapabilityRegistry` (`compute.*` & `runtime.*`), `TemplateResolver`, `ExecutionRecoveryService`, SQLite repositories, and `/api/v1/executions` controller (including `/plan` and `/undo`).
  - `organizer/` — Deterministic multi-signal file classifier (`DeterministicFileTagger`), size-collision candidate selector, reusable `OrganizationPlan` planner (`WorkspaceOrganizerPlanHandler`), fault-tolerant batch executor with Write-Ahead `action_journal` & rollback manifest (`ApplyOrganizationPlanHandler`), and conflict-safe `RollbackService` (`COMPENSATING`).
  - `nativeclient/` — Authenticated HTTP/JSON (`X-Native-Token`) client and contract DTOs for `crates/native-interaction`.
  - `engine/` — `ExecutionStrategySelector`, `CapabilityPolicyValidator`, `ActionVerifier`, `ExecutionEventHub`, `DesktopExecutionEngine`, `EngineDiagnosticsService`, and `/api/v1/engine` diagnostics controller.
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
../../scripts/orchestrator.sh build-native  # Build GraalVM CE AOT native binary
./mvnw spotless:check                       # Verify Java formatting
./mvnw spring-boot:run                      # Run standalone (requires ORCHESTRATOR_SESSION_TOKEN)
```
