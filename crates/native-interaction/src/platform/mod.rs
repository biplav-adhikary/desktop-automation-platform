pub mod common;
pub mod mock;

#[cfg(target_os = "macos")]
pub mod macos;

use std::path::Path;
use std::sync::Arc;

use crate::contract::{
    AppDescriptor, CapabilityError, ElementFingerprint, ElementNode, ElementSelector, FsEntry,
    FsMetadata, FsMoveResult, InputClickRequest, InputHotkeyRequest, InputScrollRequest,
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
