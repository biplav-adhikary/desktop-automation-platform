use std::sync::Arc;

use native_interaction::contract::ControlLockStatus;
use native_interaction::dispatcher::CapabilityDispatcher;
use native_interaction::secrets::{
    default_credential_vault, SecretStore, SessionCachedSecretStore,
};
use native_interaction::server::NativeServerHandle;
use tokio::sync::Mutex;

use crate::features::backend::models::NativeServerEndpoint;

/// Hosts the authenticated loopback Axum server from `crates/native-interaction` inside the
/// Tauri desktop process and exposes safe lifecycle/safety controls.
///
/// Security boundary: the React UI never receives the server URL or `X-Native-Token`.
/// Only the Spring Boot orchestrator receives them via its launch environment variables.
pub struct NativeBridgeService {
    dispatcher: Arc<CapabilityDispatcher>,
    credential_vault: Arc<SessionCachedSecretStore>,
    server_handle: Mutex<Option<NativeServerHandle>>,
}

impl Default for NativeBridgeService {
    fn default() -> Self {
        Self::new()
    }
}

impl NativeBridgeService {
    pub fn new() -> Self {
        Self {
            dispatcher: Arc::new(CapabilityDispatcher::new_default()),
            credential_vault: default_credential_vault(),
            server_handle: Mutex::new(None),
        }
    }

    /// Returns the shared biometric-gated, session-cached credential vault.
    pub fn credential_vault(&self) -> Arc<SessionCachedSecretStore> {
        Arc::clone(&self.credential_vault)
    }

    /// Returns the shared credential store view for direct secret writes from Settings.
    pub fn secret_store(&self) -> Arc<dyn SecretStore> {
        Arc::clone(&self.credential_vault) as Arc<dyn SecretStore>
    }

    /// Starts the local loopback Axum capability server and returns its endpoint/token
    /// for handoff to the Spring Boot orchestrator.
    pub async fn start_server(&self) -> Result<NativeServerEndpoint, String> {
        let server = NativeServerHandle::start_loopback_with_secrets(
            Arc::clone(&self.dispatcher),
            self.secret_store(),
        )
        .await?;
        let endpoint = NativeServerEndpoint {
            base_url: server.base_url.clone(),
            token: server.native_token.clone(),
        };
        *self.server_handle.lock().await = Some(server);
        Ok(endpoint)
    }

    /// Immediately interrupts any active exclusive desktop control lease (user emergency stop).
    pub async fn interrupt_control_lock(&self) -> ControlLockStatus {
        self.dispatcher.control_lock().interrupt().await
    }

    /// Unconditionally clears any held desktop control lease (used when the backend stops or crashes).
    pub async fn clear_control_lock(&self) {
        self.dispatcher.control_lock().force_clear().await;
    }

    /// Gracefully shuts down the Axum server, wipes the credential session cache, and clears locks.
    pub async fn shutdown(&self) {
        self.credential_vault.lock_session();
        self.clear_control_lock().await;
        if let Some(mut handle) = self.server_handle.lock().await.take() {
            handle.shutdown();
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[tokio::test]
    async fn clears_active_control_lock_on_backend_stop() {
        let bridge = NativeBridgeService::new();
        bridge
            .dispatcher
            .control_lock()
            .acquire("exec-1", "Simulated visual click", Some(5_000))
            .await
            .expect("should acquire control lock");

        assert!(bridge.dispatcher.control_lock().status().await.locked);

        bridge.clear_control_lock().await;

        assert!(!bridge.dispatcher.control_lock().status().await.locked);
    }
}
