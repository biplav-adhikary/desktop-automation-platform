use std::time::Duration;

use reqwest::Method;

use crate::features::backend::models::HealthDetails;

const SESSION_TOKEN_HEADER: &str = "X-Session-Token";
const HEALTH_TIMEOUT: Duration = Duration::from_secs(2);
const API_REQUEST_TIMEOUT: Duration = Duration::from_secs(30);

/// Authenticated loopback HTTP client for calling the local Spring Boot orchestrator.
///
/// The per-launch `X-Session-Token` stays strictly inside Rust and is never exposed to the
/// React WebView.
pub struct OrchestratorHttpClient {
    health_client: reqwest::Client,
    api_client: reqwest::Client,
}

impl Default for OrchestratorHttpClient {
    fn default() -> Self {
        Self::new()
    }
}

impl OrchestratorHttpClient {
    pub fn new() -> Self {
        let health_client = reqwest::Client::builder()
            .timeout(HEALTH_TIMEOUT)
            .build()
            .expect("failed to build health HTTP client for orchestrator communication");
        let api_client = reqwest::Client::builder()
            .timeout(API_REQUEST_TIMEOUT)
            .build()
            .expect("failed to build API HTTP client for orchestrator communication");
        Self {
            health_client,
            api_client,
        }
    }

    /// Calls `GET /api/v1/health` on the local orchestrator.
    pub async fn fetch_health(
        &self,
        base_url: &str,
        session_token: Option<&str>,
    ) -> Result<HealthDetails, String> {
        let mut request = self.health_client.get(format!("{base_url}/api/v1/health"));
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

    /// Calls `GET /api/v1/engine/status` on the local orchestrator.
    pub async fn fetch_engine_status(
        &self,
        base_url: &str,
        session_token: Option<&str>,
    ) -> Result<serde_json::Value, String> {
        self.request_json(
            Method::GET,
            base_url,
            "/api/v1/engine/status",
            session_token,
            None,
        )
        .await
    }

    /// Mediates an authenticated JSON request to a client-agnostic orchestrator API route.
    pub async fn request_json(
        &self,
        method: Method,
        base_url: &str,
        path: &str,
        session_token: Option<&str>,
        body: Option<&serde_json::Value>,
    ) -> Result<serde_json::Value, String> {
        let url = format!("{base_url}{path}");
        let mut request = self.api_client.request(method, &url);
        if let Some(token) = session_token {
            request = request.header(SESSION_TOKEN_HEADER, token);
        }
        if let Some(payload) = body {
            request = request.json(payload);
        }

        let response = request
            .send()
            .await
            .map_err(|err| format!("Failed to reach orchestrator ({path}): {err}"))?;

        let status = response.status();
        let raw_body = response
            .text()
            .await
            .map_err(|err| format!("Failed to read orchestrator response ({path}): {err}"))?;

        if !status.is_success() {
            if let Ok(err_json) = serde_json::from_str::<serde_json::Value>(&raw_body) {
                if let Some(msg) = err_json.get("message").and_then(|v| v.as_str()) {
                    let code = err_json
                        .get("code")
                        .and_then(|v| v.as_str())
                        .unwrap_or("ERROR");
                    return Err(format!("{code}: {msg}"));
                }
            }
            return Err(format!("Orchestrator returned HTTP {status} for {path}."));
        }

        if raw_body.trim().is_empty() {
            return Ok(serde_json::Value::Null);
        }

        serde_json::from_str(&raw_body)
            .map_err(|err| format!("Invalid JSON response from orchestrator ({path}): {err}"))
    }
}
