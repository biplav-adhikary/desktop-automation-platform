use std::sync::Arc;

use native_interaction::contract::ControlLockStatus;
use native_interaction::platform::{
    open_permission_settings as open_os_permission_settings, PermissionSettingsKind,
};

use crate::state::AppState;

/// Fetches read-only desktop execution engine readiness (OS permissions, capabilities,
/// and control-lock state) via the Spring Boot orchestrator.
#[tauri::command]
pub async fn get_engine_status(
    state: tauri::State<'_, Arc<AppState>>,
) -> Result<serde_json::Value, String> {
    state.backend.fetch_engine_status().await
}

/// Emergency user safety control: immediately interrupts any active exclusive desktop control lease.
#[tauri::command]
pub async fn interrupt_control_lock(
    state: tauri::State<'_, Arc<AppState>>,
) -> Result<ControlLockStatus, String> {
    Ok(state.native_bridge.interrupt_control_lock().await)
}

/// Opens the OS System Settings privacy pane for an allowlisted desktop permission
/// (`accessibility` or `screen_recording`). Tauri webviews block `x-apple.systempreferences:`
/// links directly, so Rust mediates this safely via the native platform adapter.
#[tauri::command]
pub async fn open_permission_settings(permission: PermissionSettingsKind) -> Result<(), String> {
    tokio::task::spawn_blocking(move || open_os_permission_settings(permission))
        .await
        .map_err(|err| format!("Failed to launch permission settings worker: {err}"))?
        .map_err(|err| err.message)
}
