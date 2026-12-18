use serde::{Deserialize, Serialize};
use serde_json::Value;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum ExecutionStrategy {
    Headless,
    Accessibility,
    Visual,
    Observation,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum EffectClass {
    Read,
    Write,
    Act,
    Control,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct CapabilityDescriptor {
    pub id: String,
    pub strategy: ExecutionStrategy,
    pub requires_control_lock: bool,
    pub effect_class: EffectClass,
    pub description: String,
}

#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct InvocationScope {
    #[serde(default)]
    pub allowed_app_bundle_ids: Vec<String>,
    #[serde(default)]
    pub allowed_paths: Vec<String>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct CapabilityInvokeRequest {
    pub request_id: String,
    pub execution_id: String,
    pub capability_id: String,
    #[serde(default)]
    pub lease_id: Option<String>,
    #[serde(default)]
    pub timeout_ms: Option<u64>,
    #[serde(default)]
    pub scope: InvocationScope,
    #[serde(default)]
    pub arguments: Value,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum ResponseStatus {
    Ok,
    Error,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum CapabilityErrorCode {
    Unauthorized,
    PermissionDenied,
    ControlLockRequired,
    ControlLockContended,
    ControlLockInterrupted,
    TargetAppNotRunning,
    WindowNotFound,
    ElementNotFound,
    AmbiguousSelector,
    ActionNotSupported,
    UnsafeTargetRejected,
    Timeout,
    InvalidRequest,
    InternalError,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct CapabilityError {
    pub code: CapabilityErrorCode,
    pub message: String,
    pub retryable: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub recovery_hint: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct CapabilityInvokeResponse {
    pub request_id: String,
    pub status: ResponseStatus,
    pub strategy: ExecutionStrategy,
    pub duration_ms: u64,
    pub untrusted_data: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub result: Option<Value>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub evidence: Option<Value>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub error: Option<CapabilityError>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PermissionsStatus {
    pub platform: String,
    pub accessibility_granted: bool,
    pub screen_recording_granted: bool,
    pub accessibility_settings_uri: Option<String>,
    pub screen_recording_settings_uri: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct AppDescriptor {
    pub pid: i32,
    pub bundle_id: Option<String>,
    pub name: String,
    pub is_active: bool,
    pub is_hidden: bool,
}

#[derive(Debug, Clone, Copy, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct WindowBounds {
    pub x: f64,
    pub y: f64,
    pub width: f64,
    pub height: f64,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct WindowDescriptor {
    pub window_id: u32,
    pub pid: i32,
    pub bundle_id: Option<String>,
    pub owner_name: String,
    pub title: String,
    pub bounds: WindowBounds,
    pub is_focused: bool,
    pub is_minimized: bool,
    pub is_on_screen: bool,
}

#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ElementSelector {
    pub pid: Option<i32>,
    pub window_id: Option<u32>,
    pub role: Option<String>,
    pub subrole: Option<String>,
    pub title: Option<String>,
    pub label: Option<String>,
    pub identifier: Option<String>,
    pub value_contains: Option<String>,
    pub index: Option<usize>,
    pub timeout_ms: Option<u64>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ElementFingerprint {
    pub pid: i32,
    pub window_id: Option<u32>,
    pub role: String,
    pub title: Option<String>,
    pub identifier: Option<String>,
    pub path_indices: Vec<usize>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ElementNode {
    pub element_ref: String,
    pub pid: i32,
    pub window_id: Option<u32>,
    pub role: String,
    pub subrole: Option<String>,
    pub title: Option<String>,
    pub label: Option<String>,
    pub identifier: Option<String>,
    pub value: Option<String>,
    pub enabled: bool,
    pub focused: bool,
    pub bounds: Option<WindowBounds>,
    pub actions: Vec<String>,
    pub truncated_children: bool,
    pub children: Vec<ElementNode>,
}

#[derive(Debug, Clone, Default, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct InspectWindowRequest {
    pub pid: Option<i32>,
    pub window_id: Option<u32>,
    pub max_depth: Option<usize>,
    pub max_nodes: Option<usize>,
    #[serde(default)]
    pub compact: Option<bool>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct InspectWindowResult {
    pub window: WindowDescriptor,
    pub root: ElementNode,
    pub total_nodes: usize,
    pub truncated: bool,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct FocusWindowRequest {
    pub pid: Option<i32>,
    pub window_id: Option<u32>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ElementActionRequest {
    pub element_ref: Option<String>,
    pub selector: Option<ElementSelector>,
    pub value: Option<String>,
    pub option: Option<String>,
    pub delta_x: Option<i32>,
    pub delta_y: Option<i32>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ScreenCaptureRequest {
    pub window_id: Option<u32>,
    pub bounds: Option<WindowBounds>,
    #[serde(default)]
    pub include_base64: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ScreenshotArtifact {
    pub artifact_path: String,
    pub format: String,
    pub width: u32,
    pub height: u32,
    pub byte_size: usize,
    pub scope: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub base64_png: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ControlLockAcquireRequest {
    pub reason: String,
    pub ttl_ms: Option<u64>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ControlLockLease {
    pub lease_id: String,
    pub execution_id: String,
    pub reason: String,
    pub ttl_ms: u64,
    pub expires_in_ms: u64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ControlLockStatus {
    pub locked: bool,
    pub execution_id: Option<String>,
    pub reason: Option<String>,
    pub interrupted: bool,
    pub expires_in_ms: Option<u64>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum MouseButton {
    Left,
    Right,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct InputClickRequest {
    pub x: f64,
    pub y: f64,
    pub button: Option<MouseButton>,
    pub click_count: Option<u8>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct InputTypeRequest {
    pub text: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct InputHotkeyRequest {
    pub key: String,
    #[serde(default)]
    pub modifiers: Vec<String>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct InputScrollRequest {
    pub x: f64,
    pub y: f64,
    pub delta_x: i32,
    pub delta_y: i32,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct FsPathRequest {
    pub path: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct FsEntry {
    pub name: String,
    pub path: String,
    pub is_dir: bool,
    pub size_bytes: u64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct FsMetadata {
    pub path: String,
    pub is_dir: bool,
    pub is_file: bool,
    pub size_bytes: u64,
    pub modified_epoch_ms: Option<u64>,
    pub readonly: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct FsMoveRequest {
    pub source_path: String,
    pub destination_path: String,
    #[serde(default)]
    pub overwrite: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct FsMoveResult {
    pub source_path: String,
    pub destination_path: String,
    pub moved: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct FsScanRequest {
    pub path: String,
    pub max_depth: Option<usize>,
    #[serde(default)]
    pub recursive: bool,
    #[serde(default)]
    pub include_hidden: bool,
    pub max_entries: Option<usize>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct FsScannedEntry {
    pub path: String,
    pub relative_path: String,
    pub name: String,
    pub extension: Option<String>,
    pub is_dir: bool,
    pub is_symlink: bool,
    pub size_bytes: u64,
    pub created_epoch_ms: Option<u64>,
    pub modified_epoch_ms: Option<u64>,
    pub is_partial_download: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct FsScanResult {
    pub root_path: String,
    pub entries: Vec<FsScannedEntry>,
    pub truncated: bool,
    pub skipped_count: usize,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct FsInspectRequest {
    pub paths: Vec<String>,
    #[serde(default = "default_true")]
    pub read_provenance: bool,
    #[serde(default = "default_true")]
    pub sniff_magic_bytes: bool,
    #[serde(default = "default_true")]
    pub read_text_snippet: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct FsInspectedItem {
    pub path: String,
    pub detected_mime: Option<String>,
    pub detected_category: Option<String>,
    pub extension_mismatch: bool,
    pub is_screenshot: bool,
    pub source_domain: Option<String>,
    pub finder_tags: Vec<String>,
    pub text_snippet: Option<String>,
    pub error: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct FsHashRequest {
    pub paths: Vec<String>,
    pub max_file_bytes: Option<u64>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct FsHashedItem {
    pub path: String,
    pub sha256: Option<String>,
    pub bytes_hashed: u64,
    pub error: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct FsMkdirRequest {
    pub path: String,
    #[serde(default = "default_true")]
    pub recursive: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct FsMkdirResult {
    pub path: String,
    pub created: bool,
    pub already_existed: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct FsRmdirResult {
    pub path: String,
    pub removed: bool,
    pub skipped_non_empty: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct FsExtractTextRequest {
    pub paths: Vec<String>,
    pub max_chars_per_file: Option<usize>,
    pub max_total_chars: Option<usize>,
    pub max_file_bytes: Option<u64>,
    #[serde(default = "default_true")]
    pub enable_ocr: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct FsExtractedDocument {
    pub path: String,
    pub mime_type: Option<String>,
    pub extraction_method: String,
    pub text: Option<String>,
    pub char_count: usize,
    pub truncated: bool,
    pub error: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct FsExtractTextResult {
    pub documents: Vec<FsExtractedDocument>,
    pub total_chars_extracted: usize,
    pub budget_exhausted: bool,
}

fn default_true() -> bool {
    true
}
