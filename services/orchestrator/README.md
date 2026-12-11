# Orchestrator Service (`services/orchestrator`)

Local Java 21+ / Spring Boot 4 orchestration backend.

## Responsibilities & Boundaries

- Owns workflow execution, agent reasoning (LangChain4j), strategy selection (`Headless` -> `Accessibility` -> `Visual`), task state, permission validation, retry/recovery/verification, and execution events.
- Packages:
  - `health/` & `security/` — Loopback health endpoint and `X-Session-Token` + origin validation (`LocalBoundaryFilter`).
  - `nativeclient/` — Authenticated HTTP/JSON (`X-Native-Token`) client and contract DTOs for `crates/native-interaction`.
  - `engine/` — `ExecutionStrategySelector`, `CapabilityPolicyValidator`, `ActionVerifier`, `ExecutionEventHub`, `DesktopExecutionEngine`, `EngineDiagnosticsService`, and thin `/api/v1/engine` controller.
- Does **not** call operating-system APIs directly; system operations pass through defined IPC/capability contracts to the Rust native layer.

## Commands

```bash
./mvnw test                 # Run unit and MockMvc tests
./mvnw package -DskipTests  # Build executable JAR
./mvnw spotless:check       # Verify Java formatting
./mvnw spring-boot:run      # Run standalone (requires ORCHESTRATOR_SESSION_TOKEN)
```
