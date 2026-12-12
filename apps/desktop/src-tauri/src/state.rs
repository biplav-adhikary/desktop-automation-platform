use std::sync::Arc;

use crate::features::backend::service::BackendLifecycleService;
use crate::features::diagnostics::service::DiagnosticsService;
use crate::features::native_bridge::service::NativeBridgeService;

/// Application-wide dependency container registered with Tauri's managed state
/// (conceptually similar to a Spring `ApplicationContext`).
///
/// `Arc<T>` is Rust's thread-safe reference-counted pointer, allowing Tauri commands and
/// background Tokio tasks to share service singletons safely across threads.
pub struct AppState {
    pub backend: Arc<BackendLifecycleService>,
    pub diagnostics: Arc<DiagnosticsService>,
    pub native_bridge: Arc<NativeBridgeService>,
}

impl Default for AppState {
    fn default() -> Self {
        Self::new()
    }
}

impl AppState {
    pub fn new() -> Self {
        let diagnostics = Arc::new(DiagnosticsService::new());
        let native_bridge = Arc::new(NativeBridgeService::new());
        let backend = Arc::new(BackendLifecycleService::new(
            Arc::clone(&native_bridge),
            Arc::clone(&diagnostics),
        ));
        Self {
            backend,
            diagnostics,
            native_bridge,
        }
    }
}
