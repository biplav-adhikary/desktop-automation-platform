mod accessibility;
mod element_cache;
mod filesystem;
mod observation;
mod visual;

use std::sync::Arc;
use std::time::{Duration, Instant};

use serde::de::DeserializeOwned;
use serde_json::Value;
use tokio::sync::Mutex;

use crate::catalog::{capability_catalog, strategy_for_capability};
use crate::contract::{
    CapabilityDescriptor, CapabilityError, CapabilityErrorCode, CapabilityInvokeRequest,
    CapabilityInvokeResponse, ElementFingerprint, ResponseStatus, WindowDescriptor,
};
use crate::dispatcher::element_cache::ElementCache;
use crate::lock::ControlLockManager;
use crate::platform::{default_platform_adapter, PlatformAdapter};

/// Normalized return tuple from each feature handler: `(result_json, optional_evidence, is_untrusted)`.
pub(crate) type DispatchResult = Result<(Value, Option<Value>, bool), CapabilityError>;

const DEFAULT_CAPABILITY_TIMEOUT_MS: u64 = 10_000;
const MAX_CAPABILITY_TIMEOUT_MS: u64 = 60_000;

/// Central router for native capability invocations coming from the Axum HTTP server.
///
/// Comparable to a Spring application-layer facade: it delegates each capability family to
/// its focused feature handler (`observation`, `accessibility`, `visual`, `filesystem`),
/// enforces timeouts, manages the session `ElementCache`, and owns the `ControlLockManager`.
pub struct CapabilityDispatcher {
    adapter: Arc<dyn PlatformAdapter>,
    control_lock: Arc<ControlLockManager>,
    element_cache: Mutex<ElementCache>,
}

impl CapabilityDispatcher {
    pub fn new_default() -> Self {
        Self::with_adapter(default_platform_adapter())
    }

    pub fn with_adapter(adapter: Arc<dyn PlatformAdapter>) -> Self {
        Self {
            adapter,
            control_lock: Arc::new(ControlLockManager::new()),
            element_cache: Mutex::new(ElementCache::default()),
        }
    }

    pub fn control_lock(&self) -> &Arc<ControlLockManager> {
        &self.control_lock
    }

    pub fn catalog(&self) -> Vec<CapabilityDescriptor> {
        capability_catalog()
    }

    pub async fn invoke(&self, req: CapabilityInvokeRequest) -> CapabilityInvokeResponse {
        let started = Instant::now();
        let strategy = strategy_for_capability(&req.capability_id);
        let outcome = self.route_request(&req).await;
        let duration_ms = started.elapsed().as_millis() as u64;

        match outcome {
            Ok((result, evidence, untrusted)) => CapabilityInvokeResponse {
                request_id: req.request_id,
                status: ResponseStatus::Ok,
                strategy,
                duration_ms,
                untrusted_data: untrusted,
                result: Some(result),
                evidence,
                error: None,
            },
            Err(error) => CapabilityInvokeResponse {
                request_id: req.request_id,
                status: ResponseStatus::Error,
                strategy,
                duration_ms,
                untrusted_data: false,
                result: None,
                evidence: None,
                error: Some(error),
            },
        }
    }

    async fn route_request(&self, req: &CapabilityInvokeRequest) -> DispatchResult {
        if let Some(res) = observation::handle(self, req).await {
            return res;
        }
        if let Some(res) = accessibility::handle(self, req).await {
            return res;
        }
        if let Some(res) = visual::handle(self, req).await {
            return res;
        }
        if let Some(res) = filesystem::handle(self, req).await {
            return res;
        }

        Err(CapabilityError {
            code: CapabilityErrorCode::InvalidRequest,
            message: format!("Unknown capability '{}'.", req.capability_id),
            retryable: false,
            recovery_hint: None,
        })
    }

    pub(crate) async fn cache_elements(&self, items: Vec<(String, ElementFingerprint)>) {
        self.element_cache.lock().await.insert_batch(items);
    }

    pub(crate) async fn get_cached_element(&self, element_ref: &str) -> Option<ElementFingerprint> {
        self.element_cache.lock().await.get(element_ref)
    }

    /// Runs a blocking OS call on Tokio's blocking thread pool with a bounded timeout,
    /// keeping Axum's async worker threads responsive and failing with `TIMEOUT` if stalled.
    pub(crate) async fn run_blocking<F, T>(
        &self,
        timeout_ms: Option<u64>,
        f: F,
    ) -> Result<T, CapabilityError>
    where
        F: FnOnce(&dyn PlatformAdapter) -> Result<T, CapabilityError> + Send + 'static,
        T: Send + 'static,
    {
        let effective_ms = timeout_ms
            .unwrap_or(DEFAULT_CAPABILITY_TIMEOUT_MS)
            .clamp(50, MAX_CAPABILITY_TIMEOUT_MS);
        let adapter = Arc::clone(&self.adapter);
        let handle = tokio::task::spawn_blocking(move || f(adapter.as_ref()));

        match tokio::time::timeout(Duration::from_millis(effective_ms), handle).await {
            Ok(Ok(inner)) => inner,
            Ok(Err(join_err)) => Err(CapabilityError {
                code: CapabilityErrorCode::InternalError,
                message: format!("Native execution task failed: {join_err}"),
                retryable: false,
                recovery_hint: None,
            }),
            Err(_) => Err(CapabilityError {
                code: CapabilityErrorCode::Timeout,
                message: format!("Native capability timed out after {effective_ms}ms."),
                retryable: true,
                recovery_hint: None,
            }),
        }
    }
}

pub(crate) fn find_matching_window(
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
                message: format!("Window {wid} was not found."),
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

pub(crate) fn parse_args<T: DeserializeOwned>(value: &Value) -> Result<T, CapabilityError> {
    serde_json::from_value(value.clone())
        .map_err(|err| invalid_req(&format!("Invalid capability arguments: {err}")))
}

pub(crate) fn to_json<T: serde::Serialize>(value: T) -> Result<Value, CapabilityError> {
    serde_json::to_value(value).map_err(|err| CapabilityError {
        code: CapabilityErrorCode::InternalError,
        message: format!("Failed to serialize capability result: {err}"),
        retryable: false,
        recovery_hint: None,
    })
}

pub(crate) fn invalid_req(message: &str) -> CapabilityError {
    CapabilityError {
        code: CapabilityErrorCode::InvalidRequest,
        message: message.to_string(),
        retryable: false,
        recovery_hint: None,
    }
}

#[cfg(test)]
mod tests {
    use serde_json::json;

    use super::*;
    use crate::contract::InvocationScope;
    use crate::platform::mock::MockPlatformAdapter;

    fn req(capability_id: &str, arguments: Value) -> CapabilityInvokeRequest {
        CapabilityInvokeRequest {
            request_id: "req-1".to_string(),
            execution_id: "exec-1".to_string(),
            capability_id: capability_id.to_string(),
            lease_id: None,
            timeout_ms: None,
            scope: InvocationScope::default(),
            arguments,
        }
    }

    #[tokio::test]
    async fn inspects_and_interacts_with_mock_ax_tree_and_rejects_password_field() {
        let dispatcher = CapabilityDispatcher::with_adapter(Arc::new(MockPlatformAdapter::new()));

        let inspect = dispatcher
            .invoke(req(
                "native.ax.inspect@1",
                json!({ "windowId": 101, "maxDepth": 3 }),
            ))
            .await;
        assert_eq!(inspect.status, ResponseStatus::Ok);
        assert!(inspect.untrusted_data);

        let set_val = dispatcher
            .invoke(req(
                "native.ax.set_value@1",
                json!({
                    "selector": { "windowId": 101, "role": "AXTextField", "identifier": "notes-input" },
                    "value": "updated note"
                }),
            ))
            .await;
        assert_eq!(set_val.status, ResponseStatus::Ok);
        assert_eq!(
            set_val.evidence.unwrap()["observedValue"],
            json!("updated note")
        );

        let secret = dispatcher
            .invoke(req(
                "native.ax.set_value@1",
                json!({
                    "selector": { "windowId": 101, "role": "AXSecureTextField" },
                    "value": "hunter2"
                }),
            ))
            .await;
        assert_eq!(secret.status, ResponseStatus::Error);
        assert_eq!(
            secret.error.unwrap().code,
            CapabilityErrorCode::UnsafeTargetRejected
        );
    }

    #[tokio::test]
    async fn enforces_control_lock_for_visual_input_but_allows_independent_capture() {
        let dispatcher = CapabilityDispatcher::with_adapter(Arc::new(MockPlatformAdapter::new()));

        let shot = dispatcher
            .invoke(req("native.screen.capture@1", json!({ "windowId": 101 })))
            .await;
        assert_eq!(shot.status, ResponseStatus::Ok);

        let unlocked_click = dispatcher
            .invoke(req(
                "native.input.click@1",
                json!({ "x": 150.0, "y": 190.0 }),
            ))
            .await;
        assert_eq!(unlocked_click.status, ResponseStatus::Error);
        assert_eq!(
            unlocked_click.error.unwrap().code,
            CapabilityErrorCode::ControlLockRequired
        );

        let lock_res = dispatcher
            .invoke(req(
                "native.control_lock.acquire@1",
                json!({ "reason": "Test click" }),
            ))
            .await;
        let lease_id = lock_res.result.unwrap()["leaseId"]
            .as_str()
            .unwrap()
            .to_string();

        let mut click_req = req("native.input.click@1", json!({ "x": 150.0, "y": 190.0 }));
        click_req.lease_id = Some(lease_id.clone());
        assert_eq!(
            dispatcher.invoke(click_req).await.status,
            ResponseStatus::Ok
        );

        let mut rel_req = req("native.control_lock.release@1", json!({}));
        rel_req.lease_id = Some(lease_id);
        assert_eq!(dispatcher.invoke(rel_req).await.status, ResponseStatus::Ok);
    }

    #[tokio::test]
    async fn headless_fs_capabilities_enforce_canonical_scope() {
        let dispatcher = CapabilityDispatcher::with_adapter(Arc::new(MockPlatformAdapter::new()));
        let base = std::env::temp_dir().join("dap-dispatcher-fs-test");
        let _ = std::fs::remove_dir_all(&base);
        std::fs::create_dir_all(&base).unwrap();
        let src = base.join("a.txt");
        let dst = base.join("b.txt");
        std::fs::write(&src, b"hello").unwrap();

        let mut list_req = req(
            "native.fs.list@1",
            json!({ "path": base.to_string_lossy() }),
        );
        list_req.scope = InvocationScope {
            allowed_app_bundle_ids: vec![],
            allowed_paths: vec![base.to_string_lossy().to_string()],
        };
        assert_eq!(dispatcher.invoke(list_req).await.status, ResponseStatus::Ok);

        let mut move_req = req(
            "native.fs.move@1",
            json!({
                "sourcePath": src.to_string_lossy(),
                "destinationPath": dst.to_string_lossy(),
                "overwrite": false
            }),
        );
        move_req.scope = InvocationScope {
            allowed_app_bundle_ids: vec![],
            allowed_paths: vec![base.to_string_lossy().to_string()],
        };
        assert_eq!(dispatcher.invoke(move_req).await.status, ResponseStatus::Ok);
        assert!(dst.exists());

        let _ = std::fs::remove_dir_all(&base);
    }

    #[tokio::test]
    async fn returns_timeout_error_when_blocking_operation_exceeds_budget() {
        let dispatcher = CapabilityDispatcher::with_adapter(Arc::new(MockPlatformAdapter::new()));
        let err = dispatcher
            .run_blocking(Some(50), |_| {
                std::thread::sleep(Duration::from_millis(200));
                Ok(())
            })
            .await
            .expect_err("slow native call should time out");
        assert_eq!(err.code, CapabilityErrorCode::Timeout);
        assert!(err.retryable);
    }
}
