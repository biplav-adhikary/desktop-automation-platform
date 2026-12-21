use std::process::Stdio;
use std::sync::Arc;
use std::time::Duration;

use native_interaction::platform::ChildProcessGuard;
use tauri::{AppHandle, Emitter};
use tokio::process::{Child, ChildStdin, Command};
use tokio::sync::Mutex;

use crate::features::backend::client::OrchestratorHttpClient;
use crate::features::backend::config::{
    allocate_loopback_port, generate_session_token, resolve_orchestrator_launch_target,
    resolve_workflows_dir, validate_loopback_dev_url, OrchestratorLaunchTarget,
};
use crate::features::backend::models::{
    BackendLifecycleState, BackendStatusSnapshot, NativeServerEndpoint,
    BACKEND_STATUS_CHANGED_EVENT,
};
use crate::features::diagnostics::service::DiagnosticsService;
use crate::features::native_bridge::service::NativeBridgeService;
use crate::utils::time::current_utc_timestamp;

const STARTUP_POLL_INTERVAL: Duration = Duration::from_millis(300);
const STEADY_POLL_INTERVAL: Duration = Duration::from_secs(5);
const STARTUP_TIMEOUT: Duration = Duration::from_secs(30);

/// Internal mutable state protected by an async `Mutex` (similar to a synchronized service state in Java).
#[derive(Default)]
struct BackendRuntimeState {
    snapshot: BackendStatusSnapshot,
    base_url: Option<String>,
    session_token: Option<String>,
    native_endpoint: Option<NativeServerEndpoint>,
    child: Option<Child>,
    /// Kept open for the lifetime of the managed orchestrator; closing/dropping it (including on
    /// sudden host crash) causes an immediate stdin EOF that triggers orchestrator self-shutdown.
    child_stdin: Option<ChildStdin>,
    /// OS-level child process lifetime guard (Win32 Job Object with KILL_ON_JOB_CLOSE on Windows).
    child_guard: Option<ChildProcessGuard>,
    /// Incremented on every start/stop so stale background health-polling tasks exit cleanly.
    generation: u64,
}

/// Manages the local Spring Boot orchestrator process lifecycle and continuous health monitoring.
pub struct BackendLifecycleService {
    state: Mutex<BackendRuntimeState>,
    http_client: OrchestratorHttpClient,
    native_bridge: Arc<NativeBridgeService>,
    diagnostics: Arc<DiagnosticsService>,
}

impl BackendLifecycleService {
    pub fn new(
        native_bridge: Arc<NativeBridgeService>,
        diagnostics: Arc<DiagnosticsService>,
    ) -> Self {
        Self {
            state: Mutex::new(BackendRuntimeState::default()),
            http_client: OrchestratorHttpClient::new(),
            native_bridge,
            diagnostics,
        }
    }

    /// Registers the running Rust native capability server details so they are injected into
    /// Spring Boot's environment variables on startup.
    pub async fn set_native_endpoint(&self, endpoint: NativeServerEndpoint) {
        self.state.lock().await.native_endpoint = Some(endpoint);
    }

    pub async fn snapshot(&self) -> BackendStatusSnapshot {
        self.state.lock().await.snapshot.clone()
    }

    pub async fn fetch_engine_status(&self) -> Result<serde_json::Value, String> {
        let (base_url, session_token) = {
            let state = self.state.lock().await;
            (state.base_url.clone(), state.session_token.clone())
        };

        let url = base_url.ok_or_else(|| "Orchestrator URL is not configured yet.".to_string())?;
        self.http_client
            .fetch_engine_status(&url, session_token.as_deref())
            .await
    }

    /// Forwards an authenticated REST request to the Spring Boot orchestrator on behalf of UI commands.
    pub async fn relay_request(
        &self,
        method: reqwest::Method,
        path: &str,
        body: Option<&serde_json::Value>,
    ) -> Result<serde_json::Value, String> {
        let (base_url, session_token) = {
            let state = self.state.lock().await;
            (state.base_url.clone(), state.session_token.clone())
        };

        let url = base_url.ok_or_else(|| "Orchestrator URL is not configured yet.".to_string())?;
        self.http_client
            .request_json(method, &url, path, session_token.as_deref(), body)
            .await
    }

    /// Updates the running orchestrator's log level live via `PUT /api/v1/system/logging`
    /// without restarting the process.
    pub async fn sync_logging_level(&self, diagnostic_enabled: bool) {
        let payload = serde_json::json!({
            "diagnosticLoggingEnabled": diagnostic_enabled,
        });
        if let Err(err) = self
            .relay_request(
                reqwest::Method::PUT,
                "/api/v1/system/logging",
                Some(&payload),
            )
            .await
        {
            self.diagnostics.log_warn(
                "backend",
                &format!("Unable to sync live orchestrator log level yet: {err}"),
            );
        }
    }

    /// Starts the backend (or attaches in dev mode) and spawns the background health monitor loop.
    pub async fn start_and_monitor(self: Arc<Self>, app: AppHandle) {
        if let Err(err) = self.start(&app).await {
            self.diagnostics
                .log_error("backend", &format!("Failed to start orchestrator: {err}"));
            let snapshot = {
                let mut state = self.state.lock().await;
                state.snapshot.state = BackendLifecycleState::Error;
                state.snapshot.error = Some(err);
                state.snapshot.clone()
            };
            let _ = app.emit(BACKEND_STATUS_CHANGED_EVENT, &snapshot);
            return;
        }

        let generation = self.state.lock().await.generation;
        self.monitor_loop(app, generation).await;
    }

    pub async fn start(&self, app: &AppHandle) -> Result<(), String> {
        self.stop_child_process().await;

        let native_endpoint = self.state.lock().await.native_endpoint.clone();
        let snapshot = if let Ok(dev_url) = std::env::var("ORCHESTRATOR_DEV_URL") {
            self.attach_external_dev_backend(&dev_url).await?
        } else {
            self.spawn_managed_backend(app, native_endpoint.as_ref())
                .await?
        };

        let _ = app.emit(BACKEND_STATUS_CHANGED_EVENT, &snapshot);
        Ok(())
    }

    pub async fn restart(
        self: &Arc<Self>,
        app: &AppHandle,
    ) -> Result<BackendStatusSnapshot, String> {
        self.start(app).await?;
        let generation = self.state.lock().await.generation;
        let service = Arc::clone(self);
        let app_clone = app.clone();
        tauri::async_runtime::spawn(async move {
            service.monitor_loop(app_clone, generation).await;
        });
        Ok(self.snapshot().await)
    }

    pub async fn stop(&self) {
        self.stop_child_process().await;
        // Release any active exclusive desktop control lease if the orchestrator was holding one.
        self.native_bridge.clear_control_lock().await;

        let mut state = self.state.lock().await;
        state.generation += 1;
        state.snapshot.state = BackendLifecycleState::Stopped;
        state.snapshot.error = None;
    }

    /// Performs a single health probe against `/api/v1/health` and emits a UI event on transitions.
    pub async fn check_health(&self, app: &AppHandle) -> BackendStatusSnapshot {
        let (base_url, session_token, exited_error) = {
            let mut state = self.state.lock().await;
            let exited = inspect_child_exit(state.child.as_mut());
            (state.base_url.clone(), state.session_token.clone(), exited)
        };

        if exited_error.is_some() {
            // If the orchestrator crashed while holding exclusive desktop control, release it immediately.
            self.native_bridge.clear_control_lock().await;
        }

        let checked_at = current_utc_timestamp();
        let (next_state, health, error) = if let Some(exit_err) = exited_error {
            (BackendLifecycleState::Error, None, Some(exit_err))
        } else if let Some(url) = base_url {
            match self
                .http_client
                .fetch_health(&url, session_token.as_deref())
                .await
            {
                Ok(details) => (BackendLifecycleState::Healthy, Some(details), None),
                Err(err) => (BackendLifecycleState::Unhealthy, None, Some(err)),
            }
        } else {
            (
                BackendLifecycleState::Stopped,
                None,
                Some("Orchestrator URL is not configured".to_string()),
            )
        };

        let (changed, snapshot) = {
            let mut state = self.state.lock().await;
            // While starting up, transient connection refusals keep the UI state as `Starting`.
            let effective_state = if state.snapshot.state == BackendLifecycleState::Starting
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

            let previous = state.snapshot.clone();
            state.snapshot.state = effective_state;
            state.snapshot.last_checked_at = Some(checked_at);
            state.snapshot.health = health;
            state.snapshot.error = effective_error;

            let changed = previous.state != state.snapshot.state
                || previous.error != state.snapshot.error
                || previous.health != state.snapshot.health;
            (changed, state.snapshot.clone())
        };

        if changed {
            match snapshot.state {
                BackendLifecycleState::Healthy => {
                    self.diagnostics
                        .log_info("backend", "Orchestrator backend is healthy.");
                }
                BackendLifecycleState::Error | BackendLifecycleState::Unhealthy => {
                    if let Some(err) = snapshot.error.as_deref() {
                        self.diagnostics.log_error(
                            "backend",
                            &format!("Orchestrator health state {:?}: {err}", snapshot.state),
                        );
                    }
                }
                _ => {}
            }
            let _ = app.emit(BACKEND_STATUS_CHANGED_EVENT, &snapshot);
        }

        snapshot
    }

    async fn attach_external_dev_backend(
        &self,
        dev_url: &str,
    ) -> Result<BackendStatusSnapshot, String> {
        let (validated_url, port) = validate_loopback_dev_url(dev_url)?;
        let token = std::env::var("ORCHESTRATOR_SESSION_TOKEN")
            .ok()
            .filter(|v| !v.trim().is_empty());

        let mut state = self.state.lock().await;
        state.generation += 1;
        state.base_url = Some(validated_url);
        state.session_token = token;
        state.child = None;
        state.child_stdin = None;
        state.child_guard = None;
        state.snapshot = BackendStatusSnapshot {
            state: BackendLifecycleState::Starting,
            port: Some(port),
            managed_process: false,
            last_checked_at: None,
            health: None,
            error: None,
        };
        Ok(state.snapshot.clone())
    }

    async fn spawn_managed_backend(
        &self,
        app: &AppHandle,
        native_endpoint: Option<&NativeServerEndpoint>,
    ) -> Result<BackendStatusSnapshot, String> {
        let port = allocate_loopback_port()?;
        let session_token = generate_session_token()?;
        let launch_target = resolve_orchestrator_launch_target(app)?;

        let (mut command, launch_description) = match &launch_target {
            OrchestratorLaunchTarget::NativeBinary(bin_path) => (
                Command::new(bin_path),
                format!("native binary '{}'", bin_path.display()),
            ),
            OrchestratorLaunchTarget::JvmJar { java, jar } => {
                let mut cmd = Command::new(java);
                cmd.arg("-jar").arg(jar);
                (
                    cmd,
                    format!("JVM '{}' with '{}'", java.display(), jar.display()),
                )
            }
        };

        let diagnostic_enabled = self.diagnostics.is_diagnostic_enabled();
        let (root_level, app_level) = if diagnostic_enabled {
            ("INFO", "DEBUG")
        } else {
            ("WARN", "WARN")
        };

        // Secrets, ports, and logging configuration are passed via environment variables,
        // never CLI arguments.
        command
            .env("SERVER_ADDRESS", "127.0.0.1")
            .env("SERVER_PORT", port.to_string())
            .env("ORCHESTRATOR_SESSION_TOKEN", &session_token)
            .env("ORCHESTRATOR_REQUIRE_SESSION_TOKEN", "true")
            .env("ORCHESTRATOR_BANNER_MODE", "off")
            .env(
                "ORCHESTRATOR_LOG_FILE",
                self.diagnostics.orchestrator_log_file(),
            )
            .env("ORCHESTRATOR_LOG_LEVEL_ROOT", root_level)
            .env("ORCHESTRATOR_LOG_LEVEL_APP", app_level)
            .env("ORCHESTRATOR_PARENT_PID", std::process::id().to_string())
            .env("ORCHESTRATOR_WATCH_PARENT_STDIN", "true");

        if let Some(workflows_dir) = resolve_workflows_dir(app) {
            command.env("ORCHESTRATOR_WORKFLOWS_DIR", workflows_dir);
        }

        if let Some(native) = native_endpoint {
            command
                .env("ORCHESTRATOR_NATIVE_URL", &native.base_url)
                .env("ORCHESTRATOR_NATIVE_TOKEN", &native.token);
        }

        command.stdin(Stdio::piped()).kill_on_drop(true);
        configure_child_stdio(&mut command, &self.diagnostics);

        self.diagnostics.log_info(
            "backend",
            &format!(
                "Launching orchestrator ({launch_description}) on 127.0.0.1:{port} (root={root_level}, app={app_level})"
            ),
        );

        let mut child = command.spawn().map_err(|err| {
            format!("Failed to launch orchestrator backend using {launch_description}: {err}")
        })?;
        let child_stdin = child.stdin.take();
        let child_guard = match child.id() {
            Some(pid) => match ChildProcessGuard::attach(pid) {
                Ok(guard) => Some(guard),
                Err(err) => {
                    self.diagnostics.log_warn(
                        "backend",
                        &format!(
                            "Could not attach OS child process guard to orchestrator PID {pid} (parent-death stdin/PID watchdog remains active): {err}"
                        ),
                    );
                    None
                }
            },
            None => None,
        };

        let mut state = self.state.lock().await;
        state.generation += 1;
        state.base_url = Some(format!("http://127.0.0.1:{port}"));
        state.session_token = Some(session_token);
        state.child = Some(child);
        state.child_stdin = child_stdin;
        state.child_guard = child_guard;
        state.snapshot = BackendStatusSnapshot {
            state: BackendLifecycleState::Starting,
            port: Some(port),
            managed_process: true,
            last_checked_at: None,
            health: None,
            error: None,
        };
        Ok(state.snapshot.clone())
    }

    async fn stop_child_process(&self) {
        let (child_opt, child_stdin, _child_guard) = {
            let mut state = self.state.lock().await;
            (
                state.child.take(),
                state.child_stdin.take(),
                state.child_guard.take(),
            )
        };
        // Close the parent-death stdin pipe first so the orchestrator can start shutting down immediately.
        drop(child_stdin);

        if let Some(mut child) = child_opt {
            if let Ok(None) = child.try_wait() {
                let _ = child.start_kill();
                let _ = tokio::time::timeout(Duration::from_secs(3), child.wait()).await;
            }
        }
        // `_child_guard` drops here at the end of scope, closing the Windows Job Object last.
    }

    async fn monitor_loop(self: Arc<Self>, app: AppHandle, expected_generation: u64) {
        let started_at = tokio::time::Instant::now();

        loop {
            {
                let state = self.state.lock().await;
                if state.generation != expected_generation
                    || state.snapshot.state == BackendLifecycleState::Stopped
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
                    let mut state = self.state.lock().await;
                    if state.generation != expected_generation {
                        return;
                    }
                    state.snapshot.state = BackendLifecycleState::Unhealthy;
                    state.snapshot.error = Some(
                        "Timed out waiting for orchestrator backend to become healthy.".to_string(),
                    );
                    state.snapshot.clone()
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

fn configure_child_stdio(command: &mut Command, diagnostics: &DiagnosticsService) {
    #[cfg(debug_assertions)]
    {
        let _ = diagnostics;
        // In local development, mirror output to the dev terminal while Logback also writes
        // rolling files to the platform logs directory.
        command.stdout(Stdio::inherit()).stderr(Stdio::inherit());
    }

    #[cfg(not(debug_assertions))]
    {
        // In packaged release builds, silence stdout (Logback writes directly to orchestrator.log)
        // and capture raw stderr to orchestrator-stderr.log so fatal crashes are never lost.
        let _ = std::fs::create_dir_all(diagnostics.logs_dir());
        let stderr_stdio = std::fs::OpenOptions::new()
            .create(true)
            .append(true)
            .open(diagnostics.orchestrator_stderr_file())
            .map(Stdio::from)
            .unwrap_or_else(|_| Stdio::null());
        command.stdout(Stdio::null()).stderr(stderr_stdio);

        #[cfg(windows)]
        {
            // Prevent Windows from flashing a console window for the background orchestrator.exe.
            const CREATE_NO_WINDOW: u32 = 0x0800_0000;
            command.creation_flags(CREATE_NO_WINDOW);
        }
    }
}

fn inspect_child_exit(child: Option<&mut Child>) -> Option<String> {
    let child = child?;
    match child.try_wait() {
        Ok(Some(status)) => Some(format!("Orchestrator exited unexpectedly ({status})")),
        Ok(None) => None,
        Err(err) => Some(format!("Failed to inspect orchestrator process: {err}")),
    }
}
