pub mod biometrics;
mod capture;
pub mod chrome;
pub mod feedback;
pub mod fs;
mod input;
pub mod ocr;
pub mod permissions;
pub mod process;
pub mod provenance;
pub mod shell;
mod uia;
mod windows;

use std::path::{Path, PathBuf};

use crate::contract::{
    AppDescriptor, CapabilityError, ElementFingerprint, ElementNode, ElementSelector, FsEntry,
    FsExtractTextResult, FsHashedItem, FsInspectedItem, FsMetadata, FsMkdirResult, FsMoveResult,
    FsRmdirResult, FsScanResult, InputClickRequest, InputHotkeyRequest, InputScrollRequest,
    InputTypeRequest, PermissionsStatus, ScreenCaptureRequest, ScreenshotArtifact,
    WindowDescriptor,
};
use crate::platform::{InspectTreeOutcome, PlatformAdapter, ResolvedElementMatch};

pub struct WindowsPlatformAdapter {
    self_pid: i32,
}

impl Default for WindowsPlatformAdapter {
    fn default() -> Self {
        Self::new()
    }
}

impl WindowsPlatformAdapter {
    pub fn new() -> Self {
        Self {
            self_pid: std::process::id() as i32,
        }
    }
}

impl PlatformAdapter for WindowsPlatformAdapter {
    fn platform_name(&self) -> &'static str {
        "windows"
    }

    fn self_pid(&self) -> i32 {
        self.self_pid
    }

    fn permissions_status(&self) -> PermissionsStatus {
        permissions::current_permissions_status()
    }

    fn list_applications(&self) -> Result<Vec<AppDescriptor>, CapabilityError> {
        windows::list_applications()
    }

    fn list_windows(&self) -> Result<Vec<WindowDescriptor>, CapabilityError> {
        windows::list_windows()
    }

    fn focused_window(&self) -> Result<WindowDescriptor, CapabilityError> {
        windows::focused_window()
    }

    fn focus_window(
        &self,
        pid: Option<i32>,
        window_id: Option<u32>,
    ) -> Result<WindowDescriptor, CapabilityError> {
        windows::focus_window(pid, window_id)
    }

    fn inspect_window(
        &self,
        pid: Option<i32>,
        window_id: Option<u32>,
        max_depth: usize,
        max_nodes: usize,
        compact: bool,
    ) -> Result<InspectTreeOutcome, CapabilityError> {
        uia::inspect_window(pid, window_id, max_depth, max_nodes, compact)
    }

    fn find_elements(
        &self,
        selector: &ElementSelector,
        max_nodes: usize,
    ) -> Result<Vec<ResolvedElementMatch>, CapabilityError> {
        uia::find_elements(selector, max_nodes)
    }

    fn ax_press(&self, fingerprint: &ElementFingerprint) -> Result<ElementNode, CapabilityError> {
        uia::ax_press(fingerprint)
    }

    fn ax_set_value(
        &self,
        fingerprint: &ElementFingerprint,
        value: &str,
    ) -> Result<ElementNode, CapabilityError> {
        uia::ax_set_value(fingerprint, value)
    }

    fn ax_select(
        &self,
        fingerprint: &ElementFingerprint,
        option: Option<&str>,
    ) -> Result<ElementNode, CapabilityError> {
        uia::ax_select(fingerprint, option)
    }

    fn ax_scroll(
        &self,
        fingerprint: &ElementFingerprint,
        delta_x: i32,
        delta_y: i32,
    ) -> Result<ElementNode, CapabilityError> {
        uia::ax_scroll(fingerprint, delta_x, delta_y)
    }

    fn capture_screen(
        &self,
        request: &ScreenCaptureRequest,
    ) -> Result<ScreenshotArtifact, CapabilityError> {
        capture::capture_screen(request)
    }

    fn input_click(&self, request: &InputClickRequest) -> Result<(), CapabilityError> {
        input::click(request)
    }

    fn input_type(&self, request: &InputTypeRequest) -> Result<(), CapabilityError> {
        input::type_text(request)
    }

    fn input_hotkey(&self, request: &InputHotkeyRequest) -> Result<(), CapabilityError> {
        input::hotkey(request)
    }

    fn input_scroll(&self, request: &InputScrollRequest) -> Result<(), CapabilityError> {
        input::scroll(request)
    }

    fn fs_list(&self, path: &Path) -> Result<Vec<FsEntry>, CapabilityError> {
        fs::list(path)
    }

    fn fs_read_meta(&self, path: &Path) -> Result<FsMetadata, CapabilityError> {
        fs::read_meta(path)
    }

    fn fs_move(
        &self,
        source: &Path,
        destination: &Path,
        overwrite: bool,
    ) -> Result<FsMoveResult, CapabilityError> {
        fs::move_file(source, destination, overwrite)
    }

    fn fs_scan(
        &self,
        root: &Path,
        allowed_roots: &[PathBuf],
        max_depth: usize,
        include_hidden: bool,
        max_entries: usize,
    ) -> Result<FsScanResult, CapabilityError> {
        fs::scan(root, allowed_roots, max_depth, include_hidden, max_entries)
    }

    fn fs_inspect(
        &self,
        paths: &[PathBuf],
        read_provenance: bool,
        sniff_magic_bytes: bool,
        read_text_snippet: bool,
    ) -> Vec<FsInspectedItem> {
        fs::inspect_files(paths, read_provenance, sniff_magic_bytes, read_text_snippet)
    }

    fn fs_hash(&self, paths: &[PathBuf], max_file_bytes: Option<u64>) -> Vec<FsHashedItem> {
        fs::hash_files(paths, max_file_bytes)
    }

    fn fs_mkdir(&self, path: &Path, recursive: bool) -> Result<FsMkdirResult, CapabilityError> {
        fs::mkdir(path, recursive)
    }

    fn fs_rmdir_if_empty(
        &self,
        path: &Path,
        allowed_roots: &[PathBuf],
    ) -> Result<FsRmdirResult, CapabilityError> {
        fs::rmdir_if_empty(path, allowed_roots)
    }

    fn fs_extract_text(
        &self,
        paths: &[PathBuf],
        max_chars_per_file: Option<usize>,
        max_total_chars: Option<usize>,
        max_file_bytes: Option<u64>,
        enable_ocr: bool,
    ) -> FsExtractTextResult {
        fs::extract_text(
            paths,
            max_chars_per_file,
            max_total_chars,
            max_file_bytes,
            enable_ocr,
        )
    }
}
