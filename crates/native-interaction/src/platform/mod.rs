pub mod common;
pub mod mock;

#[cfg(target_os = "macos")]
pub mod macos;

use std::path::{Path, PathBuf};
use std::sync::Arc;

use crate::contract::{
    AppDescriptor, CapabilityError, ElementFingerprint, ElementNode, ElementSelector, FsEntry,
    FsExtractTextResult, FsHashedItem, FsInspectedItem, FsMetadata, FsMkdirResult, FsMoveResult,
    FsRmdirResult, FsScanResult, InputClickRequest, InputHotkeyRequest, InputScrollRequest,
    InputTypeRequest, PermissionsStatus, ScreenCaptureRequest, ScreenshotArtifact,
    WindowDescriptor,
};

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
    #[cfg(not(target_os = "macos"))]
    {
        Arc::new(mock::MockPlatformAdapter::new())
    }
}
