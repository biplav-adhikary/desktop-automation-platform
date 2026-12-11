use serde::{Deserialize, Serialize};

/// Tauri event emitted to the React UI whenever backend lifecycle status changes.
pub const BACKEND_STATUS_CHANGED_EVENT: &str = "backend://status-changed";

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum BackendLifecycleState {
    Starting,
    Healthy,
    Unhealthy,
    Stopped,
    Error,
}

/// DTO matching Spring Boot's `GET /api/v1/health` JSON response.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct HealthDetails {
    pub status: String,
    pub service: String,
    pub version: String,
    pub timestamp: String,
}

/// Snapshot pushed to React via Tauri commands and events (camelCase JSON to match TypeScript).
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct BackendStatusSnapshot {
    pub state: BackendLifecycleState,
    pub port: Option<u16>,
    pub managed_process: bool,
    pub last_checked_at: Option<String>,
    pub health: Option<HealthDetails>,
    pub error: Option<String>,
}

impl Default for BackendStatusSnapshot {
    fn default() -> Self {
        Self {
            state: BackendLifecycleState::Stopped,
            port: None,
            managed_process: true,
            last_checked_at: None,
            health: None,
            error: None,
        }
    }
}

/// Connection info for the Rust native capability server, injected into Spring Boot's environment.
#[derive(Debug, Clone)]
pub struct NativeServerEndpoint {
    pub base_url: String,
    pub token: String,
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn deserializes_health_details_json() {
        let json = r#"{
            "status": "UP",
            "service": "desktop-automation-orchestrator",
            "version": "0.1.0",
            "timestamp": "2026-12-06T10:30:00Z"
        }"#;
        let parsed: HealthDetails = serde_json::from_str(json).expect("should parse health DTO");
        assert_eq!(parsed.status, "UP");
        assert_eq!(parsed.service, "desktop-automation-orchestrator");
    }
}
