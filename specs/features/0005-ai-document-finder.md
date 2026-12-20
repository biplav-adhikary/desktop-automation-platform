# Feature Specification: 0005 — AI-Powered Workflow (Document Finder) & LLM Foundation

**Status:** Foundation Implemented · Workflow Parked (Deferred)
**Milestone:** Milestone 5 (Shared LLM Gateway, OS Keychain Vault & `native.fs.extract_text@1` / OCR remain active; the `document-finder` workflow package itself is parked for a future expansion wave, with `InlineTextScrubber` Privacy Shield recommended upon revival)
**Related ADRs:** [ADR-0001](../../docs/decisions/0001-local-backend-lifecycle-and-ipc.md), [ADR-0002](../../docs/decisions/0002-desktop-execution-engine-and-native-ipc.md), [ADR-0003](../../docs/decisions/0003-workflow-package-format-and-sqlite-persistence.md), [ADR-0004](../../docs/decisions/0004-desktop-ui-design-system.md), [ADR-0005](../../docs/decisions/0005-llm-abstraction-and-os-credential-storage.md)

## 1. Objective

Deliver the platform's model-independent LLM foundation, OS-native Keychain credential storage, local document/screenshot text extraction, and first-class `StepType.LLM` execution runtime—validated end-to-end via the first AI-powered workflow: **Document Finder** (`workflows/document-finder/workflow.json`).

## 2. Scope

### In Scope
- **OS Credential Storage (`crates/native-interaction`):** `SecretStore` trait (`OsKeyringSecretStore` via `keyring` + `InMemorySecretStore` for tests) and internal authenticated native routes (`/native/v1/secrets/resolve`, `/native/v1/secrets/status`) excluded from the workflow capability catalog.
- **Local Document & Screenshot Extraction (`native.fs.extract_text@1`):** Scoped, bounded extraction for plain/structured text, PDF (`pdf-extract`), Office Open XML (`.docx`/`.xlsx`/`.pptx` via `zip`), and on-device macOS Vision OCR (`objc2-vision`) for `.png`/`.jpg`/`.jpeg`/`.webp`.
- **Model-Independent LLM Layer (`services/orchestrator/.../llm`):**
  - Flyway `V2__model_providers_schema.sql` (`model_provider_configs`, profile-scoped, single-active-provider partial unique index, opaque `secret_ref` only).
  - Domain contracts (`ModelGateway`, `ModelCatalog`, `ModelConfigService`, `ModelController`) with zero LangChain4j leakage outside `llm/adapter/`.
  - LangChain4j `1.24.1` adapters for **Google Gemini** (free-tier rate-limit aware), **OpenAI**, and **Ollama (local)**.
  - Connectivity test endpoint (`POST /api/v1/models/test`).
- **Runtime `StepType.LLM` Support:** Full execution of declarative `LLM` steps in `WorkflowRuntimeService`, enforcing active provider presence, cloud privacy consent (`privacyAcknowledgedAt`), structured JSON output validation, non-sensitive telemetry events, and `action_journal` recording.
- **Document Finder Workflow (`workflows/document-finder/workflow.json`):**
  - Local candidate preparation & token-budget packing (`compute.document_finder.prepare@1`).
  - Semantic ranking via `StepType.LLM` with untrusted-document framing.
  - Deterministic post-LLM citation verification (`compute.document_finder.verify@1`) filtering out hallucinated paths.
- **Tauri Host & Desktop UI (`apps/desktop`):**
  - Tauri `model_commands.rs` (Keychain writes + Spring Boot metadata relay) and safe `reveal_in_file_manager` / `open_file_in_default_app` commands (scope-checked, executable extensions blocked).
  - **Settings → AI Model Providers** workspace with provider selection, curated/custom models, Keychain key management, Cloud outbound privacy disclosure + consent checkbox, and live **Test Connection**.
  - Custom `DocumentFinderThumb`, `WorkflowConfigView` AI model/privacy status banner, and `DocumentResultsView` in `ActivityView`.

### Explicit Non-Goals
- Multi-model routing or per-step model switching (one active model per profile for MVP).
- Uploading raw image binaries to cloud vision endpoints (screenshots use on-device macOS Vision OCR).
- Rasterizing scanned image-only PDFs via OCR (standard PDF text layers are supported in Milestone 5).
- Mutating or organizing files in `Document Finder` (read-only; Hybrid organization is Milestone 6).

## 3. Security & Privacy Requirements

1. API keys must never be stored in SQLite, config files, logs, or browser/Zustand storage.
2. Secret resolution routes must require `X-Native-Token`, enforce the `llm.provider.*` key pattern, and never appear in `/native/v1/capabilities`.
3. Cloud providers require recorded `privacy_acknowledged_at` consent before any LLM step executes.
4. Extracted document contents are treated as untrusted data and wrapped in explicit delimiters; LLM responses are validated against JSON structure and every cited document ID is verified against real scanned paths.
5. `open_file_in_default_app` verifies the file resides within the execution's `scope.allowedPaths` and rejects executable/script extensions.

## 4. Acceptance Criteria

1. **Secure Provider Setup:** User can configure Google Gemini, OpenAI, or Ollama in Settings, consent to Cloud disclosure, save an API key to macOS Keychain, reload the app without losing configuration, and test connectivity.
2. **Fail-Closed Guards:** Running `Document Finder` without an active provider fails cleanly with `MODEL_NOT_CONFIGURED`; running against a Cloud provider without consent fails with `PRIVACY_CONSENT_REQUIRED`.
3. **Local Extraction & OCR:** `native.fs.extract_text@1` extracts text from plain text, HTML, PDF, DOCX, and macOS screenshot images within canonical scope and rejects path traversal.
4. **Verified Semantic Search:** `Document Finder` ranks relevant documents/screenshots from a natural-language query, drops any hallucinated citation IDs deterministically, and displays ranked matches with summaries, reasons, excerpts, and working **Open** / **Reveal in Finder** actions.
5. **Rate-Limit Resilience:** Free-tier Gemini HTTP 429 responses surface a clear `MODEL_RATE_LIMITED` message and recovery hint rather than a raw stack trace.
6. **Full Verification:** Rust (`fmt`, `clippy`, `test`), Java (`spotless:check`, `test`), and Frontend (`format:check`, `lint`, `build`, `test`) all pass.
