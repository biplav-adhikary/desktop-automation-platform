use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::Arc;
use std::time::Duration;

use native_interaction::contract::ControlLockStatus;
use native_interaction::platform::{
    clear_screen_edge_flash_on_main_thread,
    open_permission_settings as open_os_permission_settings, play_capture_sound,
    show_screen_edge_flash_on_main_thread, update_screen_edge_flash_alpha_on_main_thread,
    PermissionSettingsKind,
};
use reqwest::Method;

use crate::state::AppState;

static FLASH_GENERATION: AtomicU64 = AtomicU64::new(1);

fn trigger_capture_feedback(app: &tauri::AppHandle) {
    play_capture_sound();

    let gen = FLASH_GENERATION.fetch_add(1, Ordering::Relaxed);
    let _ = app.run_on_main_thread(move || {
        show_screen_edge_flash_on_main_thread(gen);
    });

    let app_handle = app.clone();
    tauri::async_runtime::spawn(async move {
        for alpha in [0.80_f64, 0.65, 0.50, 0.36, 0.24, 0.14, 0.06] {
            tokio::time::sleep(Duration::from_millis(32)).await;
            let _ = app_handle.run_on_main_thread(move || {
                update_screen_edge_flash_alpha_on_main_thread(gen, alpha);
            });
        }
        tokio::time::sleep(Duration::from_millis(32)).await;
        let _ = app_handle.run_on_main_thread(move || {
            clear_screen_edge_flash_on_main_thread(gen);
        });
    });
}

fn validate_snapshot_id(raw: &str) -> Result<&str, String> {
    let trimmed = raw.trim();
    if trimmed.is_empty()
        || trimmed.contains('/')
        || trimmed.contains('\\')
        || trimmed.contains("..")
        || trimmed.contains('?')
        || trimmed.contains('#')
    {
        return Err("Invalid snapshotId segment.".to_string());
    }
    Ok(trimmed)
}

/// Fetches read-only desktop execution engine readiness (OS permissions, capabilities,
/// and control-lock state) via the Spring Boot orchestrator.
#[tauri::command]
pub async fn get_engine_status(
    state: tauri::State<'_, Arc<AppState>>,
) -> Result<serde_json::Value, String> {
    state.backend.fetch_engine_status().await
}

/// Lists live on-screen windows filtered for privacy (excludes self and password managers).
#[tauri::command]
pub async fn list_observable_windows(
    state: tauri::State<'_, Arc<AppState>>,
) -> Result<serde_json::Value, String> {
    state
        .backend
        .relay_request(Method::GET, "/api/v1/engine/windows", None)
        .await
}

/// Captures a bounded, privacy-scrubbed Accessibility snapshot of the focused or specified window.
#[tauri::command]
pub async fn capture_window_ax_snapshot(
    app: tauri::AppHandle,
    state: tauri::State<'_, Arc<AppState>>,
    window_id: Option<u32>,
    capture_focused: Option<bool>,
    delay_ms: Option<u32>,
    feedback_enabled: Option<bool>,
) -> Result<serde_json::Value, String> {
    let body = serde_json::json!({
        "windowId": window_id,
        "captureFocused": capture_focused.unwrap_or(window_id.is_none()),
        "delayMs": delay_ms.unwrap_or(0),
    });
    let result = state
        .backend
        .relay_request(Method::POST, "/api/v1/engine/windows/snapshot", Some(&body))
        .await?;
    if feedback_enabled.unwrap_or(true) {
        trigger_capture_feedback(&app);
    }
    Ok(result)
}

/// Removes a snapped window/tab AX snapshot from the orchestrator's ephemeral RAM store.
#[tauri::command]
pub async fn delete_window_snapshot(
    state: tauri::State<'_, Arc<AppState>>,
    snapshot_id: String,
) -> Result<(), String> {
    let clean_id = validate_snapshot_id(&snapshot_id)?;
    state
        .backend
        .relay_request(
            Method::DELETE,
            &format!("/api/v1/engine/windows/snapshot/{clean_id}"),
            None,
        )
        .await?;
    Ok(())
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
