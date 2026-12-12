use serde::{Deserialize, Serialize};

/// Event emitted to the React frontend whenever diagnostic logging is toggled
/// (from either the native Help menu or the Settings UI).
pub const DIAGNOSTICS_LOGGING_CHANGED_EVENT: &str = "diagnostics://logging-changed";

/// Persisted user preference stored in the local application support directory.
#[derive(Debug, Clone, Default, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct DiagnosticsConfig {
    pub diagnostic_logging_enabled: bool,
}

/// Read-only diagnostics snapshot exposed to the Settings UI over Tauri IPC.
#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct DiagnosticsStatus {
    pub diagnostic_logging_enabled: bool,
    pub logs_directory: String,
    pub orchestrator_log_file: String,
    pub host_log_file: String,
    pub effective_level_summary: String,
}
