use serde_json::{json, Value};

use crate::contract::{
    CapabilityError, CapabilityInvokeRequest, FocusWindowRequest, ScreenCaptureRequest,
};
use crate::dispatcher::{
    find_matching_window, parse_args, to_json, CapabilityDispatcher, DispatchResult,
};
use crate::scope::validate_target_app_allowed;

/// Handles read-only OS discovery, window focus, and independent screenshot capture.
pub async fn handle(
    dispatcher: &CapabilityDispatcher,
    req: &CapabilityInvokeRequest,
) -> Option<DispatchResult> {
    let result = match req.capability_id.as_str() {
        "native.permissions.status@1" => permissions_status(dispatcher).await,
        "native.app.list@1" => list_apps(dispatcher).await,
        "native.window.list@1" => list_windows(dispatcher).await,
        "native.window.focused@1" => focused_window(dispatcher).await,
        "native.window.focus@1" => focus_window(dispatcher, req).await,
        "native.screen.capture@1" => capture_screen(dispatcher, req).await,
        _ => return None,
    };
    Some(result)
}

async fn permissions_status(dispatcher: &CapabilityDispatcher) -> DispatchResult {
    let status = dispatcher
        .run_blocking(None, |a| Ok(a.permissions_status()))
        .await?;
    Ok((to_json(status)?, None, false))
}

async fn list_apps(dispatcher: &CapabilityDispatcher) -> DispatchResult {
    let apps = dispatcher
        .run_blocking(None, |a| a.list_applications())
        .await?;
    Ok((json!({ "applications": apps }), None, true))
}

async fn list_windows(dispatcher: &CapabilityDispatcher) -> DispatchResult {
    let windows = dispatcher.run_blocking(None, |a| a.list_windows()).await?;
    Ok((json!({ "windows": windows }), None, true))
}

async fn focused_window(dispatcher: &CapabilityDispatcher) -> DispatchResult {
    let win = dispatcher
        .run_blocking(None, |a| a.focused_window())
        .await?;
    Ok((to_json(win)?, None, true))
}

async fn focus_window(
    dispatcher: &CapabilityDispatcher,
    req: &CapabilityInvokeRequest,
) -> DispatchResult {
    let args: FocusWindowRequest = parse_args(&req.arguments)?;
    let scope = req.scope.clone();
    let focused = dispatcher
        .run_blocking(req.timeout_ms, move |a| {
            let windows = a.list_windows()?;
            let candidate = find_matching_window(&windows, args.pid, args.window_id)?;
            validate_target_app_allowed(
                a.self_pid(),
                candidate.pid,
                candidate.bundle_id.as_deref(),
                &scope,
            )?;
            a.focus_window(Some(candidate.pid), Some(candidate.window_id))
        })
        .await?;
    let evidence = json!({
        "focusedWindowId": focused.window_id,
        "focusedPid": focused.pid,
    });
    Ok((to_json(focused)?, Some(evidence), true))
}

/// Independent screenshot observation (does NOT require an exclusive desktop control lock).
async fn capture_screen(
    dispatcher: &CapabilityDispatcher,
    req: &CapabilityInvokeRequest,
) -> Result<(Value, Option<Value>, bool), CapabilityError> {
    let args: ScreenCaptureRequest = if req.arguments.is_null() {
        ScreenCaptureRequest {
            window_id: None,
            bounds: None,
            include_base64: false,
        }
    } else {
        parse_args(&req.arguments)?
    };
    let scope = req.scope.clone();
    let artifact = dispatcher
        .run_blocking(req.timeout_ms, move |a| {
            if let Some(wid) = args.window_id {
                let windows = a.list_windows()?;
                let target = find_matching_window(&windows, None, Some(wid))?;
                validate_target_app_allowed(
                    a.self_pid(),
                    target.pid,
                    target.bundle_id.as_deref(),
                    &scope,
                )?;
            }
            a.capture_screen(&args)
        })
        .await?;
    Ok((to_json(artifact)?, None, true))
}
