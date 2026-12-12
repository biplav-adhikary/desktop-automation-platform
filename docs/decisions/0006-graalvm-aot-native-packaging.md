# ADR-0006: GraalVM AOT Native Packaging for the Orchestrator Service

- **Status:** Accepted
- **Date:** 2026-12-12
- **Related ADRs:** Updates [ADR-0001](./0001-local-backend-lifecycle-and-ipc.md) (§4 Java Runtime Deferral)

---

## Context

`services/orchestrator` is a local-first Java 21+ / Spring Boot `4.2.0` backend using Spring JDBC (`JdbcClient`), Flyway, `sqlite-jdbc`, and raw LangChain4j `1.24.1` provider modules. Shipping a standard executable JAR (`~40 MiB`) to desktop end users who do not have Java installed requires either:

1. Bundling a stripped `jlink` JRE (`~45–55 MiB` uncompressed), resulting in `~110–140 MiB` installed footprint, `~1.2–1.4s` cold start, and `~260 MiB` idle JVM RSS; or
2. Compiling the orchestrator ahead-of-time into a **platform-specific native executable** (matching how we already compile the Rust Tauri host per OS/architecture).

---

## Decisions

### 1. GraalVM Community Edition (CE) + Spring Boot 4 AOT (`native-maven-plugin`)
- Adopt **GraalVM Community Edition (CE)** (`GPL-2.0-only WITH Classpath-exception-2.0`, e.g., Homebrew `graalvm` keg-only formula on macOS) rather than Oracle GraalVM (GFTC license) to keep redistribution compatible with an open-source project.
- Configure `org.graalvm.buildtools:native-maven-plugin` in `services/orchestrator/pom.xml` (managed by `spring-boot-starter-parent:4.2.0`) targeting executable name `orchestrator`, with `--enable-native-access=ALL-UNNAMED` for SQLite JNI loading.
- Maintain explicit Spring AOT metadata in `com.desktopautomation.orchestrator.platform.aot.OrchestratorRuntimeHints` (`RuntimeHintsRegistrar`), registering:
  - All JSON-bound DTOs and records via `BindingReflectionHintsRegistrar` plus their array types (`type.arrayType()`) required by Jackson 3 collection serialization.
  - Private JSON envelopes (`NativeSecretResolver$SecretResolveEnvelope`, `NativeCapabilityClient$CapabilityCatalogEnvelope`).
  - Flyway SQL migration patterns (`db/migration/*.sql`) and SQLite JDBC driver classes (supplementing `sqlite-jdbc`'s built-in `META-INF/native-image/` metadata and the GraalVM Reachability Metadata Repository for LangChain4j).

### 2. Dual-Mode Development vs. Native Packaging
- **Day-to-day development stays on standard JVM** (`./mvnw test`, `./mvnw package`, `./mvnw spring-boot:run`) so inner-loop edit/test cycles remain under 5 seconds (GraalVM native compilation takes ~70–80s).
- **Native builds** are invoked explicitly via `pnpm build:orchestrator:native` (`./scripts/orchestrator.sh build-native` -> `./mvnw -Pnative native:compile -DskipTests`).

### 3. Native-Binary-First Tauri Sidecar Resolution with JVM Fallback
- Update `apps/desktop/src-tauri/src/features/backend/config.rs` and `service.rs` to resolve `OrchestratorLaunchTarget` in this order:
  1. `ORCHESTRATOR_BIN_PATH` (explicit native binary override).
  2. Unless `ORCHESTRATOR_PREFER_JVM=1` or `ORCHESTRATOR_JAR_PATH` is set: bundled Tauri resource `orchestrator` (`.exe` on Windows), then `services/orchestrator/target/orchestrator`.
  3. Existing JVM fallback (`java -jar orchestrator-*.jar`).
- All security boundaries remain unchanged (`127.0.0.1` loopback binding, env-injected `X-Session-Token` and `X-Native-Token`, never CLI arguments).

---

## Verified Benchmark Results (macOS arm64, 2026-12-12)

Measured apples-to-apples against a fresh SQLite DB (Flyway V1+V2), workflow indexing (3 packages), model catalog/config, and live LangChain4j Ollama + OpenAI wire calls (including `NativeSecretResolver`):

| Metric | Temurin 25 JVM + 40 MiB JAR | GraalVM CE 25 Native Binary | Delta |
| :--- | :--- | :--- | :--- |
| **Spring Boot Startup** | `1,185 ms` (`1,394 ms` to `/health`) | **`379 ms`** (`403 ms` to `/health`) | **~3.5× faster** |
| **Idle RSS** | `259.6 MiB` | **`89.6 MiB`** | **-65% RAM (-170 MiB)** |
| **Post-Request RSS** | `269.4 MiB` | **`97.4 MiB`** | **-64% RAM (-172 MiB)** |
| **Distributable Size** | `40 MiB` JAR + `~45–55 MiB` `jlink` JRE | **`85.0 MiB` raw / `33.3 MiB` gzipped** | **Zero JRE required** |

---

## Consequences & Milestone 7 Follow-Ups

- **Positive:** Dramatically lower desktop memory footprint (-170 MiB), sub-400ms startup, zero end-user Java prerequisite, and zero drift to REST contracts or workflow definitions.
- **Trade-offs:** Adding new Jackson-serialized DTOs or LLM provider adapters requires keeping `OrchestratorRuntimeHints` updated and validating with `-Pnative` in CI before release.
- **Deferred Optimizations (Milestone 7 — Packaging):**
  - ~350 ms of the 379 ms startup and ~10.5 MiB of the 13.1 MiB embedded resources come from `sqlite-jdbc` bundling multi-OS native binaries and unpacking `libsqlitejdbc.dylib` at runtime. Pre-exporting the target-arch `libsqlitejdbc.dylib` alongside the binary (`-Dorg.sqlite.lib.path`) and excluding foreign-OS binaries during release packaging can further shrink size and bring startup under ~60 ms.
