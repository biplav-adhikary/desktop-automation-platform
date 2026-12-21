use serde::Deserialize;
use tauri::window::Color;
use tauri::{Theme, WebviewWindow};

/// Closed allowlist of resolved UI themes accepted by the desktop host window chrome sync command.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum WindowTheme {
    Dark,
    Light,
}

/// Synchronizes native window chrome (macOS `NSAppearance`, Windows 10/11 DWM title bar
/// caption/text/border colors, and window background) with Deskflow's active dark or light theme
/// while keeping native OS caption buttons and Windows 11 Snap Layouts intact.
#[tauri::command]
pub fn set_window_theme(window: WebviewWindow, theme: WindowTheme) -> Result<(), String> {
    let (tauri_theme, bg_color, is_dark) = match theme {
        WindowTheme::Dark => (Theme::Dark, Color(0x0b, 0x0c, 0x0f, 0xff), true),
        WindowTheme::Light => (Theme::Light, Color(0xec, 0xef, 0xf5, 0xff), false),
    };

    window
        .set_theme(Some(tauri_theme))
        .map_err(|err| format!("Failed to update native window theme: {err}"))?;

    // Best-effort background sync so resize edges and initial paint match the active theme.
    let _ = window.set_background_color(Some(bg_color));

    #[cfg(target_os = "windows")]
    if let Ok(hwnd) = window.hwnd() {
        native_interaction::platform::apply_windows_titlebar_theme(hwnd.0 as isize, is_dark);
    }

    #[cfg(not(target_os = "windows"))]
    let _ = is_dark;

    Ok(())
}

#[cfg(test)]
mod tests {
    use super::WindowTheme;

    #[test]
    fn deserializes_closed_window_theme_allowlist() {
        let dark: WindowTheme = serde_json::from_str("\"dark\"").unwrap();
        let light: WindowTheme = serde_json::from_str("\"light\"").unwrap();
        assert_eq!(dark, WindowTheme::Dark);
        assert_eq!(light, WindowTheme::Light);
        assert!(serde_json::from_str::<WindowTheme>("\"system\"").is_err());
        assert!(serde_json::from_str::<WindowTheme>("\"neon\"").is_err());
    }
}
