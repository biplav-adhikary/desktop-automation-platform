# Milestone 5.5: GraalVM AOT Native Compilation & Packaging Trade-Offs

## What We Built
Compiled `services/orchestrator` (Spring Boot `4.2.0` + SQLite + Flyway + LangChain4j `1.24.1`) into a **standalone platform-native executable** using open-source **GraalVM Community Edition (CE)** + Spring AOT, while keeping fast JVM builds for everyday development.

## Problems We Tackled & How We Solved Them

### 1. Diagnosing installer size before blindly rewriting the backend
- **Problem:** Seeing a 40 MiB Java JAR + JRE raised the question: *"Should we throw away Java or replace HTTP with JSON-RPC?"*
- **Solution:** Unpacked the actual JAR first (`unzip -l`) and discovered:
  - Spring Boot + Tomcat was only ~12 MiB; `sqlite-jdbc` alone was 12 MiB (because it bundles native binaries for Windows/Linux/macOS/ARM/x86) and bundling a JRE was the real size/RAM driver.
  - Choosing **GraalVM CE AOT** eliminated the JRE completely while keeping 100% of our Java code, LangChain4j ecosystem, and client-agnostic REST API intact.

### 2. Homebrew keg-only `GRAALVM_HOME` path mismatch
- **Problem:** Pointing `GRAALVM_HOME` at `/opt/homebrew/opt/graalvm` failed with a reachability-metadata schema error because that top-level Homebrew directory only contains wrapper symlinks, not `release` or `lib/svm/schemas`.
- **Solution:** Pointed `GRAALVM_HOME` to `/opt/homebrew/opt/graalvm/libexec/graalvm.jdk/Contents/Home` inside `scripts/orchestrator.sh`.

### 3. Catching closed-world reflection errors (`ModelDescriptor[]`)
- **Problem:** The native binary compiled and passed `/health` and `/workflows`, but returned HTTP 500 on `/api/v1/models/catalog` — and our `ApiExceptionHandler` didn't log unexpected exceptions, hiding the cause!
- **Solution:**
  - Added `log.error("Unhandled API exception", ex)` to `ApiExceptionHandler` (never swallow 500s!).
  - The stack trace immediately pinpointed `MissingReflectionRegistrationError` for `ModelDescriptor[]` (Jackson 3 instantiates `T[]` reflectively when serializing `List<T>`/`Set<T>`).
  - Switched `OrchestratorRuntimeHints` to Spring's `BindingReflectionHintsRegistrar` + registering `type.arrayType()` for every JSON-bound DTO. Rebuilt and verified Ollama + OpenAI wire calls in 2 ms!

### 4. Keeping daily development fast without risking stale native binaries
- **Problem:** GraalVM native builds take ~75 seconds (way too slow for edit-save-run dev loops), and if a stale `target/orchestrator` binary sits next to a freshly built JAR, Tauri could accidentally launch old code.
- **Solution:**
  - Made `pnpm dev` / `pnpm build` explicitly stay in **fast JVM mode** (`ORCHESTRATOR_PREFER_JVM=1`).
  - Added explicit `pnpm dev:native` / `pnpm build:native` commands for pre-release AOT testing.
  - Added a timestamp guard in Rust (`config.rs`) so dev mode automatically ignores a dev native binary if the JAR is newer.

## Verified Results (macOS arm64)
- **Startup:** `1,185 ms` (JVM) → **`379 ms`** (Native, ~3.5× faster — and ~350 ms of that is `sqlite-jdbc` unpacking `libsqlitejdbc.dylib`, which we can optimize to <60 ms in Milestone 7!)
- **Idle RAM:** `259.6 MiB` (JVM) → **`89.6 MiB`** (Native, **-65%**)
- **Size:** **`85.0 MiB` raw / `33.3 MiB` gzipped** (zero JRE required)

## Key Takeaways
- **Measure before re-architecting:** Unpacking actual artifacts showed AOT solved size/RAM with zero architectural drift.
- **Always black-box test the compiled native binary:** Passing JVM unit tests does not guarantee GraalVM reflection metadata is complete.
- **Keep daily dev fast (JVM) and optimize releases (GraalVM AOT):** You don't have to trade developer velocity for release performance.
