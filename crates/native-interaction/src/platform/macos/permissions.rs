use std::process::Command;

use core_foundation::dictionary::CFDictionaryRef;
use core_graphics::access::ScreenCaptureAccess;

use crate::contract::{CapabilityError, CapabilityErrorCode, PermissionsStatus};
use crate::platform::PermissionSettingsKind;

pub const ACCESSIBILITY_SETTINGS_URI: &str =
    "x-apple.systempreferences:com.apple.preference.security?Privacy_Accessibility";
pub const SCREEN_RECORDING_SETTINGS_URI: &str =
    "x-apple.systempreferences:com.apple.preference.security?Privacy_ScreenCapture";

pub fn settings_uri_for(kind: PermissionSettingsKind) -> &'static str {
    match kind {
        PermissionSettingsKind::Accessibility => ACCESSIBILITY_SETTINGS_URI,
        PermissionSettingsKind::ScreenRecording => SCREEN_RECORDING_SETTINGS_URI,
    }
}

/// Opens the exact macOS System Settings privacy pane for the requested permission.
/// Uses hardcoded system preference URIs only — never accepts arbitrary URLs from callers.
pub fn open_permission_settings(kind: PermissionSettingsKind) -> Result<(), CapabilityError> {
    if matches!(kind, PermissionSettingsKind::ScreenRecording) && !is_screen_recording_granted() {
        // Registers this binary in macOS Privacy & Security -> Screen Recording if not listed yet.
        let _ = ScreenCaptureAccess.request();
    }

    let uri = settings_uri_for(kind);
    let status = Command::new("/usr/bin/open")
        .arg(uri)
        .status()
        .map_err(|err| CapabilityError {
            code: CapabilityErrorCode::InternalError,
            message: format!("Failed to launch macOS System Settings: {err}"),
            retryable: true,
            recovery_hint: Some(format!("Open System Settings manually ({uri}).")),
        })?;

    if status.success() {
        Ok(())
    } else {
        Err(CapabilityError {
            code: CapabilityErrorCode::InternalError,
            message: format!(
                "macOS System Settings launcher exited with status {:?}.",
                status.code()
            ),
            retryable: true,
            recovery_hint: Some(format!("Open System Settings manually ({uri}).")),
        })
    }
}

#[link(name = "ApplicationServices", kind = "framework")]
extern "C" {
    fn AXIsProcessTrustedWithOptions(options: CFDictionaryRef) -> bool;
}

pub fn is_accessibility_granted() -> bool {
    // SAFETY: Passing null options checks trust status without triggering a system prompt.
    unsafe { AXIsProcessTrustedWithOptions(std::ptr::null()) }
}

pub fn is_screen_recording_granted() -> bool {
    ScreenCaptureAccess.preflight()
}

pub fn current_permissions_status() -> PermissionsStatus {
    PermissionsStatus {
        platform: "macos".to_string(),
        accessibility_granted: is_accessibility_granted(),
        screen_recording_granted: is_screen_recording_granted(),
        accessibility_settings_uri: Some(ACCESSIBILITY_SETTINGS_URI.to_string()),
        screen_recording_settings_uri: Some(SCREEN_RECORDING_SETTINGS_URI.to_string()),
    }
}

pub fn ensure_accessibility_granted() -> Result<(), CapabilityError> {
    if is_accessibility_granted() {
        Ok(())
    } else {
        Err(CapabilityError {
            code: CapabilityErrorCode::PermissionDenied,
            message: "macOS Accessibility permission is required for this operation.".to_string(),
            retryable: false,
            recovery_hint: Some(format!(
                "Enable Accessibility access in System Settings ({ACCESSIBILITY_SETTINGS_URI}) and retry."
            )),
        })
    }
}

pub fn ensure_screen_recording_granted() -> Result<(), CapabilityError> {
    if is_screen_recording_granted() {
        Ok(())
    } else {
        Err(CapabilityError {
            code: CapabilityErrorCode::PermissionDenied,
            message: "macOS Screen Recording permission is required to capture screen content."
                .to_string(),
            retryable: false,
            recovery_hint: Some(format!(
                "Enable Screen Recording access in System Settings ({SCREEN_RECORDING_SETTINGS_URI}) and retry."
            )),
        })
    }
}
