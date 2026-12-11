use std::time::Duration;

use crate::features::backend::models::HealthDetails;

const SESSION_TOKEN_HEADER: &str = "X-Session-Token";
const REQUEST_TIMEOUT: Duration = Duration::from_secs(2);

/// Authenticated loopback HTTP client for calling the local Spring Boot orchestrator.
///
/// The per-launch `X-Session-Token` stays strictly inside Rust and is never exposed to the
/// React WebView.
pub struct OrchestratorHttpClient {
    client: reqwest::Client,
}

impl Default for OrchestratorHttpClient {
    fn default() -> Self {
        Self::new()
    }
}

impl OrchestratorHttpClient {
    pub fn new() -> Self {
        let client = reqwest::Client::builder()
            .timeout(REQUEST_TIMEOUT)
            .build()
            .expect("failed to build HTTP client for orchestrator communication");
        Self { client }
    }

    /// Calls `GET /api/v1/health` on the local orchestrator.
    pub async fn fetch_health(
        &self,
        base_url: &str,
        session_token: Option<&str>,
    ) -> Result<HealthDetails, String> {
        let mut request = self.client.get(format!("{base_url}/api/v1/health"));
        if let Some(token) = session_token {
            request = request.header(SESSION_TOKEN_HEADER, token);
        }

        let response = request
            .send()
            .await
            .map_err(|err| format!("Unable to reach orchestrator: {err}"))?;

        if !response.status().is_success() {
            return Err(format!(
                "Orchestrator health check returned HTTP {}",
                response.status()
            ));
        }

        response
            .json::<HealthDetails>()
            .await
            .map_err(|err| format!("Invalid health payload from orchestrator: {err}"))
    }

    /// Calls `GET /api/v1/engine/status` on the local orchestrator to retrieve read-only
    /// desktop execution engine readiness (OS permissions, capabilities, and control-lock state).
    pub async fn fetch_engine_status(
        &self,
        base_url: &str,
        session_token: Option<&str>,
    ) -> Result<serde_json::Value, String> {
        let mut request = self.client.get(format!("{base_url}/api/v1/engine/status"));
        if let Some(token) = session_token {
            request = request.header(SESSION_TOKEN_HEADER, token);
        }

        let response = request
            .send()
            .await
            .map_err(|err| format!("Failed to fetch engine status from orchestrator: {err}"))?;

        if !response.status().is_success() {
            return Err(format!(
                "Orchestrator returned HTTP {} for engine status.",
                response.status()
            ));
        }

        response
            .json::<serde_json::Value>()
            .await
            .map_err(|err| format!("Invalid engine status payload: {err}"))
    }
}
