use std::net::TcpListener;
use std::path::{Path, PathBuf};
use std::process::Stdio;
use std::sync::Arc;
use std::time::{Duration, SystemTime, UNIX_EPOCH};

use serde::{Deserialize, Serialize};
use tauri::{AppHandle, Emitter, Manager};
use tokio::process::{Child, Command};
use tokio::sync::Mutex;

pub const BACKEND_STATUS_CHANGED_EVENT: &str = "backend://status-changed";
const SESSION_TOKEN_HEADER: &str = "X-Session-Token";
const STARTUP_POLL_INTERVAL: Duration = Duration::from_millis(300);
const STEADY_POLL_INTERVAL: Duration = Duration::from_secs(5);
const STARTUP_TIMEOUT: Duration = Duration::from_secs(30);
const HEALTH_REQUEST_TIMEOUT: Duration = Duration::from_secs(2);

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum BackendLifecycleState {
    Starting,
    Healthy,
    Unhealthy,
    Stopped,
    Error,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct HealthDetails {
    pub status: String,
    pub service: String,
    pub version: String,
    pub timestamp: String,
}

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

#[derive(Default)]
struct BackendInner {
    snapshot: BackendStatusSnapshot,
    base_url: Option<String>,
    session_token: Option<String>,
    child: Option<Child>,
    generation: u64,
}

pub struct BackendManager {
    inner: Mutex<BackendInner>,
    http_client: reqwest::Client,
}

impl BackendManager {
    pub fn new() -> Self {
        let http_client = reqwest::Client::builder()
            .timeout(HEALTH_REQUEST_TIMEOUT)
            .build()
            .expect("failed to build HTTP client for backend health checks");

        Self {
            inner: Mutex::new(BackendInner::default()),
            http_client,
        }
    }

    pub async fn snapshot(&self) -> BackendStatusSnapshot {
        self.inner.lock().await.snapshot.clone()
    }

    pub async fn start_and_monitor(self: Arc<Self>, app: AppHandle) {
        if let Err(err) = self.start(&app).await {
            let snapshot = {
                let mut inner = self.inner.lock().await;
                inner.snapshot.state = BackendLifecycleState::Error;
                inner.snapshot.error = Some(err);
                inner.snapshot.clone()
            };
            let _ = app.emit(BACKEND_STATUS_CHANGED_EVENT, &snapshot);
            return;
        }

        let generation = self.inner.lock().await.generation;
        self.monitor_loop(app, generation).await;
    }

    pub async fn start(&self, app: &AppHandle) -> Result<(), String> {
        self.stop_child_only().await;

        let snapshot = if let Ok(dev_url) = std::env::var("ORCHESTRATOR_DEV_URL") {
            let (validated_url, port) = validate_loopback_dev_url(&dev_url)?;
            let token = std::env::var("ORCHESTRATOR_SESSION_TOKEN")
                .ok()
                .filter(|v| !v.trim().is_empty());

            let mut inner = self.inner.lock().await;
            inner.generation += 1;
            inner.base_url = Some(validated_url);
            inner.session_token = token;
            inner.child = None;
            inner.snapshot = BackendStatusSnapshot {
                state: BackendLifecycleState::Starting,
                port: Some(port),
                managed_process: false,
                last_checked_at: None,
                health: None,
                error: None,
            };
            inner.snapshot.clone()
        } else {
            let port = allocate_loopback_port()?;
            let token = generate_session_token()?;
            let jar_path = resolve_orchestrator_jar(app)?;
            let java_bin = resolve_java_binary();

            let mut command = Command::new(&java_bin);
            command
                .arg("-jar")
                .arg(&jar_path)
                .env("SERVER_ADDRESS", "127.0.0.1")
                .env("SERVER_PORT", port.to_string())
                .env("ORCHESTRATOR_SESSION_TOKEN", &token)
                .env("ORCHESTRATOR_REQUIRE_SESSION_TOKEN", "true")
                .stdin(Stdio::null())
                .stdout(Stdio::inherit())
                .stderr(Stdio::inherit())
                .kill_on_drop(true);

            let child = command.spawn().map_err(|err| {
                format!(
                    "Failed to launch orchestrator backend using '{}' and '{}': {}",
                    java_bin.display(),
                    jar_path.display(),
                    err
                )
            })?;

            let mut inner = self.inner.lock().await;
            inner.generation += 1;
            inner.base_url = Some(format!("http://127.0.0.1:{port}"));
            inner.session_token = Some(token);
            inner.child = Some(child);
            inner.snapshot = BackendStatusSnapshot {
                state: BackendLifecycleState::Starting,
                port: Some(port),
                managed_process: true,
                last_checked_at: None,
                health: None,
                error: None,
            };
            inner.snapshot.clone()
        };

        let _ = app.emit(BACKEND_STATUS_CHANGED_EVENT, &snapshot);
        Ok(())
    }

    pub async fn restart(
        self: &Arc<Self>,
        app: &AppHandle,
    ) -> Result<BackendStatusSnapshot, String> {
        self.start(app).await?;
        let generation = self.inner.lock().await.generation;
        let manager = Arc::clone(self);
        let app_clone = app.clone();
        tauri::async_runtime::spawn(async move {
            manager.monitor_loop(app_clone, generation).await;
        });
        Ok(self.snapshot().await)
    }

    pub async fn stop(&self) {
        self.stop_child_only().await;
        let mut inner = self.inner.lock().await;
        inner.generation += 1;
        inner.snapshot.state = BackendLifecycleState::Stopped;
        inner.snapshot.error = None;
    }

    async fn stop_child_only(&self) {
        let child_opt = {
            let mut inner = self.inner.lock().await;
            inner.child.take()
        };

        if let Some(mut child) = child_opt {
            if let Ok(None) = child.try_wait() {
                let _ = child.start_kill();
                let _ = tokio::time::timeout(Duration::from_secs(3), child.wait()).await;
            }
        }
    }

    pub async fn check_health(&self, app: &AppHandle) -> BackendStatusSnapshot {
        let (base_url, session_token, exited_status) = {
            let mut inner = self.inner.lock().await;
            let exited = if let Some(child) = inner.child.as_mut() {
                match child.try_wait() {
                    Ok(Some(status)) => {
                        Some(format!("Orchestrator exited unexpectedly ({status})"))
                    }
                    Ok(None) => None,
                    Err(err) => Some(format!("Failed to inspect orchestrator process: {err}")),
                }
            } else {
                None
            };
            (inner.base_url.clone(), inner.session_token.clone(), exited)
        };

        let checked_at = current_utc_timestamp();

        let (next_state, health, error) = if let Some(exit_err) = exited_status {
            (BackendLifecycleState::Error, None, Some(exit_err))
        } else if let Some(url) = base_url {
            let health_url = format!("{url}/api/v1/health");
            let mut request = self.http_client.get(health_url);
            if let Some(token) = session_token {
                request = request.header(SESSION_TOKEN_HEADER, token);
            }

            match request.send().await {
                Ok(response) if response.status().is_success() => {
                    match response.json::<HealthDetails>().await {
                        Ok(details) => (BackendLifecycleState::Healthy, Some(details), None),
                        Err(err) => (
                            BackendLifecycleState::Unhealthy,
                            None,
                            Some(format!("Invalid health payload from orchestrator: {err}")),
                        ),
                    }
                }
                Ok(response) => (
                    BackendLifecycleState::Unhealthy,
                    None,
                    Some(format!(
                        "Orchestrator health check returned HTTP {}",
                        response.status()
                    )),
                ),
                Err(err) => (
                    BackendLifecycleState::Unhealthy,
                    None,
                    Some(format!("Unable to reach orchestrator: {err}")),
                ),
            }
        } else {
            (
                BackendLifecycleState::Stopped,
                None,
                Some("Orchestrator URL is not configured".to_string()),
            )
        };

        let (changed, snapshot) = {
            let mut inner = self.inner.lock().await;
            let effective_state = if inner.snapshot.state == BackendLifecycleState::Starting
                && next_state == BackendLifecycleState::Unhealthy
            {
                BackendLifecycleState::Starting
            } else {
                next_state
            };

            let effective_error = if effective_state == BackendLifecycleState::Starting {
                None
            } else {
                error
            };

            let previous = inner.snapshot.clone();
            inner.snapshot.state = effective_state;
            inner.snapshot.last_checked_at = Some(checked_at);
            inner.snapshot.health = health;
            inner.snapshot.error = effective_error;

            let changed = previous.state != inner.snapshot.state
                || previous.error != inner.snapshot.error
                || previous.health != inner.snapshot.health;
            (changed, inner.snapshot.clone())
        };

        if changed {
            let _ = app.emit(BACKEND_STATUS_CHANGED_EVENT, &snapshot);
        }

        snapshot
    }

    async fn monitor_loop(self: Arc<Self>, app: AppHandle, expected_generation: u64) {
        let started_at = tokio::time::Instant::now();

        loop {
            {
                let inner = self.inner.lock().await;
                if inner.generation != expected_generation
                    || inner.snapshot.state == BackendLifecycleState::Stopped
                {
                    return;
                }
            }

            let snapshot = self.check_health(&app).await;
            if snapshot.state == BackendLifecycleState::Error {
                return;
            }

            if snapshot.state == BackendLifecycleState::Starting
                && started_at.elapsed() >= STARTUP_TIMEOUT
            {
                let timed_out = {
                    let mut inner = self.inner.lock().await;
                    if inner.generation != expected_generation {
                        return;
                    }
                    inner.snapshot.state = BackendLifecycleState::Unhealthy;
                    inner.snapshot.error = Some(
                        "Timed out waiting for orchestrator backend to become healthy.".to_string(),
                    );
                    inner.snapshot.clone()
                };
                let _ = app.emit(BACKEND_STATUS_CHANGED_EVENT, &timed_out);
            }

            let interval = if snapshot.state == BackendLifecycleState::Starting {
                STARTUP_POLL_INTERVAL
            } else {
                STEADY_POLL_INTERVAL
            };
            tokio::time::sleep(interval).await;
        }
    }
}

fn allocate_loopback_port() -> Result<u16, String> {
    let listener = TcpListener::bind("127.0.0.1:0")
        .map_err(|err| format!("Failed to allocate ephemeral loopback port: {err}"))?;
    let port = listener
        .local_addr()
        .map_err(|err| format!("Failed to inspect allocated port: {err}"))?
        .port();
    Ok(port)
}

fn generate_session_token() -> Result<String, String> {
    let mut bytes = [0u8; 32];
    getrandom::fill(&mut bytes)
        .map_err(|err| format!("Failed to generate session token: {err}"))?;
    Ok(bytes.iter().map(|b| format!("{b:02x}")).collect())
}

fn validate_loopback_dev_url(raw: &str) -> Result<(String, u16), String> {
    let parsed = reqwest::Url::parse(raw.trim())
        .map_err(|err| format!("Invalid ORCHESTRATOR_DEV_URL '{raw}': {err}"))?;

    if parsed.scheme() != "http" {
        return Err(format!(
            "ORCHESTRATOR_DEV_URL must use http:// on loopback, got '{}'",
            parsed.scheme()
        ));
    }

    let host = parsed.host_str().unwrap_or_default();
    if host != "127.0.0.1" && host != "localhost" && host != "::1" {
        return Err(format!(
            "ORCHESTRATOR_DEV_URL must target a loopback host, got '{host}'"
        ));
    }

    let port = parsed
        .port_or_known_default()
        .ok_or_else(|| "ORCHESTRATOR_DEV_URL is missing a port".to_string())?;
    let normalized = format!("http://{host}:{port}");
    Ok((normalized, port))
}

fn resolve_java_binary() -> PathBuf {
    if let Ok(java_home) = std::env::var("JAVA_HOME") {
        let candidate = PathBuf::from(java_home).join("bin").join("java");
        if candidate.is_file() {
            return candidate;
        }
    }

    let mac_temurin =
        PathBuf::from("/Library/Java/JavaVirtualMachines/temurin-25.jdk/Contents/Home/bin/java");
    if mac_temurin.is_file() {
        return mac_temurin;
    }

    PathBuf::from("java")
}

fn resolve_orchestrator_jar(app: &AppHandle) -> Result<PathBuf, String> {
    if let Ok(explicit) = std::env::var("ORCHESTRATOR_JAR_PATH") {
        let path = PathBuf::from(&explicit);
        if path.is_file() {
            return Ok(path);
        }
        return Err(format!(
            "ORCHESTRATOR_JAR_PATH does not point to an existing JAR: {}",
            path.display()
        ));
    }

    if let Ok(resource_dir) = app.path().resource_dir() {
        let bundled = resource_dir.join("orchestrator.jar");
        if bundled.is_file() {
            return Ok(bundled);
        }
    }

    let manifest_dir = Path::new(env!("CARGO_MANIFEST_DIR"));
    let target_dir = manifest_dir.join("../../../services/orchestrator/target");
    if let Some(jar) = find_executable_jar_in(&target_dir) {
        return Ok(jar);
    }

    Err(format!(
        "Could not locate orchestrator JAR in '{}'. Run './scripts/orchestrator.sh build' first or set ORCHESTRATOR_DEV_URL.",
        target_dir.display()
    ))
}

fn find_executable_jar_in(dir: &Path) -> Option<PathBuf> {
    let entries = std::fs::read_dir(dir).ok()?;
    for entry in entries.flatten() {
        let path = entry.path();
        if !path.is_file() {
            continue;
        }
        let name = path.file_name()?.to_str()?;
        if name.starts_with("orchestrator-")
            && name.ends_with(".jar")
            && !name.ends_with(".jar.original")
        {
            return Some(path);
        }
    }
    None
}

fn current_utc_timestamp() -> String {
    let secs = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_secs())
        .unwrap_or(0);
    format_unix_seconds_utc(secs)
}

fn format_unix_seconds_utc(total_secs: u64) -> String {
    let days = (total_secs / 86_400) as i64;
    let rem = total_secs % 86_400;
    let hour = rem / 3_600;
    let minute = (rem % 3_600) / 60;
    let second = rem % 60;

    // Howard Hinnant civil-from-days conversion for UTC formatting without extra crates.
    let z = days + 719_468;
    let era = if z >= 0 { z } else { z - 146_096 } / 146_097;
    let doe = (z - era * 146_097) as u64;
    let yoe = (doe - doe / 1_460 + doe / 36_524 - doe / 146_096) / 365;
    let y = (yoe as i64) + era * 400;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153;
    let d = doy - (153 * mp + 2) / 5 + 1;
    let m = if mp < 10 { mp + 3 } else { mp - 9 };
    let year = y + if m <= 2 { 1 } else { 0 };

    format!("{year:04}-{m:02}-{d:02}T{hour:02}:{minute:02}:{second:02}Z")
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn allocates_non_zero_loopback_port() {
        let port = allocate_loopback_port().expect("should allocate port");
        assert!(port > 0);
    }

    #[test]
    fn generates_distinct_64_char_hex_tokens() {
        let first = generate_session_token().expect("token 1");
        let second = generate_session_token().expect("token 2");
        assert_eq!(first.len(), 64);
        assert_eq!(second.len(), 64);
        assert_ne!(first, second);
        assert!(first.chars().all(|c| c.is_ascii_hexdigit()));
    }

    #[test]
    fn accepts_loopback_dev_url_and_rejects_external_host() {
        let (url, port) =
            validate_loopback_dev_url("http://127.0.0.1:18080/").expect("loopback should pass");
        assert_eq!(url, "http://127.0.0.1:18080");
        assert_eq!(port, 18080);

        assert!(validate_loopback_dev_url("http://0.0.0.0:8080").is_err());
        assert!(validate_loopback_dev_url("http://example.com:8080").is_err());
        assert!(validate_loopback_dev_url("https://127.0.0.1:8080").is_err());
    }

    #[test]
    fn formats_unix_epoch_and_known_utc_timestamp() {
        assert_eq!(format_unix_seconds_utc(0), "1970-01-01T00:00:00Z");
        assert_eq!(
            format_unix_seconds_utc(1_796_553_000),
            "2026-12-06T10:30:00Z"
        );
    }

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
