# Feature Spec 0008: Biometric Credential Vault, Lazy Session Unlock, and Named API Keys

**Status:** Implemented  
**Milestone:** Milestone 6.5 (Credential Security & UX Hardening)  
**Related ADRs:** [ADR-0001](../../docs/decisions/0001-local-backend-lifecycle-and-ipc.md), [ADR-0002](../../docs/decisions/0002-desktop-execution-engine-and-native-ipc.md), [ADR-0004](../../docs/decisions/0004-desktop-ui-design-system.md), [ADR-0005](../../docs/decisions/0005-llm-abstraction-and-os-credential-storage.md), [ADR-0006](../../docs/decisions/0006-graalvm-aot-native-packaging.md)

---

## 1. Objective & Problem Statement

In Milestone 5, provider API keys were stored via `keyring`'s legacy macOS Login Keychain API (`SecKeychainFindGenericPassword`) under a single unnamed account per provider (`llm.provider.default.<providerId>`), and `GET /api/v1/models/config` checked key presence on boot by calling `has_secret()` -> `get_password()`.

This caused four UX and architectural defects:
1. **Boot-time Keychain password prompt (twice):** Reading `has_secret()` requested secret bytes during app startup (`App.tsx` + backend-healthy invalidation), triggering macOS Keychain ACL prompts before the user ran any AI workflow.
2. **Legacy password-only dialog (no Touch ID):** Legacy `SecKeychain*` APIs never offer Touch ID, and unsigned/ad-hoc debug binaries invalidate "Always Allow" grants after Rust rebuilds.
3. **Single unnamed key per provider:** Users could not store multiple named keys (e.g., `"Personal Gemini Free"`, `"Work Billing Key"`) or switch defaults persistently.
4. **Prop-drilled model config state:** `App.tsx` passed 14 model props down through `SettingsView` and `WorkflowConfigView`, without a unified React provider to coordinate lazy biometric unlock on workflow launch.

This specification replaces that flow with:
- **Zero boot-time Keychain reads** (non-secret key metadata lives in SQLite).
- **Modern macOS `Security.framework` (`SecItem*` with `kSecUseDataProtectionKeychain`) + `LocalAuthentication` (`LAContext`) Touch ID** authorization.
- **Lazy session unlock on AI/Hybrid workflow launch** (or explicit Test Connection), cached in `Zeroizing` Rust memory until app exit, manual lock, or key deletion.
- **Multiple user-named API keys per provider** with persistent default selection in SQLite.
- **Dedicated `ModelConfigProvider` React context** coordinating model config, named keys, and lazy biometric pre-flight unlock.

---

## 2. Scope & Non-Goals

### In Scope
- Modern macOS `SecItemAdd` / `SecItemCopyMatching` / `SecItemUpdate` / `SecItemDelete` wrapper targeting `com.desktopautomation.desktop` (with `kSecUseDataProtectionKeychain = true` when entitled, graceful modern `SecItem*` fallback in unsigned `cargo tauri dev`, and backward-compatible read/delete fallback for legacy `com.desktopautomation.platform` entries).
- Modern macOS `LocalAuthentication` (`LAContext` with `LAPolicyDeviceOwnerAuthentication`) providing Touch ID / Apple Watch + automatic macOS password fallback.
- Rust `SessionCachedSecretStore` using `zeroize::Zeroizing` in-memory session cache:
  - Starts **locked** on app boot (zero Keychain reads).
  - Unlocks lazily once per session via Touch ID when launching an AI/Hybrid cloud workflow or testing a connection.
  - Stays cached for the app session until the app closes, user clicks **Lock Now**, or **any API key is deleted** (deletion immediately purges and re-locks the session cache).
- Flyway migration `V3__model_api_keys_schema.sql` (`model_api_keys` table with unique partial index guaranteeing at most one default key per `(profile_id, provider_id)` and automatic migration of existing `model_provider_configs.secret_ref` rows).
- REST endpoints (`POST /api/v1/models/keys`, `PATCH /api/v1/models/keys/{keyId}`, `POST /api/v1/models/keys/{keyId}/default`, `DELETE /api/v1/models/keys/{keyId}`) and Tauri IPC commands (`get_credential_session_status`, `unlock_credential_session`, `lock_credential_session`, `add_model_api_key`, `rename_model_api_key`, `set_default_model_api_key`, `delete_model_api_key`).
- React `ModelConfigProvider` + `useModelConfig()` hook, upgraded `ModelProviderSection` named-key manager, and lazy Touch ID pre-flight inside `WorkflowConfigView`.

### Non-Goals
- Storing plaintext or encrypted API keys in `localStorage`, Zustand, SQLite, or logs (strictly prohibited by `AGENTS.md` §4 #16 & ADR-0005).
- Windows Hello / Linux polkit biometric adapters (isolated behind `BiometricAuthenticator` trait for future cross-platform implementation).
- Automatic Apple Developer ID code-signing inside CI (covered by Milestone 7 release packaging).

---

## 3. Architecture & Boundaries

| Layer | Responsibility | Key Files |
| --- | --- | --- |
| **Rust Native (`crates/native-interaction`)** | Sole OS Keychain & `LocalAuthentication` boundary; `Zeroizing` in-memory session cache; strict `secret_ref` allowlist (`llm.key.<profile>.<keyId>` + legacy `llm.provider.<profile>.<provider>`). | `platform/macos/biometrics.rs`, `platform/macos/keychain.rs`, `secrets.rs`, `server.rs` |
| **Tauri Host (`apps/desktop/src-tauri`)** | Owns the single shared `SessionCachedSecretStore` across Tauri commands and the internal loopback Axum server; writes raw keys directly to Rust Keychain without ever sending secret values to Java. | `features/native_bridge/service.rs`, `commands/model_commands.rs`, `lib.rs` |
| **Java Orchestrator (`services/orchestrator`)** | Client-agnostic SQLite source of truth for named key metadata (`id`, `label`, `provider_id`, `secret_ref`, `key_hint`, `is_default`); zero Keychain calls during `GET /api/v1/models/config`; resolves default `secret_ref` only when `ModelGateway` executes an LLM request or connection test. | `V3__model_api_keys_schema.sql`, `llm/persistence/ModelApiKey*.java`, `llm/domain/ModelConfigService.java`, `llm/api/ModelController.java`, `llm/adapter/LangChain4jModelGateway.java` |
| **Desktop UI (`apps/desktop/src`)** | `ModelConfigProvider` owns catalog, config, named keys, and session lock status; eliminates prop drilling; triggers lazy Touch ID unlock on AI/Hybrid cloud workflow submission and Test Connection. | `features/models/ModelConfigProvider.tsx`, `features/settings/ModelProviderSection.tsx`, `features/workflows/WorkflowConfigView.tsx`, `api/modelClient.ts`, `hooks/queries/useModelQueries.ts` |

---

## 4. Security Invariants

1. **Zero secrets in SQLite, `localStorage`, Zustand, React state, or logs:** SQLite stores only `label`, `key_hint` (masked preview such as `AIza…9x2Q`), `is_default`, and opaque `secret_ref`. React immediately clears the draft input after saving.
2. **Zero boot-time Keychain access:** `GET /api/v1/models/config` and `get_credential_session_status` never read Keychain secret payloads. On macOS, `has_secret` checks item attributes only (`kSecReturnAttributes = true`, `kSecReturnData` omitted).
3. **Memory hygiene:** Cached secrets in Rust use `zeroize::Zeroizing<String>` and are wiped immediately on `lock_session()`, `delete_secret()`, or process exit.
4. **Strict namespace allowlist:** Rust rejects any `secret_ref` not matching `llm.key.<profile>.<keyId>` or legacy `llm.provider.<profile>.<provider>`.
5. **Fail-closed on cancellation:** If the user cancels Touch ID, Rust returns `PermissionDenied` (`CREDENTIAL_AUTH_CANCELLED`), the session remains locked, and the workflow does not start.
6. **Defense-in-depth on loopback:** Even if an external client invokes the orchestrator directly without calling the Tauri unlock command first, `SessionCachedSecretStore::get_secret` lazily triggers biometric unlock on the server side before returning a secret.

---

## 5. Data & API Contracts

### SQLite Table (`model_api_keys`)
- `id TEXT PRIMARY KEY` (e.g., `key_<12hex>` or `legacy_<providerId>`)
- `profile_id TEXT NOT NULL DEFAULT 'default'`
- `provider_id TEXT NOT NULL`
- `label TEXT NOT NULL` (1–64 chars)
- `secret_ref TEXT NOT NULL`
- `key_hint TEXT NOT NULL DEFAULT ''`
- `is_default INTEGER NOT NULL DEFAULT 0` (partial unique index on `(profile_id, provider_id) WHERE is_default = 1`)
- `created_at TEXT NOT NULL`, `updated_at TEXT NOT NULL`

### REST Endpoints (`/api/v1/models`)
- `GET /api/v1/models/config` → returns `ModelConfigResponse` with `active` and `configuredProviders[]` (each enriched with `defaultKeyId`, `defaultKeyLabel`, `activeSecretRef`, and `apiKeys[]`) + top-level `apiKeys[]` across all providers so keys added before selecting a model are always visible.
- `POST /api/v1/models/keys` → registers non-secret key metadata (`id`, `providerId`, `label`, `secretRef`, `keyHint`, `makeDefault`) and returns refreshed `ModelConfigResponse`.
- `PATCH /api/v1/models/keys/{keyId}` → renames key label (`label`) and returns refreshed `ModelConfigResponse`.
- `POST /api/v1/models/keys/{keyId}/default` → sets key as default for its provider and returns refreshed `ModelConfigResponse`.
- `DELETE /api/v1/models/keys/{keyId}` → deletes metadata, promotes next remaining key if needed, and returns `{ deletedKeyId, deletedSecretRef, config }`.

### Tauri Commands
- `get_credential_session_status() -> CredentialSessionStatus`
- `unlock_credential_session({ reason, secretRef? }) -> CredentialSessionStatus`
- `lock_credential_session() -> CredentialSessionStatus`
- `add_model_api_key({ providerId, label, apiKey, makeDefault }) -> ModelConfigResponse`
- `rename_model_api_key({ keyId, label }) -> ModelConfigResponse`
- `set_default_model_api_key({ keyId }) -> ModelConfigResponse`
- `delete_model_api_key({ keyId }) -> ModelConfigResponse`

---

## 6. Acceptance Criteria

1. Launching the app (`pnpm dev`) triggers **zero** macOS Keychain or Touch ID prompts.
2. Opening Settings, switching providers, renaming keys, and switching the default API key trigger **zero** Keychain or Touch ID prompts.
3. Launching a **Deterministic** workflow or **Local Ollama** workflow triggers **zero** Touch ID prompts.
4. Launching an **AI-powered** or **Hybrid** workflow with a cloud provider triggers **one** native macOS Touch ID (`LAContext`) prompt if the session is locked; canceling Touch ID aborts launch cleanly without error spam.
5. Once unlocked, subsequent turns (including AI Folder Organizer conversational Plan Refinement) and subsequent AI workflow runs reuse the `Zeroizing` Rust session cache with **zero** additional prompts.
6. Clicking **Lock Now**, deleting any API key, or closing the app immediately clears the session cache so the next AI workflow requires a fresh Touch ID unlock.
7. Users can store multiple named API keys per provider, rename them, choose a default key, delete them, and see the default selection persist across restarts without storing any secret in `localStorage` or SQLite.
8. All Rust, Java (including `spring-boot:process-aot` and `OrchestratorRuntimeHintsTest`), and TypeScript/Vitest checks pass cleanly.
