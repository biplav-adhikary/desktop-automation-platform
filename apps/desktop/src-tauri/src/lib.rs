mod backend;

use std::sync::Arc;
use tauri::{Manager, RunEvent};

use crate::backend::{BackendManager, BackendStatusSnapshot};

#[tauri::command]
async fn get_backend_status(
    manager: tauri::State<'_, Arc<BackendManager>>,
) -> Result<BackendStatusSnapshot, String> {
    Ok(manager.snapshot().await)
}

#[tauri::command]
async fn check_backend_health(
    app: tauri::AppHandle,
    manager: tauri::State<'_, Arc<BackendManager>>,
) -> Result<BackendStatusSnapshot, String> {
    Ok(manager.check_health(&app).await)
}

#[tauri::command]
async fn restart_backend(
    app: tauri::AppHandle,
    manager: tauri::State<'_, Arc<BackendManager>>,
) -> Result<BackendStatusSnapshot, String> {
    manager.restart(&app).await
}

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    let manager = Arc::new(BackendManager::new());

    let app = tauri::Builder::default()
        .manage(Arc::clone(&manager))
        .invoke_handler(tauri::generate_handler![
            get_backend_status,
            check_backend_health,
            restart_backend
        ])
        .setup(|app| {
            let handle = app.handle().clone();
            let manager_state = Arc::clone(app.state::<Arc<BackendManager>>().inner());

            tauri::async_runtime::spawn(async move {
                manager_state.start_and_monitor(handle).await;
            });

            Ok(())
        })
        .build(tauri::generate_context!())
        .expect("error while building Tauri application");

    app.run(move |_app_handle, event| {
        if let RunEvent::Exit = event {
            tauri::async_runtime::block_on(manager.stop());
        }
    });
}
