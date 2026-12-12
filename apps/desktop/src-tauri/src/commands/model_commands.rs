use std::sync::Arc;

use native_interaction::secrets::{
    compute_key_hint, generate_key_id, named_key_secret_ref, provider_secret_ref,
    CredentialSessionStatus, SecretStore,
};
use reqwest::Method;
use serde::Deserialize;
use serde_json::{json, Value};
use tauri::State;

use crate::state::AppState;

const DEFAULT_PROFILE_ID: &str = "default";

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SaveModelConfigCommandPayload {
    pub provider_id: String,
    pub model_id: String,
    pub base_url: Option<String>,
    pub api_key: Option<String>,
    pub key_label: Option<String>,
    pub activate: bool,
    pub privacy_acknowledged: bool,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct AddModelApiKeyCommandPayload {
    pub provider_id: String,
    pub label: String,
    pub api_key: String,
    #[serde(default = "default_true")]
    pub make_default: bool,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct RenameModelApiKeyCommandPayload {
    pub key_id: String,
    pub label: String,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct UnlockCredentialSessionPayload {
    pub reason: Option<String>,
    pub secret_ref: Option<String>,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct TestModelConnectionCommandPayload {
    pub provider_id: String,
    pub model_id: Option<String>,
    pub base_url: Option<String>,
}

fn default_true() -> bool {
    true
}

fn sanitize_identifier(raw: &str, max_len: usize, field_name: &str) -> Result<String, String> {
    let clean = raw.trim().to_ascii_lowercase();
    if clean.is_empty()
        || clean.len() > max_len
        || !clean
            .bytes()
            .all(|b| b.is_ascii_lowercase() || b.is_ascii_digit() || b == b'-' || b == b'_')
    {
        return Err(format!("Invalid {field_name}."));
    }
    Ok(clean)
}

fn sanitize_label(raw: &str) -> Result<String, String> {
    let trimmed = raw.trim();
    if trimmed.is_empty() || trimmed.len() > 64 {
        return Err("API key name must be between 1 and 64 characters.".to_string());
    }
    Ok(trimmed.to_string())
}

/// Returns current biometric hardware capability and in-memory session cache status.
/// Never reads OS Keychain or triggers any OS prompt.
#[tauri::command]
pub async fn get_credential_session_status(
    state: State<'_, Arc<AppState>>,
) -> Result<CredentialSessionStatus, String> {
    let vault = state.native_bridge.credential_vault();
    tokio::task::spawn_blocking(move || vault.session_status())
        .await
        .map_err(|err| format!("Failed to inspect credential session status: {err}"))
}

/// Lazily unlocks the in-memory credential session via OS biometrics (macOS Touch ID / Watch /
/// password fallback) and optionally preloads the active key into Rust `Zeroizing` memory.
#[tauri::command]
pub async fn unlock_credential_session(
    state: State<'_, Arc<AppState>>,
    payload: Option<UnlockCredentialSessionPayload>,
) -> Result<CredentialSessionStatus, String> {
    let vault = state.native_bridge.credential_vault();
    let reason = payload
        .as_ref()
        .and_then(|p| p.reason.clone())
        .filter(|s| !s.trim().is_empty())
        .unwrap_or_else(|| {
            "Unlock your saved AI API keys for Desktop Automation Platform".to_string()
        });
    let preload_refs: Vec<String> = payload
        .and_then(|p| p.secret_ref)
        .filter(|s| !s.trim().is_empty())
        .into_iter()
        .collect();

    tokio::task::spawn_blocking(move || vault.unlock_session(&reason, &preload_refs))
        .await
        .map_err(|err| format!("Failed to run biometric unlock worker: {err}"))?
        .map_err(|err| err.message)
}

/// Immediately clears and zeroizes all cached credentials in Rust memory and locks the session.
#[tauri::command]
pub async fn lock_credential_session(
    state: State<'_, Arc<AppState>>,
) -> Result<CredentialSessionStatus, String> {
    let vault = state.native_bridge.credential_vault();
    tokio::task::spawn_blocking(move || vault.lock_session())
        .await
        .map_err(|err| format!("Failed to lock credential session: {err}"))
}

#[tauri::command]
pub async fn get_model_catalog(state: State<'_, Arc<AppState>>) -> Result<Value, String> {
    state
        .backend
        .relay_request(Method::GET, "/api/v1/models/catalog", None)
        .await
}

#[tauri::command]
pub async fn get_model_config(state: State<'_, Arc<AppState>>) -> Result<Value, String> {
    state
        .backend
        .relay_request(Method::GET, "/api/v1/models/config", None)
        .await
}

/// Adds a user-named API key: writes the raw secret directly into the OS Keychain via Rust
/// (never forwarding secret bytes to Java) and persists non-secret metadata in SQLite.
#[tauri::command]
pub async fn add_model_api_key(
    state: State<'_, Arc<AppState>>,
    payload: AddModelApiKeyCommandPayload,
) -> Result<Value, String> {
    let provider_id = sanitize_identifier(&payload.provider_id, 32, "provider identifier")?;
    let label = sanitize_label(&payload.label)?;
    let raw_key = payload.api_key.trim();
    if raw_key.is_empty() {
        return Err("API key must not be empty.".to_string());
    }

    let key_id = generate_key_id().map_err(|e| e.message)?;
    let secret_ref = named_key_secret_ref(DEFAULT_PROFILE_ID, &key_id).map_err(|e| e.message)?;
    let key_hint = compute_key_hint(raw_key);

    let vault = state.native_bridge.credential_vault();
    let owned_ref = secret_ref.clone();
    let owned_key = raw_key.to_string();
    tokio::task::spawn_blocking(move || vault.set_secret(&owned_ref, &owned_key))
        .await
        .map_err(|err| format!("Failed to access OS keychain worker: {err}"))?
        .map_err(|err| err.message)?;

    let body = json!({
        "id": key_id,
        "providerId": provider_id,
        "label": label,
        "secretRef": secret_ref,
        "keyHint": key_hint,
        "makeDefault": payload.make_default,
    });

    match state
        .backend
        .relay_request(Method::POST, "/api/v1/models/keys", Some(&body))
        .await
    {
        Ok(value) => Ok(value),
        Err(err) => {
            // Roll back the newly written Keychain item if SQLite registration fails.
            let rollback_vault = state.native_bridge.credential_vault();
            let rollback_ref = secret_ref;
            let _ =
                tokio::task::spawn_blocking(move || rollback_vault.delete_secret(&rollback_ref))
                    .await;
            Err(err)
        }
    }
}

/// Renames a saved API key's display label (pure SQLite metadata update; zero Keychain access).
#[tauri::command]
pub async fn rename_model_api_key(
    state: State<'_, Arc<AppState>>,
    payload: RenameModelApiKeyCommandPayload,
) -> Result<Value, String> {
    let key_id = sanitize_identifier(&payload.key_id, 48, "API key identifier")?;
    let label = sanitize_label(&payload.label)?;
    let body = json!({ "label": label });
    state
        .backend
        .relay_request(
            Method::PATCH,
            &format!("/api/v1/models/keys/{key_id}"),
            Some(&body),
        )
        .await
}

/// Persists a named API key as the default key for its provider (pure SQLite metadata update).
#[tauri::command]
pub async fn set_default_model_api_key(
    state: State<'_, Arc<AppState>>,
    key_id: String,
) -> Result<Value, String> {
    let clean_id = sanitize_identifier(&key_id, 48, "API key identifier")?;
    state
        .backend
        .relay_request(
            Method::POST,
            &format!("/api/v1/models/keys/{clean_id}/default"),
            None,
        )
        .await
}

/// Deletes a named API key from SQLite and OS Keychain, immediately purging and re-locking
/// the in-memory credential session cache.
#[tauri::command]
pub async fn delete_model_api_key(
    state: State<'_, Arc<AppState>>,
    key_id: String,
) -> Result<Value, String> {
    let clean_id = sanitize_identifier(&key_id, 48, "API key identifier")?;
    let response = state
        .backend
        .relay_request(
            Method::DELETE,
            &format!("/api/v1/models/keys/{clean_id}"),
            None,
        )
        .await?;

    if let Some(secret_ref) = response.get("deletedSecretRef").and_then(Value::as_str) {
        let vault = state.native_bridge.credential_vault();
        let owned_ref = secret_ref.to_string();
        tokio::task::spawn_blocking(move || vault.delete_secret(&owned_ref))
            .await
            .map_err(|err| format!("Failed to access OS keychain worker: {err}"))?
            .map_err(|err| err.message)?;
    } else {
        // Ensure session cache is still locked defensively even if no secret ref was returned.
        let vault = state.native_bridge.credential_vault();
        let _ = tokio::task::spawn_blocking(move || vault.lock_session()).await;
    }

    Ok(response.get("config").cloned().unwrap_or(response))
}

/// Saves a provider configuration: optionally creates a named API key directly in OS Keychain
/// (never forwarding raw key bytes to Java) and persists non-secret model metadata in SQLite.
#[tauri::command]
pub async fn save_model_config(
    state: State<'_, Arc<AppState>>,
    payload: SaveModelConfigCommandPayload,
) -> Result<Value, String> {
    let provider_id = sanitize_identifier(&payload.provider_id, 32, "provider identifier")?;

    if let Some(raw_key) = payload.api_key.as_deref().map(str::trim) {
        if !raw_key.is_empty() {
            let label = payload
                .key_label
                .as_deref()
                .map(str::trim)
                .filter(|s| !s.is_empty())
                .map(sanitize_label)
                .transpose()?
                .unwrap_or_else(|| format!("Default {} Key", capitalize_provider(&provider_id)));

            let key_id = generate_key_id().map_err(|e| e.message)?;
            let secret_ref =
                named_key_secret_ref(DEFAULT_PROFILE_ID, &key_id).map_err(|e| e.message)?;
            let key_hint = compute_key_hint(raw_key);

            let vault = state.native_bridge.credential_vault();
            let owned_ref = secret_ref.clone();
            let owned_key = raw_key.to_string();
            tokio::task::spawn_blocking(move || vault.set_secret(&owned_ref, &owned_key))
                .await
                .map_err(|err| format!("Failed to access OS keychain worker: {err}"))?
                .map_err(|err| err.message)?;

            let register_body = json!({
                "id": key_id,
                "providerId": provider_id,
                "label": label,
                "secretRef": secret_ref,
                "keyHint": key_hint,
                "makeDefault": true,
            });
            state
                .backend
                .relay_request(Method::POST, "/api/v1/models/keys", Some(&register_body))
                .await?;
        }
    }

    let metadata_body = json!({
        "providerId": provider_id,
        "modelId": payload.model_id,
        "baseUrl": payload.base_url,
        "activate": payload.activate,
        "privacyAcknowledged": payload.privacy_acknowledged,
    });

    state
        .backend
        .relay_request(Method::PUT, "/api/v1/models/config", Some(&metadata_body))
        .await
}

/// Legacy compatibility command: removes a provider's legacy Keychain entry (if any) and locks cache.
#[tauri::command]
pub async fn delete_model_key(
    state: State<'_, Arc<AppState>>,
    provider_id: String,
) -> Result<Value, String> {
    let clean_provider = sanitize_identifier(&provider_id, 32, "provider identifier")?;
    let secret_ref =
        provider_secret_ref(DEFAULT_PROFILE_ID, &clean_provider).map_err(|e| e.message)?;
    let vault = state.native_bridge.credential_vault();

    tokio::task::spawn_blocking(move || vault.delete_secret(&secret_ref))
        .await
        .map_err(|err| format!("Failed to access OS keychain worker: {err}"))?
        .map_err(|err| err.message)?;

    state
        .backend
        .relay_request(Method::GET, "/api/v1/models/config", None)
        .await
}

/// Removes both the provider's legacy Keychain secret (if present) and its SQLite config row.
#[tauri::command]
pub async fn delete_model_config(
    state: State<'_, Arc<AppState>>,
    provider_id: String,
) -> Result<Value, String> {
    let clean_provider = sanitize_identifier(&provider_id, 32, "provider identifier")?;
    let secret_ref =
        provider_secret_ref(DEFAULT_PROFILE_ID, &clean_provider).map_err(|e| e.message)?;
    let vault = state.native_bridge.credential_vault();

    let _ = tokio::task::spawn_blocking(move || vault.delete_secret(&secret_ref)).await;

    state
        .backend
        .relay_request(
            Method::DELETE,
            &format!("/api/v1/models/config/{clean_provider}"),
            None,
        )
        .await
}

#[tauri::command]
pub async fn test_model_connection(
    state: State<'_, Arc<AppState>>,
    payload: TestModelConnectionCommandPayload,
) -> Result<Value, String> {
    let provider_id = sanitize_identifier(&payload.provider_id, 32, "provider identifier")?;
    let body = json!({
        "providerId": provider_id,
        "modelId": payload.model_id,
        "baseUrl": payload.base_url,
    });
    state
        .backend
        .relay_request(Method::POST, "/api/v1/models/test", Some(&body))
        .await
}

fn capitalize_provider(provider_id: &str) -> String {
    let mut chars = provider_id.chars();
    match chars.next() {
        Some(first) => first.to_ascii_uppercase().to_string() + chars.as_str(),
        None => "Provider".to_string(),
    }
}
