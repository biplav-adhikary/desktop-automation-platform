use std::sync::Arc;

use tauri::menu::{CheckMenuItemBuilder, Menu, MenuBuilder, MenuItemBuilder, SubmenuBuilder};
use tauri::{AppHandle, Emitter, Wry};

use crate::features::diagnostics::models::DIAGNOSTICS_LOGGING_CHANGED_EVENT;
use crate::features::diagnostics::service::DiagnosticsService;
use crate::state::AppState;

pub const MENU_ID_TOGGLE_DIAGNOSTIC_LOGS: &str = "toggle_diagnostic_logs";
pub const MENU_ID_OPEN_LOGS_FOLDER: &str = "open_logs_folder";

/// Builds the native desktop menu bar with standard platform submenus and a `Help` menu
/// exposing diagnostic log controls (`Collect Diagnostic Logs (Info & Debug)` + `Open Logs Folder`).
pub fn build_app_menu(
    app: &AppHandle,
    diagnostics: &DiagnosticsService,
) -> tauri::Result<Menu<Wry>> {
    let toggle_logs_item = CheckMenuItemBuilder::with_id(
        MENU_ID_TOGGLE_DIAGNOSTIC_LOGS,
        "Collect Diagnostic Logs (Info & Debug)",
    )
    .checked(diagnostics.is_diagnostic_enabled())
    .build(app)?;

    let open_logs_item =
        MenuItemBuilder::with_id(MENU_ID_OPEN_LOGS_FOLDER, "Open Logs Folder").build(app)?;

    diagnostics.register_menu_check_item(toggle_logs_item.clone());

    let edit_menu = SubmenuBuilder::new(app, "Edit")
        .undo()
        .redo()
        .separator()
        .cut()
        .copy()
        .paste()
        .select_all()
        .build()?;

    let window_menu = SubmenuBuilder::new(app, "Window")
        .minimize()
        .maximize()
        .separator()
        .close_window()
        .build()?;

    let help_menu = SubmenuBuilder::new(app, "Help")
        .item(&toggle_logs_item)
        .item(&open_logs_item)
        .build()?;

    let builder = MenuBuilder::new(app);

    #[cfg(target_os = "macos")]
    let builder = {
        let app_menu = SubmenuBuilder::new(app, "Desktop Automation Platform")
            .about(None)
            .separator()
            .services()
            .separator()
            .hide()
            .hide_others()
            .show_all()
            .separator()
            .quit()
            .build()?;
        builder.item(&app_menu)
    };

    #[cfg(not(target_os = "macos"))]
    let builder = {
        let file_menu = SubmenuBuilder::new(app, "File").quit().build()?;
        builder.item(&file_menu)
    };

    builder
        .item(&edit_menu)
        .item(&window_menu)
        .item(&help_menu)
        .build()
}

/// Dispatches custom menu actions triggered from the native macOS/desktop `Help` menu.
pub fn handle_menu_event(app: &AppHandle, state: &Arc<AppState>, menu_id: &str) {
    match menu_id {
        MENU_ID_TOGGLE_DIAGNOSTIC_LOGS => {
            let next_enabled = !state.diagnostics.is_diagnostic_enabled();
            match state.diagnostics.set_diagnostic_enabled(next_enabled) {
                Ok(status) => {
                    let _ = app.emit(DIAGNOSTICS_LOGGING_CHANGED_EVENT, &status);
                    let backend = Arc::clone(&state.backend);
                    tauri::async_runtime::spawn(async move {
                        backend.sync_logging_level(next_enabled).await;
                    });
                }
                Err(err) => {
                    state.diagnostics.log_error(
                        "menu",
                        &format!("Failed to toggle diagnostic logging: {err}"),
                    );
                }
            }
        }
        MENU_ID_OPEN_LOGS_FOLDER => {
            if let Err(err) = state.diagnostics.open_logs_folder() {
                state
                    .diagnostics
                    .log_error("menu", &format!("Failed to open logs folder: {err}"));
            }
        }
        _ => {}
    }
}
