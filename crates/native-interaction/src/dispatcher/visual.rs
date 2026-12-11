use serde_json::json;

use crate::contract::{
    CapabilityInvokeRequest, ControlLockAcquireRequest, InputClickRequest, InputHotkeyRequest,
    InputScrollRequest, InputTypeRequest,
};
use crate::dispatcher::{invalid_req, parse_args, to_json, CapabilityDispatcher, DispatchResult};
use crate::scope::validate_hotkey_allowed;

/// Handles exclusive desktop control lock lifecycle (`native.control_lock.*`) and
/// lock-gated synthetic mouse/keyboard input (`native.input.*`).
pub async fn handle(
    dispatcher: &CapabilityDispatcher,
    req: &CapabilityInvokeRequest,
) -> Option<DispatchResult> {
    let result = match req.capability_id.as_str() {
        "native.control_lock.acquire@1" => acquire_lock(dispatcher, req).await,
        "native.control_lock.heartbeat@1" => heartbeat_lock(dispatcher, req).await,
        "native.control_lock.release@1" => release_lock(dispatcher, req).await,
        "native.control_lock.status@1" => lock_status(dispatcher).await,
        "native.input.click@1" => input_click(dispatcher, req).await,
        "native.input.type@1" => input_type(dispatcher, req).await,
        "native.input.hotkey@1" => input_hotkey(dispatcher, req).await,
        "native.input.scroll@1" => input_scroll(dispatcher, req).await,
        _ => return None,
    };
    Some(result)
}

async fn acquire_lock(
    dispatcher: &CapabilityDispatcher,
    req: &CapabilityInvokeRequest,
) -> DispatchResult {
    let args: ControlLockAcquireRequest = parse_args(&req.arguments)?;
    let lease = dispatcher
        .control_lock()
        .acquire(&req.execution_id, &args.reason, args.ttl_ms)
        .await?;
    Ok((to_json(lease)?, None, false))
}

async fn heartbeat_lock(
    dispatcher: &CapabilityDispatcher,
    req: &CapabilityInvokeRequest,
) -> DispatchResult {
    let lease_id = req
        .lease_id
        .as_deref()
        .ok_or_else(|| invalid_req("leaseId is required for control_lock.heartbeat."))?;
    let lease = dispatcher
        .control_lock()
        .heartbeat(&req.execution_id, lease_id)
        .await?;
    Ok((to_json(lease)?, None, false))
}

async fn release_lock(
    dispatcher: &CapabilityDispatcher,
    req: &CapabilityInvokeRequest,
) -> DispatchResult {
    let lease_id = req
        .lease_id
        .as_deref()
        .ok_or_else(|| invalid_req("leaseId is required for control_lock.release."))?;
    dispatcher
        .control_lock()
        .release(&req.execution_id, lease_id)
        .await?;
    Ok((json!({ "released": true }), None, false))
}

async fn lock_status(dispatcher: &CapabilityDispatcher) -> DispatchResult {
    let status = dispatcher.control_lock().status().await;
    Ok((to_json(status)?, None, false))
}

async fn input_click(
    dispatcher: &CapabilityDispatcher,
    req: &CapabilityInvokeRequest,
) -> DispatchResult {
    dispatcher
        .control_lock()
        .verify_active_lease(&req.execution_id, req.lease_id.as_deref())
        .await?;
    let args: InputClickRequest = parse_args(&req.arguments)?;
    dispatcher
        .run_blocking(req.timeout_ms, move |a| a.input_click(&args))
        .await?;
    Ok((json!({ "performed": true }), None, false))
}

async fn input_type(
    dispatcher: &CapabilityDispatcher,
    req: &CapabilityInvokeRequest,
) -> DispatchResult {
    dispatcher
        .control_lock()
        .verify_active_lease(&req.execution_id, req.lease_id.as_deref())
        .await?;
    let args: InputTypeRequest = parse_args(&req.arguments)?;
    dispatcher
        .run_blocking(req.timeout_ms, move |a| a.input_type(&args))
        .await?;
    Ok((json!({ "performed": true }), None, false))
}

async fn input_hotkey(
    dispatcher: &CapabilityDispatcher,
    req: &CapabilityInvokeRequest,
) -> DispatchResult {
    dispatcher
        .control_lock()
        .verify_active_lease(&req.execution_id, req.lease_id.as_deref())
        .await?;
    let args: InputHotkeyRequest = parse_args(&req.arguments)?;
    validate_hotkey_allowed(&args.key, &args.modifiers)?;
    dispatcher
        .run_blocking(req.timeout_ms, move |a| a.input_hotkey(&args))
        .await?;
    Ok((json!({ "performed": true }), None, false))
}

async fn input_scroll(
    dispatcher: &CapabilityDispatcher,
    req: &CapabilityInvokeRequest,
) -> DispatchResult {
    dispatcher
        .control_lock()
        .verify_active_lease(&req.execution_id, req.lease_id.as_deref())
        .await?;
    let args: InputScrollRequest = parse_args(&req.arguments)?;
    dispatcher
        .run_blocking(req.timeout_ms, move |a| a.input_scroll(&args))
        .await?;
    Ok((json!({ "performed": true }), None, false))
}
