use std::sync::Arc;

use crate::features::backend::models::BackendStatusSnapshot;
use crate::state::AppState;

/// Returns the cached lifecycle status of the managed Spring Boot orchestrator.
#[tauri::command]
pub async fn get_backend_status(
    state: tauri::State<'_, Arc<AppState>>,
) -> Result<BackendStatusSnapshot, String> {
    Ok(state.backend.snapshot().await)
}

/// Triggers an immediate health check against the orchestrator's `/api/v1/health` endpoint.
#[tauri::command]
pub async fn check_backend_health(
    app: tauri::AppHandle,
    state: tauri::State<'_, Arc<AppState>>,
) -> Result<BackendStatusSnapshot, String> {
    Ok(state.backend.check_health(&app).await)
}

/// Restarts the managed Spring Boot orchestrator process and resumes health monitoring.
#[tauri::command]
pub async fn restart_backend(
    app: tauri::AppHandle,
    state: tauri::State<'_, Arc<AppState>>,
) -> Result<BackendStatusSnapshot, String> {
    state.backend.restart(&app).await
}
