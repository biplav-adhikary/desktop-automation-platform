mod ax;
mod capture;
mod fs;
mod input;
mod permissions;
mod windows;

use std::path::Path;

use crate::contract::{
    AppDescriptor, CapabilityError, ElementFingerprint, ElementNode, ElementSelector, FsEntry,
    FsMetadata, FsMoveResult, InputClickRequest, InputHotkeyRequest, InputScrollRequest,
    InputTypeRequest, PermissionsStatus, ScreenCaptureRequest, ScreenshotArtifact,
    WindowDescriptor,
};
use crate::platform::{InspectTreeOutcome, PlatformAdapter, ResolvedElementMatch};

pub struct MacOsPlatformAdapter {
    self_pid: i32,
}

impl Default for MacOsPlatformAdapter {
    fn default() -> Self {
        Self::new()
    }
}

impl MacOsPlatformAdapter {
    pub fn new() -> Self {
        Self {
            self_pid: std::process::id() as i32,
        }
    }
}

impl PlatformAdapter for MacOsPlatformAdapter {
    fn platform_name(&self) -> &'static str {
        "macos"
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
    ) -> Result<InspectTreeOutcome, CapabilityError> {
        ax::inspect_window(pid, window_id, max_depth, max_nodes)
    }

    fn find_elements(
        &self,
        selector: &ElementSelector,
        max_nodes: usize,
    ) -> Result<Vec<ResolvedElementMatch>, CapabilityError> {
        ax::find_elements(selector, max_nodes)
    }

    fn ax_press(&self, fingerprint: &ElementFingerprint) -> Result<ElementNode, CapabilityError> {
        ax::ax_press(fingerprint)
    }

    fn ax_set_value(
        &self,
        fingerprint: &ElementFingerprint,
        value: &str,
    ) -> Result<ElementNode, CapabilityError> {
        ax::ax_set_value(fingerprint, value)
    }

    fn ax_select(
        &self,
        fingerprint: &ElementFingerprint,
        option: Option<&str>,
    ) -> Result<ElementNode, CapabilityError> {
        ax::ax_select(fingerprint, option)
    }

    fn ax_scroll(
        &self,
        fingerprint: &ElementFingerprint,
        delta_x: i32,
        delta_y: i32,
    ) -> Result<ElementNode, CapabilityError> {
        ax::ax_scroll(fingerprint, delta_x, delta_y)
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
}
