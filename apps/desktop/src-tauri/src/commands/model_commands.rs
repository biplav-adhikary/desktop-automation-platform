use std::sync::Arc;

use native_interaction::secrets::provider_secret_ref;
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
    pub activate: bool,
    pub privacy_acknowledged: bool,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct TestModelConnectionCommandPayload {
    pub provider_id: String,
    pub model_id: Option<String>,
    pub base_url: Option<String>,
}

fn sanitize_provider_id(raw: &str) -> Result<String, String> {
    let clean = raw.trim().to_ascii_lowercase();
    if clean.is_empty()
        || clean.len() > 32
        || !clean
            .bytes()
            .all(|b| b.is_ascii_lowercase() || b.is_ascii_digit() || b == b'-' || b == b'_')
    {
        return Err("Invalid provider identifier.".to_string());
    }
    Ok(clean)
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

/// Saves a provider configuration: writes any supplied API key directly into the OS keychain via
/// Rust (never forwarding the raw key in the HTTP body to Java) and persists non-secret metadata
/// in the local Spring Boot orchestrator.
#[tauri::command]
pub async fn save_model_config(
    state: State<'_, Arc<AppState>>,
    payload: SaveModelConfigCommandPayload,
) -> Result<Value, String> {
    let provider_id = sanitize_provider_id(&payload.provider_id)?;

    if let Some(raw_key) = payload.api_key.as_deref().map(str::trim) {
        if !raw_key.is_empty() {
            let secret_ref =
                provider_secret_ref(DEFAULT_PROFILE_ID, &provider_id).map_err(|e| e.message)?;
            let store = state.native_bridge.secret_store();
            let owned_key = raw_key.to_string();
            tokio::task::spawn_blocking(move || store.set_secret(&secret_ref, &owned_key))
                .await
                .map_err(|err| format!("Failed to access OS keychain worker: {err}"))?
                .map_err(|err| err.message)?;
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

/// Removes a provider's API key from the OS keychain and returns the refreshed non-secret config.
#[tauri::command]
pub async fn delete_model_key(
    state: State<'_, Arc<AppState>>,
    provider_id: String,
) -> Result<Value, String> {
    let clean_provider = sanitize_provider_id(&provider_id)?;
    let secret_ref =
        provider_secret_ref(DEFAULT_PROFILE_ID, &clean_provider).map_err(|e| e.message)?;
    let store = state.native_bridge.secret_store();

    tokio::task::spawn_blocking(move || store.delete_secret(&secret_ref))
        .await
        .map_err(|err| format!("Failed to access OS keychain worker: {err}"))?
        .map_err(|err| err.message)?;

    state
        .backend
        .relay_request(Method::GET, "/api/v1/models/config", None)
        .await
}

/// Removes both the provider's OS keychain secret (if present) and its SQLite metadata row.
#[tauri::command]
pub async fn delete_model_config(
    state: State<'_, Arc<AppState>>,
    provider_id: String,
) -> Result<Value, String> {
    let clean_provider = sanitize_provider_id(&provider_id)?;
    let secret_ref =
        provider_secret_ref(DEFAULT_PROFILE_ID, &clean_provider).map_err(|e| e.message)?;
    let store = state.native_bridge.secret_store();

    let _ = tokio::task::spawn_blocking(move || store.delete_secret(&secret_ref)).await;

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
    let provider_id = sanitize_provider_id(&payload.provider_id)?;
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
