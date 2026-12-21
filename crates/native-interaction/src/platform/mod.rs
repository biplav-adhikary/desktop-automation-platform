pub mod common;
pub mod mock;

#[cfg(target_os = "macos")]
pub mod macos;

#[cfg(target_os = "windows")]
pub mod windows;

use std::path::{Path, PathBuf};
use std::sync::Arc;

use serde::Deserialize;

use crate::contract::{
    AppDescriptor, CapabilityError, ElementFingerprint, ElementNode, ElementSelector, FsEntry,
    FsExtractTextResult, FsHashedItem, FsInspectedItem, FsMetadata, FsMkdirResult, FsMoveResult,
    FsRmdirResult, FsScanResult, InputClickRequest, InputHotkeyRequest, InputScrollRequest,
    InputTypeRequest, PermissionsStatus, ScreenCaptureRequest, ScreenshotArtifact,
    WindowDescriptor,
};

/// Closed allowlist of OS privacy settings panes that may be opened from the UI.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum PermissionSettingsKind {
    Accessibility,
    ScreenRecording,
}

/// Result of resolving an element tree or selector query, pairing public nodes with fingerprints.
#[derive(Debug, Clone)]
pub struct ResolvedElementMatch {
    pub node: ElementNode,
    pub fingerprint: ElementFingerprint,
}

#[derive(Debug, Clone)]
pub struct InspectTreeOutcome {
    pub window: WindowDescriptor,
    pub root: ElementNode,
    pub fingerprints: Vec<(String, ElementFingerprint)>,
    pub total_nodes: usize,
    pub truncated: bool,
}

/// Platform-neutral native execution contract implemented by OS-specific adapters.
pub trait PlatformAdapter: Send + Sync {
    fn platform_name(&self) -> &'static str;
    fn self_pid(&self) -> i32;

    fn permissions_status(&self) -> PermissionsStatus;

    fn list_applications(&self) -> Result<Vec<AppDescriptor>, CapabilityError>;
    fn list_windows(&self) -> Result<Vec<WindowDescriptor>, CapabilityError>;
    fn focused_window(&self) -> Result<WindowDescriptor, CapabilityError>;
    fn focus_window(
        &self,
        pid: Option<i32>,
        window_id: Option<u32>,
    ) -> Result<WindowDescriptor, CapabilityError>;

    fn inspect_window(
        &self,
        pid: Option<i32>,
        window_id: Option<u32>,
        max_depth: usize,
        max_nodes: usize,
        compact: bool,
    ) -> Result<InspectTreeOutcome, CapabilityError>;

    fn find_elements(
        &self,
        selector: &ElementSelector,
        max_nodes: usize,
    ) -> Result<Vec<ResolvedElementMatch>, CapabilityError>;

    fn ax_press(&self, fingerprint: &ElementFingerprint) -> Result<ElementNode, CapabilityError>;

    fn ax_set_value(
        &self,
        fingerprint: &ElementFingerprint,
        value: &str,
    ) -> Result<ElementNode, CapabilityError>;

    fn ax_select(
        &self,
        fingerprint: &ElementFingerprint,
        option: Option<&str>,
    ) -> Result<ElementNode, CapabilityError>;

    fn ax_scroll(
        &self,
        fingerprint: &ElementFingerprint,
        delta_x: i32,
        delta_y: i32,
    ) -> Result<ElementNode, CapabilityError>;

    fn capture_screen(
        &self,
        request: &ScreenCaptureRequest,
    ) -> Result<ScreenshotArtifact, CapabilityError>;

    fn input_click(&self, request: &InputClickRequest) -> Result<(), CapabilityError>;
    fn input_type(&self, request: &InputTypeRequest) -> Result<(), CapabilityError>;
    fn input_hotkey(&self, request: &InputHotkeyRequest) -> Result<(), CapabilityError>;
    fn input_scroll(&self, request: &InputScrollRequest) -> Result<(), CapabilityError>;

    fn fs_list(&self, path: &Path) -> Result<Vec<FsEntry>, CapabilityError>;
    fn fs_read_meta(&self, path: &Path) -> Result<FsMetadata, CapabilityError>;
    fn fs_move(
        &self,
        source: &Path,
        destination: &Path,
        overwrite: bool,
    ) -> Result<FsMoveResult, CapabilityError>;

    fn fs_scan(
        &self,
        root: &Path,
        allowed_roots: &[PathBuf],
        max_depth: usize,
        include_hidden: bool,
        max_entries: usize,
    ) -> Result<FsScanResult, CapabilityError>;

    fn fs_inspect(
        &self,
        paths: &[PathBuf],
        read_provenance: bool,
        sniff_magic_bytes: bool,
        read_text_snippet: bool,
    ) -> Vec<FsInspectedItem>;

    fn fs_hash(&self, paths: &[PathBuf], max_file_bytes: Option<u64>) -> Vec<FsHashedItem>;

    fn fs_mkdir(&self, path: &Path, recursive: bool) -> Result<FsMkdirResult, CapabilityError>;

    fn fs_rmdir_if_empty(
        &self,
        path: &Path,
        allowed_roots: &[PathBuf],
    ) -> Result<FsRmdirResult, CapabilityError>;

    fn fs_extract_text(
        &self,
        paths: &[PathBuf],
        max_chars_per_file: Option<usize>,
        max_total_chars: Option<usize>,
        max_file_bytes: Option<u64>,
        enable_ocr: bool,
    ) -> FsExtractTextResult;
}

pub fn default_platform_adapter() -> Arc<dyn PlatformAdapter> {
    #[cfg(target_os = "macos")]
    {
        Arc::new(macos::MacOsPlatformAdapter::new())
    }
    #[cfg(target_os = "windows")]
    {
        Arc::new(windows::WindowsPlatformAdapter::new())
    }
    #[cfg(not(any(target_os = "macos", target_os = "windows")))]
    {
        Arc::new(mock::MockPlatformAdapter::new())
    }
}

/// Opens the platform-specific System Settings pane for a desktop permission.
pub fn open_permission_settings(kind: PermissionSettingsKind) -> Result<(), CapabilityError> {
    #[cfg(target_os = "macos")]
    {
        macos::permissions::open_permission_settings(kind)
    }
    #[cfg(target_os = "windows")]
    {
        windows::permissions::open_permission_settings(kind)
    }
    #[cfg(not(any(target_os = "macos", target_os = "windows")))]
    {
        let _ = kind;
        Err(CapabilityError {
            code: crate::contract::CapabilityErrorCode::ActionNotSupported,
            message: "Opening OS permission settings is not implemented for this platform yet."
                .to_string(),
            retryable: false,
            recovery_hint: None,
        })
    }
}

/// Reveals and selects a verified file in the OS file manager when supported natively.
#[cfg(target_os = "windows")]
pub fn reveal_path_in_file_manager(path: &Path) -> Result<(), String> {
    windows::shell::reveal_in_explorer(path)
}

/// Opens a verified non-executable file or folder in the OS default handler when supported natively.
#[cfg(target_os = "windows")]
pub fn open_path_in_default_app(path: &Path) -> Result<(), String> {
    windows::shell::open_path_in_default_app(path)
}

/// Resolves Windows Known Folders (`Downloads`, `Desktop`, `Documents`) including OneDrive redirection.
#[cfg(target_os = "windows")]
pub fn windows_known_user_folders() -> Vec<(String, PathBuf)> {
    windows::shell::known_user_folders()
}

/// Converts an `(r, g, b)` color triple to a Win32 GDI/DWM `COLORREF` (`0x00BBGGRR`).
pub const fn rgb_to_colorref(r: u8, g: u8, b: u8) -> u32 {
    ((b as u32) << 16) | ((g as u32) << 8) | (r as u32)
}

/// Applies Deskflow's dark or light titlebar styling to a native Windows HWND via DWM while
/// keeping native OS caption buttons and Windows 11 Snap Layouts intact.
#[cfg(target_os = "windows")]
pub fn apply_windows_titlebar_theme(raw_hwnd: isize, dark: bool) {
    windows::chrome::apply_titlebar_theme(raw_hwnd, dark);
}

/// Platform-neutral guard that binds a spawned child process (such as the local orchestrator)
/// to the lifetime of the host desktop process.
///
/// On Windows, this owns a Job Object with `JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE` so the kernel
/// immediately terminates the child process if Deskflow crashes or is force-closed. On other
/// platforms it is a lightweight no-op because parent-death detection is enforced via the
/// parent-bound stdin pipe and `ORCHESTRATOR_PARENT_PID` watchdog.
pub struct ChildProcessGuard {
    #[cfg(target_os = "windows")]
    _windows_guard: windows::process::WindowsChildProcessGuard,
}

impl ChildProcessGuard {
    pub fn attach(child_pid: u32) -> Result<Self, String> {
        #[cfg(target_os = "windows")]
        {
            let guard = windows::process::WindowsChildProcessGuard::attach(child_pid)?;
            Ok(Self {
                _windows_guard: guard,
            })
        }
        #[cfg(not(target_os = "windows"))]
        {
            let _ = child_pid;
            Ok(Self {})
        }
    }
}

/// Plays a short platform capture shutter sound in the background when supported.
pub fn play_capture_sound() {
    #[cfg(target_os = "macos")]
    {
        macos::feedback::play_capture_sound();
    }
    #[cfg(target_os = "windows")]
    {
        windows::feedback::play_capture_sound();
    }
}

/// Shows a subtle, non-activating 4-edge display flash overlay. Must be called on main thread.
pub fn show_screen_edge_flash_on_main_thread(generation: u64) {
    #[cfg(target_os = "macos")]
    {
        macos::feedback::show_screen_edge_flash_on_main_thread(generation);
    }
    #[cfg(target_os = "windows")]
    {
        windows::feedback::show_screen_edge_flash_on_main_thread(generation);
    }
    #[cfg(not(any(target_os = "macos", target_os = "windows")))]
    {
        let _ = generation;
    }
}

/// Updates the opacity of the active 4-edge flash overlay. Must be called on main thread.
pub fn update_screen_edge_flash_alpha_on_main_thread(generation: u64, alpha: f64) {
    #[cfg(target_os = "macos")]
    {
        macos::feedback::update_screen_edge_flash_alpha_on_main_thread(generation, alpha);
    }
    #[cfg(target_os = "windows")]
    {
        windows::feedback::update_screen_edge_flash_alpha_on_main_thread(generation, alpha);
    }
    #[cfg(not(any(target_os = "macos", target_os = "windows")))]
    {
        let _ = (generation, alpha);
    }
}

/// Dismisses and frees the active 4-edge flash overlay. Must be called on main thread.
pub fn clear_screen_edge_flash_on_main_thread(generation: u64) {
    #[cfg(target_os = "macos")]
    {
        macos::feedback::clear_screen_edge_flash_on_main_thread(generation);
    }
    #[cfg(target_os = "windows")]
    {
        windows::feedback::clear_screen_edge_flash_on_main_thread(generation);
    }
    #[cfg(not(any(target_os = "macos", target_os = "windows")))]
    {
        let _ = generation;
    }
}

#[cfg(test)]
mod tests {
    use super::{rgb_to_colorref, PermissionSettingsKind};

    #[test]
    fn deserializes_closed_permission_settings_allowlist() {
        let ax: PermissionSettingsKind = serde_json::from_str("\"accessibility\"").unwrap();
        let sr: PermissionSettingsKind = serde_json::from_str("\"screen_recording\"").unwrap();
        assert_eq!(ax, PermissionSettingsKind::Accessibility);
        assert_eq!(sr, PermissionSettingsKind::ScreenRecording);
        assert!(serde_json::from_str::<PermissionSettingsKind>("\"file:///etc/passwd\"").is_err());
    }

    #[test]
    fn converts_rgb_tokens_to_win32_bgr_colorref() {
        // Dark --bg-app (#0b0c0f) -> 0x000f0c0b
        assert_eq!(rgb_to_colorref(0x0b, 0x0c, 0x0f), 0x000f_0c0b);
        // Light --bg-app (#eceff5) -> 0x00f5efec
        assert_eq!(rgb_to_colorref(0xec, 0xef, 0xf5), 0x00f5_efec);
    }
}
