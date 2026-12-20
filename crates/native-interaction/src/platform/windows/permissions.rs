use crate::contract::{CapabilityError, PermissionsStatus};
use crate::platform::windows::shell;
use crate::platform::PermissionSettingsKind;

pub const ACCESSIBILITY_SETTINGS_URI: &str = "ms-settings:easeofaccess";
pub const SCREEN_RECORDING_SETTINGS_URI: &str = "ms-settings:privacy-graphics";

pub fn settings_uri_for(kind: PermissionSettingsKind) -> &'static str {
    match kind {
        PermissionSettingsKind::Accessibility => ACCESSIBILITY_SETTINGS_URI,
        PermissionSettingsKind::ScreenRecording => SCREEN_RECORDING_SETTINGS_URI,
    }
}

/// Opens the exact Windows Settings pane for the requested capability using a closed allowlist.
pub fn open_permission_settings(kind: PermissionSettingsKind) -> Result<(), CapabilityError> {
    let uri = settings_uri_for(kind);
    shell::open_uri_or_path(uri)
}

pub fn current_permissions_status() -> PermissionsStatus {
    // Windows UI Automation and GDI screen capture do not require macOS-style TCC prompts.
    PermissionsStatus {
        platform: "windows".to_string(),
        accessibility_granted: true,
        screen_recording_granted: true,
        accessibility_settings_uri: Some(ACCESSIBILITY_SETTINGS_URI.to_string()),
        screen_recording_settings_uri: Some(SCREEN_RECORDING_SETTINGS_URI.to_string()),
    }
}
