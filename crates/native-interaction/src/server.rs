use std::collections::HashMap;
use std::net::SocketAddr;
use std::sync::Arc;

use axum::body::Body;
use axum::extract::State;
use axum::http::{header, Request, StatusCode};
use axum::middleware::{self, Next};
use axum::response::{IntoResponse, Response};
use axum::routing::{get, post};
use axum::{Json, Router};
use serde::{Deserialize, Serialize};
use serde_json::json;
use tokio::net::TcpListener;
use tokio::sync::oneshot;

use crate::contract::{CapabilityError, CapabilityErrorCode, CapabilityInvokeRequest};
use crate::dispatcher::CapabilityDispatcher;
use crate::scope::constant_time_eq;
use crate::secrets::{default_secret_store, SecretStore};

pub const NATIVE_TOKEN_HEADER: &str = "x-native-token";

#[derive(Clone)]
struct ServerState {
    dispatcher: Arc<CapabilityDispatcher>,
    secret_store: Arc<dyn SecretStore>,
    native_token: String,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
struct SecretResolveRequest {
    secret_ref: String,
}

#[derive(Debug, Serialize)]
#[serde(rename_all = "camelCase")]
struct SecretResolveResponse {
    present: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    value: Option<String>,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
struct SecretStatusRequest {
    secret_refs: Vec<String>,
}

#[derive(Debug, Serialize)]
#[serde(rename_all = "camelCase")]
struct SecretStatusResponse {
    statuses: HashMap<String, bool>,
}

pub struct NativeServerHandle {
    pub base_url: String,
    pub port: u16,
    pub native_token: String,
    pub dispatcher: Arc<CapabilityDispatcher>,
    pub secret_store: Arc<dyn SecretStore>,
    shutdown_tx: Option<oneshot::Sender<()>>,
}

impl NativeServerHandle {
    pub async fn start_loopback(dispatcher: Arc<CapabilityDispatcher>) -> Result<Self, String> {
        Self::start_loopback_with_secrets(dispatcher, default_secret_store()).await
    }

    pub async fn start_loopback_with_secrets(
        dispatcher: Arc<CapabilityDispatcher>,
        secret_store: Arc<dyn SecretStore>,
    ) -> Result<Self, String> {
        let native_token = generate_native_token()?;
        let listener = TcpListener::bind("127.0.0.1:0").await.map_err(|err| {
            format!("Failed to bind native capability server on 127.0.0.1: {err}")
        })?;
        let addr: SocketAddr = listener
            .local_addr()
            .map_err(|err| format!("Failed to read native server address: {err}"))?;
        let port = addr.port();
        let base_url = format!("http://127.0.0.1:{port}");

        let state = ServerState {
            dispatcher: Arc::clone(&dispatcher),
            secret_store: Arc::clone(&secret_store),
            native_token: native_token.clone(),
        };

        let app = build_router(state);
        let (shutdown_tx, shutdown_rx) = oneshot::channel::<()>();

        tokio::spawn(async move {
            let server = axum::serve(listener, app).with_graceful_shutdown(async move {
                let _ = shutdown_rx.await;
            });
            let _ = server.await;
        });

        Ok(Self {
            base_url,
            port,
            native_token,
            dispatcher,
            secret_store,
            shutdown_tx: Some(shutdown_tx),
        })
    }

    pub fn shutdown(&mut self) {
        if let Some(tx) = self.shutdown_tx.take() {
            let _ = tx.send(());
        }
    }
}

impl Drop for NativeServerHandle {
    fn drop(&mut self) {
        self.shutdown();
    }
}

fn build_router(state: ServerState) -> Router {
    Router::new()
        .route("/native/v1/health", get(health_handler))
        .route("/native/v1/capabilities", get(list_capabilities_handler))
        .route("/native/v1/capabilities/invoke", post(invoke_handler))
        // Internal-only secret resolution routes for the Spring Boot orchestrator.
        // Intentionally excluded from `/native/v1/capabilities` so workflows/LLMs cannot invoke them.
        .route("/native/v1/secrets/resolve", post(resolve_secret_handler))
        .route("/native/v1/secrets/status", post(secret_status_handler))
        .layer(middleware::from_fn_with_state(
            state.clone(),
            auth_middleware,
        ))
        .with_state(state)
}

async fn auth_middleware(
    State(state): State<ServerState>,
    req: Request<Body>,
    next: Next,
) -> Response {
    if req.headers().contains_key(header::ORIGIN) {
        return error_response(
            StatusCode::FORBIDDEN,
            CapabilityErrorCode::Unauthorized,
            "Browser/WebView origins are not permitted to call the native capability server.",
        );
    }

    let provided = req
        .headers()
        .get(NATIVE_TOKEN_HEADER)
        .and_then(|v| v.to_str().ok());

    let Some(token) = provided else {
        return error_response(
            StatusCode::UNAUTHORIZED,
            CapabilityErrorCode::Unauthorized,
            "Missing X-Native-Token header.",
        );
    };

    if !constant_time_eq(&state.native_token, token) {
        return error_response(
            StatusCode::UNAUTHORIZED,
            CapabilityErrorCode::Unauthorized,
            "Invalid X-Native-Token header.",
        );
    }

    next.run(req).await
}

async fn health_handler() -> impl IntoResponse {
    Json(json!({
        "status": "UP",
        "service": "desktop-automation-native-execution"
    }))
}

async fn list_capabilities_handler(State(state): State<ServerState>) -> impl IntoResponse {
    Json(json!({
        "capabilities": state.dispatcher.catalog()
    }))
}

async fn invoke_handler(
    State(state): State<ServerState>,
    Json(payload): Json<CapabilityInvokeRequest>,
) -> impl IntoResponse {
    let response = state.dispatcher.invoke(payload).await;
    Json(response)
}

async fn resolve_secret_handler(
    State(state): State<ServerState>,
    Json(payload): Json<SecretResolveRequest>,
) -> Response {
    let store = Arc::clone(&state.secret_store);
    let secret_ref = payload.secret_ref;
    let res = tokio::task::spawn_blocking(move || store.get_secret(&secret_ref)).await;

    match res {
        Ok(Ok(Some(value))) => Json(SecretResolveResponse {
            present: true,
            value: Some(value),
        })
        .into_response(),
        Ok(Ok(None)) => Json(SecretResolveResponse {
            present: false,
            value: None,
        })
        .into_response(),
        Ok(Err(err)) => {
            let status = match err.code {
                CapabilityErrorCode::UnsafeTargetRejected | CapabilityErrorCode::InvalidRequest => {
                    StatusCode::BAD_REQUEST
                }
                CapabilityErrorCode::PermissionDenied => StatusCode::FORBIDDEN,
                _ => StatusCode::INTERNAL_SERVER_ERROR,
            };
            (status, Json(err)).into_response()
        }
        Err(_) => error_response(
            StatusCode::INTERNAL_SERVER_ERROR,
            CapabilityErrorCode::InternalError,
            "Secret lookup task failed.",
        ),
    }
}

async fn secret_status_handler(
    State(state): State<ServerState>,
    Json(payload): Json<SecretStatusRequest>,
) -> Response {
    if payload.secret_refs.len() > 32 {
        return error_response(
            StatusCode::BAD_REQUEST,
            CapabilityErrorCode::InvalidRequest,
            "At most 32 secret references may be checked per request.",
        );
    }

    let store = Arc::clone(&state.secret_store);
    let refs = payload.secret_refs;
    let res = tokio::task::spawn_blocking(move || {
        let mut statuses = HashMap::new();
        for secret_ref in refs {
            let present = store.has_secret(&secret_ref)?;
            statuses.insert(secret_ref, present);
        }
        Ok::<HashMap<String, bool>, CapabilityError>(statuses)
    })
    .await;

    match res {
        Ok(Ok(statuses)) => Json(SecretStatusResponse { statuses }).into_response(),
        Ok(Err(err)) => {
            let status = match err.code {
                CapabilityErrorCode::UnsafeTargetRejected | CapabilityErrorCode::InvalidRequest => {
                    StatusCode::BAD_REQUEST
                }
                CapabilityErrorCode::PermissionDenied => StatusCode::FORBIDDEN,
                _ => StatusCode::INTERNAL_SERVER_ERROR,
            };
            (status, Json(err)).into_response()
        }
        Err(_) => error_response(
            StatusCode::INTERNAL_SERVER_ERROR,
            CapabilityErrorCode::InternalError,
            "Secret status check task failed.",
        ),
    }
}

fn error_response(status: StatusCode, code: CapabilityErrorCode, message: &str) -> Response {
    let body = CapabilityError {
        code,
        message: message.to_string(),
        retryable: false,
        recovery_hint: None,
    };
    (status, Json(body)).into_response()
}

fn generate_native_token() -> Result<String, String> {
    let mut bytes = [0u8; 32];
    getrandom::fill(&mut bytes)
        .map_err(|err| format!("Failed to generate X-Native-Token: {err}"))?;
    Ok(bytes.iter().map(|b| format!("{b:02x}")).collect())
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::platform::mock::MockPlatformAdapter;
    use crate::secrets::InMemorySecretStore;
    use axum::http::Method;

    #[tokio::test]
    async fn enforces_native_token_and_origin_guards() {
        let dispatcher = Arc::new(CapabilityDispatcher::with_adapter(Arc::new(
            MockPlatformAdapter::new(),
        )));
        let secret_store = Arc::new(InMemorySecretStore::new());
        secret_store
            .set_secret("llm.provider.default.gemini", "gem-key-xyz")
            .unwrap();

        let state = ServerState {
            dispatcher,
            secret_store,
            native_token: "secret-native-token".to_string(),
        };
        let app = build_router(state);

        // Missing token -> 401
        let missing = tower::ServiceExt::oneshot(
            app.clone(),
            Request::builder()
                .method(Method::GET)
                .uri("/native/v1/health")
                .body(Body::empty())
                .unwrap(),
        )
        .await
        .unwrap();
        assert_eq!(missing.status(), StatusCode::UNAUTHORIZED);

        // Origin present -> 403
        let with_origin = tower::ServiceExt::oneshot(
            app.clone(),
            Request::builder()
                .method(Method::GET)
                .uri("/native/v1/health")
                .header(header::ORIGIN, "tauri://localhost")
                .header(NATIVE_TOKEN_HEADER, "secret-native-token")
                .body(Body::empty())
                .unwrap(),
        )
        .await
        .unwrap();
        assert_eq!(with_origin.status(), StatusCode::FORBIDDEN);

        // Valid token without Origin -> 200 and capabilities never list secret routes
        let valid = tower::ServiceExt::oneshot(
            app.clone(),
            Request::builder()
                .method(Method::GET)
                .uri("/native/v1/capabilities")
                .header(NATIVE_TOKEN_HEADER, "secret-native-token")
                .body(Body::empty())
                .unwrap(),
        )
        .await
        .unwrap();
        assert_eq!(valid.status(), StatusCode::OK);
        let cap_bytes = axum::body::to_bytes(valid.into_body(), 1024 * 1024)
            .await
            .unwrap();
        let cap_str = String::from_utf8_lossy(&cap_bytes);
        assert!(!cap_str.contains("secret"));

        // Internal secret resolve works with valid prefix and rejects invalid prefix
        let resolved = tower::ServiceExt::oneshot(
            app.clone(),
            Request::builder()
                .method(Method::POST)
                .uri("/native/v1/secrets/resolve")
                .header(NATIVE_TOKEN_HEADER, "secret-native-token")
                .header(header::CONTENT_TYPE, "application/json")
                .body(Body::from(r#"{"secretRef":"llm.provider.default.gemini"}"#))
                .unwrap(),
        )
        .await
        .unwrap();
        assert_eq!(resolved.status(), StatusCode::OK);
        let res_bytes = axum::body::to_bytes(resolved.into_body(), 1024 * 1024)
            .await
            .unwrap();
        let res_json: serde_json::Value = serde_json::from_slice(&res_bytes).unwrap();
        assert_eq!(res_json["present"], true);
        assert_eq!(res_json["value"], "gem-key-xyz");

        let rejected = tower::ServiceExt::oneshot(
            app,
            Request::builder()
                .method(Method::POST)
                .uri("/native/v1/secrets/resolve")
                .header(NATIVE_TOKEN_HEADER, "secret-native-token")
                .header(header::CONTENT_TYPE, "application/json")
                .body(Body::from(r#"{"secretRef":"system.ssh.key"}"#))
                .unwrap(),
        )
        .await
        .unwrap();
        assert_eq!(rejected.status(), StatusCode::BAD_REQUEST);
    }
}
