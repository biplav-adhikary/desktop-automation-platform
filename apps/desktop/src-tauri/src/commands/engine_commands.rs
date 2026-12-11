use std::sync::Arc;

use native_interaction::contract::ControlLockStatus;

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
