use std::collections::HashMap;
use std::path::{Path, PathBuf};
use std::sync::Mutex;

use crate::contract::{
    AppDescriptor, CapabilityError, CapabilityErrorCode, ElementFingerprint, ElementNode,
    ElementSelector, FsEntry, FsExtractTextResult, FsHashedItem, FsInspectedItem, FsMetadata,
    FsMkdirResult, FsMoveResult, FsRmdirResult, FsScanResult, InputClickRequest,
    InputHotkeyRequest, InputScrollRequest, InputTypeRequest, PermissionsStatus,
    ScreenCaptureRequest, ScreenshotArtifact, WindowBounds, WindowDescriptor,
};
use crate::platform::common::{doc_extract, fs_ops, selector::node_matches_selector};
use crate::platform::{InspectTreeOutcome, PlatformAdapter, ResolvedElementMatch};
use crate::scope::validate_element_role_not_sensitive;

#[derive(Debug, Clone)]
pub struct MockState {
    pub self_pid: i32,
    pub accessibility_granted: bool,
    pub screen_recording_granted: bool,
    pub apps: Vec<AppDescriptor>,
    pub windows: Vec<WindowDescriptor>,
    pub elements_by_window: HashMap<u32, ElementNode>,
    pub recorded_inputs: Vec<String>,
}

impl Default for MockState {
    fn default() -> Self {
        let mut elements_by_window = HashMap::new();
        elements_by_window.insert(
            101,
            ElementNode {
                element_ref: "mock_root_101".to_string(),
                pid: 4242,
                window_id: Some(101),
                role: "AXWindow".to_string(),
                subrole: Some("AXStandardWindow".to_string()),
                title: Some("Fixture Window".to_string()),
                label: None,
                identifier: Some("fixture-window".to_string()),
                value: None,
                enabled: true,
                focused: true,
                bounds: Some(WindowBounds {
                    x: 100.0,
                    y: 100.0,
                    width: 640.0,
                    height: 480.0,
                }),
                actions: vec![],
                truncated_children: false,
                children: vec![
                    ElementNode {
                        element_ref: "mock_btn_save".to_string(),
                        pid: 4242,
                        window_id: Some(101),
                        role: "AXButton".to_string(),
                        subrole: None,
                        title: Some("Save".to_string()),
                        label: Some("Save Document".to_string()),
                        identifier: Some("save-btn".to_string()),
                        value: None,
                        enabled: true,
                        focused: false,
                        bounds: Some(WindowBounds {
                            x: 140.0,
                            y: 180.0,
                            width: 100.0,
                            height: 32.0,
                        }),
                        actions: vec!["AXPress".to_string()],
                        truncated_children: false,
                        children: vec![],
                    },
                    ElementNode {
                        element_ref: "mock_field_notes".to_string(),
                        pid: 4242,
                        window_id: Some(101),
                        role: "AXTextField".to_string(),
                        subrole: None,
                        title: Some("Notes".to_string()),
                        label: Some("Notes".to_string()),
                        identifier: Some("notes-input".to_string()),
                        value: Some("initial".to_string()),
                        enabled: true,
                        focused: false,
                        bounds: Some(WindowBounds {
                            x: 140.0,
                            y: 230.0,
                            width: 300.0,
                            height: 28.0,
                        }),
                        actions: vec!["AXConfirm".to_string()],
                        truncated_children: false,
                        children: vec![],
                    },
                    ElementNode {
                        element_ref: "mock_field_secret".to_string(),
                        pid: 4242,
                        window_id: Some(101),
                        role: "AXSecureTextField".to_string(),
                        subrole: None,
                        title: Some("Password".to_string()),
                        label: Some("Password".to_string()),
                        identifier: Some("password-input".to_string()),
                        value: None,
                        enabled: true,
                        focused: false,
                        bounds: None,
                        actions: vec![],
                        truncated_children: false,
                        children: vec![],
                    },
                    ElementNode {
                        element_ref: "mock_checkbox_agree".to_string(),
                        pid: 4242,
                        window_id: Some(101),
                        role: "AXCheckBox".to_string(),
                        subrole: None,
                        title: Some("Confirm".to_string()),
                        label: Some("Confirm".to_string()),
                        identifier: Some("confirm-checkbox".to_string()),
                        value: Some("0".to_string()),
                        enabled: true,
                        focused: false,
                        bounds: None,
                        actions: vec!["AXPress".to_string()],
                        truncated_children: false,
                        children: vec![],
                    },
                ],
            },
        );

        Self {
            self_pid: 9999,
            accessibility_granted: true,
            screen_recording_granted: true,
            apps: vec![
                AppDescriptor {
                    pid: 4242,
                    bundle_id: Some("com.desktopautomation.fixture".to_string()),
                    name: "FixtureApp".to_string(),
                    is_active: true,
                    is_hidden: false,
                },
                AppDescriptor {
                    pid: 5151,
                    bundle_id: Some("com.apple.TextEdit".to_string()),
                    name: "TextEdit".to_string(),
                    is_active: false,
                    is_hidden: false,
                },
            ],
            windows: vec![
                WindowDescriptor {
                    window_id: 101,
                    pid: 4242,
                    bundle_id: Some("com.desktopautomation.fixture".to_string()),
                    owner_name: "FixtureApp".to_string(),
                    title: "Fixture Window".to_string(),
                    bounds: WindowBounds {
                        x: 100.0,
                        y: 100.0,
                        width: 640.0,
                        height: 480.0,
                    },
                    is_focused: true,
                    is_minimized: false,
                    is_on_screen: true,
                },
                WindowDescriptor {
                    window_id: 202,
                    pid: 5151,
                    bundle_id: Some("com.apple.TextEdit".to_string()),
                    owner_name: "TextEdit".to_string(),
                    title: "Untitled.txt".to_string(),
                    bounds: WindowBounds {
                        x: 200.0,
                        y: 150.0,
                        width: 500.0,
                        height: 400.0,
                    },
                    is_focused: false,
                    is_minimized: false,
                    is_on_screen: true,
                },
            ],
            elements_by_window,
            recorded_inputs: vec![],
        }
    }
}

pub struct MockPlatformAdapter {
    pub state: Mutex<MockState>,
}

impl Default for MockPlatformAdapter {
    fn default() -> Self {
        Self::new()
    }
}

impl MockPlatformAdapter {
    pub fn new() -> Self {
        Self {
            state: Mutex::new(MockState::default()),
        }
    }

    pub fn with_state(state: MockState) -> Self {
        Self {
            state: Mutex::new(state),
        }
    }
}

impl PlatformAdapter for MockPlatformAdapter {
    fn platform_name(&self) -> &'static str {
        "mock"
    }

    fn self_pid(&self) -> i32 {
        self.state.lock().unwrap().self_pid
    }

    fn permissions_status(&self) -> PermissionsStatus {
        let s = self.state.lock().unwrap();
        PermissionsStatus {
            platform: "mock".to_string(),
            accessibility_granted: s.accessibility_granted,
            screen_recording_granted: s.screen_recording_granted,
            accessibility_settings_uri: None,
            screen_recording_settings_uri: None,
        }
    }

    fn list_applications(&self) -> Result<Vec<AppDescriptor>, CapabilityError> {
        Ok(self.state.lock().unwrap().apps.clone())
    }

    fn list_windows(&self) -> Result<Vec<WindowDescriptor>, CapabilityError> {
        Ok(self.state.lock().unwrap().windows.clone())
    }

    fn focused_window(&self) -> Result<WindowDescriptor, CapabilityError> {
        self.state
            .lock()
            .unwrap()
            .windows
            .iter()
            .find(|w| w.is_focused)
            .cloned()
            .ok_or_else(|| CapabilityError {
                code: CapabilityErrorCode::WindowNotFound,
                message: "No focused window found.".to_string(),
                retryable: true,
                recovery_hint: None,
            })
    }

    fn focus_window(
        &self,
        pid: Option<i32>,
        window_id: Option<u32>,
    ) -> Result<WindowDescriptor, CapabilityError> {
        let mut s = self.state.lock().unwrap();
        let target_idx = s
            .windows
            .iter()
            .position(|w| {
                window_id.is_none_or(|id| w.window_id == id) && pid.is_none_or(|p| w.pid == p)
            })
            .ok_or_else(|| CapabilityError {
                code: CapabilityErrorCode::WindowNotFound,
                message: "Target window not found.".to_string(),
                retryable: true,
                recovery_hint: None,
            })?;

        for w in &mut s.windows {
            w.is_focused = false;
        }
        s.windows[target_idx].is_focused = true;
        let focused_pid = s.windows[target_idx].pid;
        for a in &mut s.apps {
            a.is_active = a.pid == focused_pid;
        }
        Ok(s.windows[target_idx].clone())
    }

    fn inspect_window(
        &self,
        pid: Option<i32>,
        window_id: Option<u32>,
        max_depth: usize,
        max_nodes: usize,
        _compact: bool,
    ) -> Result<InspectTreeOutcome, CapabilityError> {
        let s = self.state.lock().unwrap();
        if !s.accessibility_granted {
            return Err(permission_denied(
                "Accessibility permission is not granted.",
            ));
        }

        let window = find_window(&s.windows, pid, window_id)?;
        let root_full =
            s.elements_by_window
                .get(&window.window_id)
                .ok_or_else(|| CapabilityError {
                    code: CapabilityErrorCode::WindowNotFound,
                    message: format!("No AX tree available for window {}.", window.window_id),
                    retryable: false,
                    recovery_hint: None,
                })?;

        let mut fingerprints = Vec::new();
        let mut count = 0usize;
        let mut truncated = false;
        let root = truncate_tree(
            root_full,
            0,
            max_depth,
            max_nodes,
            &mut count,
            &mut truncated,
            &mut vec![],
            &mut fingerprints,
        );

        Ok(InspectTreeOutcome {
            window,
            root,
            fingerprints,
            total_nodes: count,
            truncated,
        })
    }

    fn find_elements(
        &self,
        selector: &ElementSelector,
        max_nodes: usize,
    ) -> Result<Vec<ResolvedElementMatch>, CapabilityError> {
        let s = self.state.lock().unwrap();
        if !s.accessibility_granted {
            return Err(permission_denied(
                "Accessibility permission is not granted.",
            ));
        }

        let window = find_window(&s.windows, selector.pid, selector.window_id)?;
        let root = s
            .elements_by_window
            .get(&window.window_id)
            .ok_or_else(|| CapabilityError {
                code: CapabilityErrorCode::WindowNotFound,
                message: "No AX tree available for target window.".to_string(),
                retryable: false,
                recovery_hint: None,
            })?;

        let mut matches = Vec::new();
        collect_matches(root, selector, &mut vec![], max_nodes, &mut matches);
        Ok(matches)
    }

    fn ax_press(&self, fingerprint: &ElementFingerprint) -> Result<ElementNode, CapabilityError> {
        let mut s = self.state.lock().unwrap();
        if !s.accessibility_granted {
            return Err(permission_denied(
                "Accessibility permission is not granted.",
            ));
        }
        let window_id = fingerprint.window_id.unwrap_or(101);
        let root = s
            .elements_by_window
            .get_mut(&window_id)
            .ok_or_else(element_not_found)?;
        let node =
            resolve_mut_by_path(root, &fingerprint.path_indices).ok_or_else(element_not_found)?;
        validate_element_role_not_sensitive(&node.role)?;
        if !node.enabled {
            return Err(CapabilityError {
                code: CapabilityErrorCode::ActionNotSupported,
                message: "Target element is disabled.".to_string(),
                retryable: false,
                recovery_hint: None,
            });
        }
        if node.role == "AXCheckBox" {
            node.value = Some(if node.value.as_deref() == Some("1") {
                "0".to_string()
            } else {
                "1".to_string()
            });
        }
        Ok(node.clone())
    }

    fn ax_set_value(
        &self,
        fingerprint: &ElementFingerprint,
        value: &str,
    ) -> Result<ElementNode, CapabilityError> {
        let mut s = self.state.lock().unwrap();
        if !s.accessibility_granted {
            return Err(permission_denied(
                "Accessibility permission is not granted.",
            ));
        }
        let window_id = fingerprint.window_id.unwrap_or(101);
        let root = s
            .elements_by_window
            .get_mut(&window_id)
            .ok_or_else(element_not_found)?;
        let node =
            resolve_mut_by_path(root, &fingerprint.path_indices).ok_or_else(element_not_found)?;
        validate_element_role_not_sensitive(&node.role)?;
        node.value = Some(value.to_string());
        Ok(node.clone())
    }

    fn ax_select(
        &self,
        fingerprint: &ElementFingerprint,
        option: Option<&str>,
    ) -> Result<ElementNode, CapabilityError> {
        let mut s = self.state.lock().unwrap();
        if !s.accessibility_granted {
            return Err(permission_denied(
                "Accessibility permission is not granted.",
            ));
        }
        let window_id = fingerprint.window_id.unwrap_or(101);
        let root = s
            .elements_by_window
            .get_mut(&window_id)
            .ok_or_else(element_not_found)?;
        let node =
            resolve_mut_by_path(root, &fingerprint.path_indices).ok_or_else(element_not_found)?;
        validate_element_role_not_sensitive(&node.role)?;
        if let Some(opt) = option {
            node.value = Some(opt.to_string());
        }
        Ok(node.clone())
    }

    fn ax_scroll(
        &self,
        fingerprint: &ElementFingerprint,
        _delta_x: i32,
        _delta_y: i32,
    ) -> Result<ElementNode, CapabilityError> {
        let s = self.state.lock().unwrap();
        if !s.accessibility_granted {
            return Err(permission_denied(
                "Accessibility permission is not granted.",
            ));
        }
        let window_id = fingerprint.window_id.unwrap_or(101);
        let root = s
            .elements_by_window
            .get(&window_id)
            .ok_or_else(element_not_found)?;
        resolve_ref_by_path(root, &fingerprint.path_indices)
            .cloned()
            .ok_or_else(element_not_found)
    }

    fn capture_screen(
        &self,
        request: &ScreenCaptureRequest,
    ) -> Result<ScreenshotArtifact, CapabilityError> {
        let s = self.state.lock().unwrap();
        if !s.screen_recording_granted {
            return Err(permission_denied(
                "Screen Recording permission is not granted.",
            ));
        }

        let scope = if let Some(wid) = request.window_id {
            format!("window:{wid}")
        } else if request.bounds.is_some() {
            "region".to_string()
        } else {
            "display:main".to_string()
        };

        Ok(ScreenshotArtifact {
            artifact_path: "/tmp/mock-screenshot.png".to_string(),
            format: "png".to_string(),
            width: 640,
            height: 480,
            byte_size: 128,
            scope,
            base64_png: if request.include_base64 {
                Some("iVBORw0KGgo=".to_string())
            } else {
                None
            },
        })
    }

    fn input_click(&self, request: &InputClickRequest) -> Result<(), CapabilityError> {
        let mut s = self.state.lock().unwrap();
        if !s.accessibility_granted {
            return Err(permission_denied(
                "Accessibility permission is not granted.",
            ));
        }
        s.recorded_inputs
            .push(format!("click:{:.1},{:.1}", request.x, request.y));
        Ok(())
    }

    fn input_type(&self, request: &InputTypeRequest) -> Result<(), CapabilityError> {
        let mut s = self.state.lock().unwrap();
        if !s.accessibility_granted {
            return Err(permission_denied(
                "Accessibility permission is not granted.",
            ));
        }
        s.recorded_inputs
            .push(format!("type:len={}", request.text.len()));
        Ok(())
    }

    fn input_hotkey(&self, request: &InputHotkeyRequest) -> Result<(), CapabilityError> {
        let mut s = self.state.lock().unwrap();
        if !s.accessibility_granted {
            return Err(permission_denied(
                "Accessibility permission is not granted.",
            ));
        }
        s.recorded_inputs.push(format!(
            "hotkey:{}+{}",
            request.modifiers.join("+"),
            request.key
        ));
        Ok(())
    }

    fn input_scroll(&self, request: &InputScrollRequest) -> Result<(), CapabilityError> {
        let mut s = self.state.lock().unwrap();
        if !s.accessibility_granted {
            return Err(permission_denied(
                "Accessibility permission is not granted.",
            ));
        }
        s.recorded_inputs
            .push(format!("scroll:{},{}", request.delta_x, request.delta_y));
        Ok(())
    }

    fn fs_list(&self, path: &Path) -> Result<Vec<FsEntry>, CapabilityError> {
        fs_ops::list_directory(path)
    }

    fn fs_read_meta(&self, path: &Path) -> Result<FsMetadata, CapabilityError> {
        fs_ops::read_metadata(path)
    }

    fn fs_move(
        &self,
        source: &Path,
        destination: &Path,
        overwrite: bool,
    ) -> Result<FsMoveResult, CapabilityError> {
        fs_ops::move_entry(source, destination, overwrite)
    }

    fn fs_scan(
        &self,
        root: &Path,
        allowed_roots: &[PathBuf],
        max_depth: usize,
        include_hidden: bool,
        max_entries: usize,
    ) -> Result<FsScanResult, CapabilityError> {
        fs_ops::scan_directory(root, allowed_roots, max_depth, include_hidden, max_entries)
    }

    fn fs_inspect(
        &self,
        paths: &[PathBuf],
        _read_provenance: bool,
        sniff_magic_bytes: bool,
        read_text_snippet: bool,
    ) -> Vec<FsInspectedItem> {
        paths
            .iter()
            .map(|p| fs_ops::inspect_file_core(p, sniff_magic_bytes, read_text_snippet))
            .collect()
    }

    fn fs_hash(&self, paths: &[PathBuf], max_file_bytes: Option<u64>) -> Vec<FsHashedItem> {
        fs_ops::hash_files_sha256(paths, max_file_bytes)
    }

    fn fs_mkdir(&self, path: &Path, recursive: bool) -> Result<FsMkdirResult, CapabilityError> {
        fs_ops::mkdir_scoped(path, recursive)
    }

    fn fs_rmdir_if_empty(
        &self,
        path: &Path,
        allowed_roots: &[PathBuf],
    ) -> Result<FsRmdirResult, CapabilityError> {
        fs_ops::rmdir_if_empty(path, allowed_roots)
    }

    fn fs_extract_text(
        &self,
        paths: &[PathBuf],
        max_chars_per_file: Option<usize>,
        max_total_chars: Option<usize>,
        max_file_bytes: Option<u64>,
        enable_ocr: bool,
    ) -> FsExtractTextResult {
        doc_extract::extract_text_batch(
            paths,
            max_chars_per_file,
            max_total_chars,
            max_file_bytes,
            enable_ocr,
            None,
        )
    }
}

fn find_window(
    windows: &[WindowDescriptor],
    pid: Option<i32>,
    window_id: Option<u32>,
) -> Result<WindowDescriptor, CapabilityError> {
    if let Some(wid) = window_id {
        return windows
            .iter()
            .find(|w| w.window_id == wid && pid.is_none_or(|p| w.pid == p))
            .cloned()
            .ok_or_else(|| CapabilityError {
                code: CapabilityErrorCode::WindowNotFound,
                message: format!("Window {wid} not found."),
                retryable: true,
                recovery_hint: None,
            });
    }
    if let Some(p) = pid {
        return windows
            .iter()
            .find(|w| w.pid == p)
            .cloned()
            .ok_or_else(|| CapabilityError {
                code: CapabilityErrorCode::WindowNotFound,
                message: format!("No window found for PID {p}."),
                retryable: true,
                recovery_hint: None,
            });
    }
    windows
        .iter()
        .find(|w| w.is_focused)
        .cloned()
        .ok_or_else(|| CapabilityError {
            code: CapabilityErrorCode::WindowNotFound,
            message: "No focused window found.".to_string(),
            retryable: true,
            recovery_hint: None,
        })
}

#[allow(clippy::too_many_arguments)]
fn truncate_tree(
    node: &ElementNode,
    depth: usize,
    max_depth: usize,
    max_nodes: usize,
    count: &mut usize,
    truncated: &mut bool,
    path: &mut Vec<usize>,
    fingerprints: &mut Vec<(String, ElementFingerprint)>,
) -> ElementNode {
    *count += 1;
    fingerprints.push((
        node.element_ref.clone(),
        ElementFingerprint {
            pid: node.pid,
            window_id: node.window_id,
            role: node.role.clone(),
            title: node.title.clone(),
            identifier: node.identifier.clone(),
            path_indices: path.clone(),
        },
    ));

    let mut cloned = node.clone();
    cloned.children.clear();

    if depth >= max_depth {
        if !node.children.is_empty() {
            cloned.truncated_children = true;
            *truncated = true;
        }
        return cloned;
    }

    for (idx, child) in node.children.iter().enumerate() {
        if *count >= max_nodes {
            cloned.truncated_children = true;
            *truncated = true;
            break;
        }
        path.push(idx);
        cloned.children.push(truncate_tree(
            child,
            depth + 1,
            max_depth,
            max_nodes,
            count,
            truncated,
            path,
            fingerprints,
        ));
        path.pop();
    }

    cloned
}

fn collect_matches(
    node: &ElementNode,
    selector: &ElementSelector,
    path: &mut Vec<usize>,
    max_nodes: usize,
    matches: &mut Vec<ResolvedElementMatch>,
) {
    if matches.len() >= max_nodes {
        return;
    }
    if node_matches_selector(node, selector) {
        matches.push(ResolvedElementMatch {
            node: node.clone(),
            fingerprint: ElementFingerprint {
                pid: node.pid,
                window_id: node.window_id,
                role: node.role.clone(),
                title: node.title.clone(),
                identifier: node.identifier.clone(),
                path_indices: path.clone(),
            },
        });
    }
    for (idx, child) in node.children.iter().enumerate() {
        path.push(idx);
        collect_matches(child, selector, path, max_nodes, matches);
        path.pop();
    }
}

fn resolve_ref_by_path<'a>(node: &'a ElementNode, path: &[usize]) -> Option<&'a ElementNode> {
    let mut curr = node;
    for &idx in path {
        curr = curr.children.get(idx)?;
    }
    Some(curr)
}

fn resolve_mut_by_path<'a>(
    node: &'a mut ElementNode,
    path: &[usize],
) -> Option<&'a mut ElementNode> {
    let mut curr = node;
    for &idx in path {
        curr = curr.children.get_mut(idx)?;
    }
    Some(curr)
}

fn permission_denied(message: &str) -> CapabilityError {
    CapabilityError {
        code: CapabilityErrorCode::PermissionDenied,
        message: message.to_string(),
        retryable: false,
        recovery_hint: None,
    }
}

fn element_not_found() -> CapabilityError {
    CapabilityError {
        code: CapabilityErrorCode::ElementNotFound,
        message: "Target element could not be resolved.".to_string(),
        retryable: true,
        recovery_hint: None,
    }
}
