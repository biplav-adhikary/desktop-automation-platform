mod commands;
mod features;
mod state;
mod utils;

use std::sync::Arc;

use tauri::{Manager, RunEvent};

use crate::commands::backend_commands::{
    check_backend_health, get_backend_status, restart_backend,
};
use crate::commands::diagnostics_commands::{
    get_diagnostics_status, open_logs_folder, set_diagnostic_logging,
};
use crate::commands::engine_commands::{
    capture_window_ax_snapshot, delete_window_snapshot, get_engine_status, interrupt_control_lock,
    list_observable_windows, open_permission_settings,
};
use crate::commands::model_commands::{
    add_model_api_key, delete_model_api_key, delete_model_config, delete_model_key,
    get_credential_session_status, get_model_catalog, get_model_config, lock_credential_session,
    rename_model_api_key, save_model_config, set_default_model_api_key, test_model_connection,
    unlock_credential_session,
};
use crate::commands::window_commands::set_window_theme;
use crate::commands::workflow_commands::{
    cancel_execution, decide_approval, get_execution, get_execution_events, get_execution_journal,
    get_execution_plan, get_suggested_folders, get_workflow, list_executions, list_workflows,
    open_file_in_default_app, pause_execution, pick_directory, pick_file, refine_execution_plan,
    refine_execution_report, resume_execution, reveal_in_file_manager, start_execution,
    undo_execution,
};
#[cfg(target_os = "macos")]
use crate::features::diagnostics::menu::{build_app_menu, handle_menu_event};
use crate::state::AppState;

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    let app_state = Arc::new(AppState::new());
    let exit_state = Arc::clone(&app_state);

    let builder = tauri::Builder::default()
        .manage(Arc::clone(&app_state))
        .invoke_handler(tauri::generate_handler![
            get_backend_status,
            check_backend_health,
            restart_backend,
            get_diagnostics_status,
            set_diagnostic_logging,
            open_logs_folder,
            set_window_theme,
            get_engine_status,
            list_observable_windows,
            capture_window_ax_snapshot,
            delete_window_snapshot,
            interrupt_control_lock,
            open_permission_settings,
            list_workflows,
            get_workflow,
            start_execution,
            list_executions,
            get_execution,
            get_execution_plan,
            refine_execution_plan,
            refine_execution_report,
            decide_approval,
            pause_execution,
            resume_execution,
            cancel_execution,
            undo_execution,
            get_execution_events,
            get_execution_journal,
            get_suggested_folders,
            pick_directory,
            pick_file,
            reveal_in_file_manager,
            open_file_in_default_app,
            get_credential_session_status,
            unlock_credential_session,
            lock_credential_session,
            get_model_catalog,
            get_model_config,
            add_model_api_key,
            rename_model_api_key,
            set_default_model_api_key,
            delete_model_api_key,
            save_model_config,
            delete_model_key,
            delete_model_config,
            test_model_connection
        ]);

    #[cfg(target_os = "macos")]
    let builder = builder.on_menu_event(|app, event| {
        let state = Arc::clone(app.state::<Arc<AppState>>().inner());
        handle_menu_event(app, &state, event.id().as_ref());
    });

    let app = builder
        .setup(|app| {
            let handle = app.handle().clone();
            let startup_state = Arc::clone(app.state::<Arc<AppState>>().inner());

            // Attach the global menu bar on macOS only. On Windows, omit the classic Win32
            // menu strip inside the window so the native title bar stays modern and clean
            // (diagnostic log controls remain accessible in Settings and the Ctrl+K palette).
            #[cfg(target_os = "macos")]
            match build_app_menu(&handle, &startup_state.diagnostics) {
                Ok(menu) => {
                    if let Err(err) = app.set_menu(menu) {
                        startup_state.diagnostics.log_error(
                            "menu",
                            &format!("Failed to attach application menu: {err}"),
                        );
                    }
                }
                Err(err) => {
                    startup_state
                        .diagnostics
                        .log_error("menu", &format!("Failed to build application menu: {err}"));
                }
            }

            // Apply initial dark DWM titlebar styling on Windows before React hydrates so the
            // native frame and titlebar match Deskflow's dark surface on first paint.
            #[cfg(target_os = "windows")]
            if let Some(main_window) = app.get_webview_window("main") {
                if let Ok(hwnd) = main_window.hwnd() {
                    native_interaction::platform::apply_windows_titlebar_theme(
                        hwnd.0 as isize,
                        true,
                    );
                }
            }

            // Boot the local Rust native capability server first so its ephemeral loopback URL
            // and per-launch token can be injected into the Spring Boot orchestrator process.
            tauri::async_runtime::spawn(async move {
                match startup_state.native_bridge.start_server().await {
                    Ok(endpoint) => {
                        startup_state.backend.set_native_endpoint(endpoint).await;
                    }
                    Err(err) => {
                        startup_state.diagnostics.log_error(
                            "native_bridge",
                            &format!("Failed to start native capability server: {err}"),
                        );
                    }
                }

                Arc::clone(&startup_state.backend)
                    .start_and_monitor(handle)
                    .await;
            });

            Ok(())
        })
        .build(tauri::generate_context!())
        .expect("error while building Tauri application");

    app.run(move |_app_handle, event| {
        if let RunEvent::Exit = event {
            tauri::async_runtime::block_on(async {
                exit_state.backend.stop().await;
                exit_state.native_bridge.shutdown().await;
            });
        }
    });
}
