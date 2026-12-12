# ADR-0005: Model-Independent LLM Abstraction, OS Credential Storage, and Local Document Extraction

**Date:** 2026-12-11
**Status:** Accepted
**Milestone:** Milestone 5 (AI-Powered Workflow — Document Finder)

## Context

Milestone 5 introduces the platform's first AI-powered workflow (`document-finder`) and activates the reserved `StepType.LLM` execution primitive in `WorkflowRuntimeService`. This requires four architectural decisions that will also underpin Milestone 6 (`Smart Document Organizer`) and future AI/hybrid workflows:

1. How the Java orchestrator integrates with LangChain4j without coupling workflow manifests, runtime state, or core orchestration contracts to vendor or framework SDK types.
2. How user-supplied BYO API keys are stored, resolved, and protected so secrets never appear in SQLite, plaintext config files, logs, React persistence, or the workflow-callable capability catalog.
3. How outbound data disclosure and user consent work for cloud LLM providers versus local models.
4. How documents (text, PDF, Office Open XML) and screenshots (macOS OCR) are read and extracted while preserving Rust as the sole OS interaction layer.

## Decisions

### 1. Framework-Isolated `ModelGateway` with Raw LangChain4j Provider Modules

- Define pure domain contracts under `com.desktopautomation.orchestrator.llm` (`ModelGateway`, `ModelRequest`, `ModelResponse`, `ModelDescriptor`, `ProviderDescriptor`, `ModelCapability`, `ModelLocality`, `ModelTier`, `ModelGatewayException`, `SecretResolverPort`) with **zero `dev.langchain4j.*` imports**.
- Isolate LangChain4j (`1.24.1` via `langchain4j-bom`) strictly inside `com.desktopautomation.orchestrator.llm.adapter.LangChain4jModelGateway`.
- Use raw provider modules (`langchain4j-open-ai`, `langchain4j-google-ai-gemini`, `langchain4j-ollama`) instead of `langchain4j-spring-boot-starter`. This avoids Spring Boot 3 vs 4 autoconfiguration incompatibilities, supports runtime provider/model switching without restarting Spring Boot, and keeps Spring out of the LLM domain model.
- Maintain a curated static `ModelCatalog` prioritizing free-tier-friendly Google Gemini models (`gemini-2.5-flash`, `gemini-2.5-flash-lite`, `gemini-2.5-pro`), OpenAI (`gpt-4o-mini`, `gpt-4o`, `gpt-4.1-mini`), and local Ollama (`llama3.2`, `qwen2.5:7b`), while permitting any custom model ID override.
- Normalize provider errors into actionable codes (`MODEL_NOT_CONFIGURED`, `PRIVACY_CONSENT_REQUIRED`, `MODEL_AUTH_FAILED`, `MODEL_RATE_LIMITED`, `MODEL_UNAVAILABLE`, `MODEL_INVALID_OUTPUT`) with polite rate-limit recovery guidance for free-tier quotas.

### 2. OS-Native Keychain Credential Storage via Rust (Excluded from Capability Catalog)

- Add a platform-neutral `SecretStore` trait in `crates/native-interaction/src/secrets.rs` backed by `keyring` (macOS Keychain on macOS, ready for Windows Credential Manager and Linux Secret Service), plus `InMemorySecretStore` for automated tests.
- Enforce a strict key allowlist (`^llm\.provider\.[a-z0-9_-]{1,32}\.[a-z0-9_-]{1,32}$`) so the platform can never touch unrelated OS keychain entries.
- **Write path:** Tauri commands (`save_model_config`, `delete_model_key`) write/delete API keys directly into the in-process Rust `SecretStore` and forward only non-secret metadata (`providerId`, `modelId`, `baseUrl`, `secretRef`, `privacyAcknowledged`, `activate`) to Spring Boot `PUT /api/v1/models/config`. SQLite (`V2__model_providers_schema.sql`) never stores secret values.
- **Read path:** Expose dedicated internal routes on the Rust Axum loopback server (`POST /native/v1/secrets/resolve` and `POST /native/v1/secrets/status`) guarded by `X-Native-Token` and the key-prefix allowlist. These routes are **intentionally excluded from `/native/v1/capabilities`** so neither workflows nor LLM tool calls can ever read secrets.

### 3. Cloud Privacy Disclosure & Consent at Provider Configuration Time

- Configuring or activating any `CLOUD` provider (`openai`, `gemini`) requires explicit user acknowledgement of outbound data disclosure in **Settings → AI Model Providers** (recording `privacy_acknowledged_at` in SQLite).
- `WorkflowRuntimeService` enforces `privacyAcknowledgedAt != null` before invoking any `CLOUD` model (`PRIVACY_CONSENT_REQUIRED` fail-closed guard).
- Local providers (`ollama`) require no cloud consent and display a *"100% Local"* indicator.
- Workflow configuration displays an informative model & privacy status banner without adding repetitive per-run consent checkboxes.

### 4. Local Document Extraction & On-Device macOS Vision OCR in Rust

- Add `native.fs.extract_text@1` (`Headless`, `Read`, scoped to `scope.allowedPaths`) inside `crates/native-interaction`:
  - Plain/structured text (`.txt`, `.md`, `.csv`, `.json`, `.yaml`, `.xml`, `.html`, `.log`, `.rtf`).
  - Pure-Rust PDF text extraction (`pdf-extract`) with strict file-size and char caps.
  - Pure-Rust Office Open XML extraction (`zip` reading `.docx`, `.xlsx`, `.pptx` XML text nodes).
  - On-device macOS Apple Vision OCR (`objc2-vision` `VNRecognizeTextRequest`) for `.png`, `.jpg`, `.jpeg`, `.webp` screenshots/images so visual text is extracted locally without uploading raw images to cloud APIs.
- All extracted content passed to an LLM is wrapped in `<untrusted_document id="...">` envelopes with anti-prompt-injection instructions, and every LLM citation is deterministically verified against the real scanned file list (`compute.document_finder.verify@1`) before returning results.

## Consequences

- **Positive:** Clean separation of concerns across UI, Rust OS boundary, Java orchestration, and LangChain4j; zero plaintext API keys anywhere on disk; offline screenshot OCR on macOS; deterministic hallucination filtering; directly reusable by Milestone 6 (`Smart Document Organizer`).
- **Trade-offs:** Adding pure-Rust PDF/ZIP and `objc2-vision` increases Rust compile time modestly on first build; `pdf-extract` handles standard text-layer PDFs well while scanned image-only PDFs may yield empty text (documented as a known MVP limitation until PDF page rasterization + Vision OCR is added).
