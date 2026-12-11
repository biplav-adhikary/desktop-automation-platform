use std::net::SocketAddr;
use std::sync::Arc;

use axum::body::Body;
use axum::extract::State;
use axum::http::{header, Request, StatusCode};
use axum::middleware::{self, Next};
use axum::response::{IntoResponse, Response};
use axum::routing::{get, post};
use axum::{Json, Router};
use serde_json::json;
use tokio::net::TcpListener;
use tokio::sync::oneshot;

use crate::contract::{CapabilityError, CapabilityErrorCode, CapabilityInvokeRequest};
use crate::dispatcher::CapabilityDispatcher;
use crate::scope::constant_time_eq;

pub const NATIVE_TOKEN_HEADER: &str = "x-native-token";

#[derive(Clone)]
struct ServerState {
    dispatcher: Arc<CapabilityDispatcher>,
    native_token: String,
}

pub struct NativeServerHandle {
    pub base_url: String,
    pub port: u16,
    pub native_token: String,
    pub dispatcher: Arc<CapabilityDispatcher>,
    shutdown_tx: Option<oneshot::Sender<()>>,
}

impl NativeServerHandle {
    pub async fn start_loopback(dispatcher: Arc<CapabilityDispatcher>) -> Result<Self, String> {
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
    use axum::http::Method;

    #[tokio::test]
    async fn enforces_native_token_and_origin_guards() {
        let dispatcher = Arc::new(CapabilityDispatcher::with_adapter(Arc::new(
            MockPlatformAdapter::new(),
        )));
        let state = ServerState {
            dispatcher,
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

        // Valid token without Origin -> 200
        let valid = tower::ServiceExt::oneshot(
            app,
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
    }
}
