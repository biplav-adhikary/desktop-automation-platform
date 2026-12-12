use std::sync::Arc;

use tauri::{AppHandle, Emitter};

use crate::features::diagnostics::models::{DiagnosticsStatus, DIAGNOSTICS_LOGGING_CHANGED_EVENT};
use crate::state::AppState;

/// Returns the current diagnostic logging setting and OS-standard log file locations.
#[tauri::command]
pub async fn get_diagnostics_status(
    state: tauri::State<'_, Arc<AppState>>,
) -> Result<DiagnosticsStatus, String> {
    Ok(state.diagnostics.status())
}

/// Toggles diagnostic logging (`WARN`/`ERROR` baseline vs. `INFO`/`DEBUG` collection),
/// persists the preference, syncs the native `Help` menu checkmark, and updates the
/// running Spring Boot orchestrator live without a restart.
#[tauri::command]
pub async fn set_diagnostic_logging(
    app: AppHandle,
    state: tauri::State<'_, Arc<AppState>>,
    enabled: bool,
) -> Result<DiagnosticsStatus, String> {
    let status = state.diagnostics.set_diagnostic_enabled(enabled)?;
    let _ = app.emit(DIAGNOSTICS_LOGGING_CHANGED_EVENT, &status);
    state.backend.sync_logging_level(enabled).await;
    Ok(status)
}

/// Opens the local logs directory (`~/Library/Logs/DesktopAutomationPlatform` on macOS)
/// in the system file manager.
#[tauri::command]
pub async fn open_logs_folder(state: tauri::State<'_, Arc<AppState>>) -> Result<(), String> {
    let diagnostics = Arc::clone(&state.diagnostics);
    tokio::task::spawn_blocking(move || diagnostics.open_logs_folder())
        .await
        .map_err(|err| format!("Failed to launch logs folder worker: {err}"))?
}
