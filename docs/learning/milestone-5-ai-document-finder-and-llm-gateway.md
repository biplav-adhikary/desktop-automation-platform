# Milestone 5: AI Document Finder, Model-Independent LLM Gateway & On-Device OCR

## What We Built
Our first AI-powered workflow (`document-finder`) and the reusable, provider-independent LLM foundation for all future AI & hybrid workflows:
- Framework-neutral `ModelGateway` domain layer in Java, isolating LangChain4j `1.24.1` strictly inside `llm/adapter/`
- Support for Google Gemini (free-tier-friendly), OpenAI, and local Ollama
- Zero-plaintext API key storage in the OS Keychain via Rust `SecretStore` (`keyring`)
- Local document extraction (`.txt`, `.md`, `.pdf`, `.docx`, `.xlsx`, `.pptx`) + **on-device macOS Apple Vision OCR** (`objc2-vision`) inside Rust
- Settings-time outbound Cloud privacy disclosure & consent enforcement
- Deterministic citation verification to filter out hallucinated file paths

## Problems We Tackled & How We Solved Them

### 1. Integrating LangChain4j with Spring Boot 4 without framework lock-in
- **Problem:** `langchain4j-spring-boot-starter` lags behind Spring Boot 4 autoconfiguration and assumes static `application.yml` API keys (which can't be switched dynamically at runtime or loaded from OS Keychain). Also, Spring Boot 4 uses Jackson 3 (`tools.jackson.*`) while LangChain4j uses Jackson 2 (`com.fasterxml.jackson.*`).
- **Solution:** Imported the **raw LangChain4j provider modules** (`langchain4j-google-ai-gemini`, `langchain4j-open-ai`, `langchain4j-ollama`) via `langchain4j-bom` and confined every `dev.langchain4j.*` import to one adapter class (`LangChain4jModelGateway`). Jackson 2 and Jackson 3 coexist cleanly because they use different Java package namespaces.

### 2. Keeping API keys invisible to SQLite, React, logs, and LLM tool calls
- **Problem:** If secret resolution were exposed as a normal native capability, a workflow or prompt-injected LLM could attempt to call it.
- **Solution:**
  - Tauri commands write keys directly into Rust's `SecretStore` (macOS Keychain) and wipe them from React state immediately; SQLite only receives an opaque `secret_ref`.
  - Rust enforces a strict key regex allowlist (`^llm\.provider\.[a-z0-9_-]{1,32}\.[a-z0-9_-]{1,32}$`).
  - `/native/v1/secrets/resolve` is intentionally **excluded from `/native/v1/capabilities`** so no workflow or LLM can ever discover or invoke it.

### 3. Searching screenshots without uploading private images to the cloud
- **Problem:** Sending full screenshots to a cloud vision API is slow, hits free-tier rate limits fast, and exposes sensitive pixels.
- **Solution:** Wired **Apple Vision (`VNRecognizeTextRequest`)** directly inside Rust's `native.fs.extract_text@1` using `objc2-vision` (decoding PNG/JPEG/WEBP directly from `NSURL`). Only bounded, lexical-pre-scored text excerpts (~28K char prompt budget) wrapped in `<untrusted_document>` anti-prompt-injection tags reach the LLM.

### 4. Preventing LLM hallucinations in search results
- **Problem:** LLMs occasionally invent filenames or cite files that weren't in the folder.
- **Solution:** Added a deterministic final step (`compute.document_finder.verify@1`) that cross-checks every LLM-returned path against the real scanned file list, drops any unverified citations, and normalizes scores before returning results to the UI.

## Key Takeaways
- **Treat LLM output as untrusted data:** Wrap inputs in explicit untrusted delimiters and deterministically verify outputs before acting or displaying results.
- **Do cheap deterministic work locally first** (scanning, OCR, lexical pre-scoring, budgeting) so the LLM only sees high-signal text and stays well within free-tier rate limits.
