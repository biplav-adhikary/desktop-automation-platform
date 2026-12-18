use serde_json::json;

use crate::contract::{
    CapabilityError, CapabilityErrorCode, CapabilityInvokeRequest, ElementActionRequest,
    ElementFingerprint, ElementSelector, InspectWindowRequest, InvocationScope,
};
use crate::dispatcher::{
    find_matching_window, invalid_req, parse_args, to_json, CapabilityDispatcher, DispatchResult,
};
use crate::scope::{
    validate_element_role_not_sensitive, validate_target_app_allowed, MAX_INSPECT_DEPTH_DEFAULT,
    MAX_INSPECT_DEPTH_HARD_CAP, MAX_INSPECT_NODES_DEFAULT, MAX_INSPECT_NODES_HARD_CAP,
};

/// Handles Accessibility-Based inspection and semantic element actions (`native.ax.*`).
pub async fn handle(
    dispatcher: &CapabilityDispatcher,
    req: &CapabilityInvokeRequest,
) -> Option<DispatchResult> {
    let result = match req.capability_id.as_str() {
        "native.ax.inspect@1" => inspect_window(dispatcher, req).await,
        "native.ax.find@1" => find_elements(dispatcher, req).await,
        "native.ax.press@1"
        | "native.ax.set_value@1"
        | "native.ax.select@1"
        | "native.ax.scroll@1" => perform_element_action(dispatcher, req).await,
        _ => return None,
    };
    Some(result)
}

async fn inspect_window(
    dispatcher: &CapabilityDispatcher,
    req: &CapabilityInvokeRequest,
) -> DispatchResult {
    let args: InspectWindowRequest = if req.arguments.is_null() {
        InspectWindowRequest::default()
    } else {
        parse_args(&req.arguments)?
    };
    let max_depth = args
        .max_depth
        .unwrap_or(MAX_INSPECT_DEPTH_DEFAULT)
        .clamp(1, MAX_INSPECT_DEPTH_HARD_CAP);
    let max_nodes = args
        .max_nodes
        .unwrap_or(MAX_INSPECT_NODES_DEFAULT)
        .clamp(1, MAX_INSPECT_NODES_HARD_CAP);
    let compact = args.compact.unwrap_or(false);
    let scope = req.scope.clone();

    let outcome = dispatcher
        .run_blocking(req.timeout_ms, move |a| {
            let windows = a.list_windows()?;
            let target = find_matching_window(&windows, args.pid, args.window_id)?;
            validate_target_app_allowed(
                a.self_pid(),
                target.pid,
                target.bundle_id.as_deref(),
                &scope,
            )?;
            a.inspect_window(
                Some(target.pid),
                Some(target.window_id),
                max_depth,
                max_nodes,
                compact,
            )
        })
        .await?;

    dispatcher.cache_elements(outcome.fingerprints).await;
    Ok((
        json!({
            "window": outcome.window,
            "root": outcome.root,
            "totalNodes": outcome.total_nodes,
            "truncated": outcome.truncated,
        }),
        None,
        true,
    ))
}

async fn find_elements(
    dispatcher: &CapabilityDispatcher,
    req: &CapabilityInvokeRequest,
) -> DispatchResult {
    let selector: ElementSelector = parse_args(&req.arguments)?;
    let scope = req.scope.clone();
    let matches = dispatcher
        .run_blocking(req.timeout_ms, move |a| {
            let windows = a.list_windows()?;
            let target = find_matching_window(&windows, selector.pid, selector.window_id)?;
            validate_target_app_allowed(
                a.self_pid(),
                target.pid,
                target.bundle_id.as_deref(),
                &scope,
            )?;
            a.find_elements(&selector, MAX_INSPECT_NODES_DEFAULT)
        })
        .await?;

    let cache_items: Vec<(String, ElementFingerprint)> = matches
        .iter()
        .map(|m| (m.node.element_ref.clone(), m.fingerprint.clone()))
        .collect();
    dispatcher.cache_elements(cache_items).await;

    let nodes: Vec<_> = matches.into_iter().map(|m| m.node).collect();
    Ok((json!({ "elements": nodes }), None, true))
}

async fn perform_element_action(
    dispatcher: &CapabilityDispatcher,
    req: &CapabilityInvokeRequest,
) -> DispatchResult {
    let args: ElementActionRequest = parse_args(&req.arguments)?;
    let fp = resolve_action_fingerprint(dispatcher, &args, &req.scope, req.timeout_ms).await?;
    validate_element_role_not_sensitive(&fp.role)?;

    let cap_id = req.capability_id.clone();
    let updated = dispatcher
        .run_blocking(req.timeout_ms, move |a| match cap_id.as_str() {
            "native.ax.press@1" => a.ax_press(&fp),
            "native.ax.set_value@1" => {
                let val = args
                    .value
                    .as_deref()
                    .ok_or_else(|| invalid_req("native.ax.set_value@1 requires 'value'."))?;
                a.ax_set_value(&fp, val)
            }
            "native.ax.select@1" => a.ax_select(&fp, args.option.as_deref()),
            "native.ax.scroll@1" => {
                a.ax_scroll(&fp, args.delta_x.unwrap_or(0), args.delta_y.unwrap_or(1))
            }
            _ => unreachable!(),
        })
        .await?;

    // Return post-action observable evidence so Java's ActionVerifier can verify success.
    let evidence = json!({
        "elementRef": updated.element_ref,
        "role": updated.role,
        "observedValue": updated.value,
        "enabled": updated.enabled,
    });
    Ok((to_json(updated)?, Some(evidence), true))
}

async fn resolve_action_fingerprint(
    dispatcher: &CapabilityDispatcher,
    args: &ElementActionRequest,
    scope: &InvocationScope,
    timeout_ms: Option<u64>,
) -> Result<ElementFingerprint, CapabilityError> {
    if let Some(ref element_ref) = args.element_ref {
        if let Some(fp) = dispatcher.get_cached_element(element_ref).await {
            let scope_clone = scope.clone();
            let pid = fp.pid;
            let window_id = fp.window_id;
            dispatcher
                .run_blocking(timeout_ms, move |a| {
                    let windows = a.list_windows()?;
                    let target = find_matching_window(&windows, Some(pid), window_id)?;
                    validate_target_app_allowed(
                        a.self_pid(),
                        target.pid,
                        target.bundle_id.as_deref(),
                        &scope_clone,
                    )
                })
                .await?;
            return Ok(fp);
        }
    }

    let selector = args.selector.clone().ok_or_else(|| {
        invalid_req("Action requires a valid cached 'elementRef' or a fallback 'selector'.")
    })?;
    let scope_clone = scope.clone();
    let matches = dispatcher
        .run_blocking(timeout_ms, move |a| {
            let windows = a.list_windows()?;
            let target = find_matching_window(&windows, selector.pid, selector.window_id)?;
            validate_target_app_allowed(
                a.self_pid(),
                target.pid,
                target.bundle_id.as_deref(),
                &scope_clone,
            )?;
            a.find_elements(&selector, MAX_INSPECT_NODES_DEFAULT)
        })
        .await?;

    if matches.is_empty() {
        return Err(CapabilityError {
            code: CapabilityErrorCode::ElementNotFound,
            message: "No accessible element matched the selector.".to_string(),
            retryable: true,
            recovery_hint: None,
        });
    }

    let chosen = if let Some(idx) = args.selector.as_ref().and_then(|s| s.index) {
        matches.get(idx).cloned().ok_or_else(|| CapabilityError {
            code: CapabilityErrorCode::ElementNotFound,
            message: format!(
                "Selector index {idx} out of bounds ({} matches).",
                matches.len()
            ),
            retryable: true,
            recovery_hint: None,
        })?
    } else if matches.len() > 1 {
        return Err(CapabilityError {
            code: CapabilityErrorCode::AmbiguousSelector,
            message: format!(
                "Selector matched {} elements; refine selector or specify index.",
                matches.len()
            ),
            retryable: false,
            recovery_hint: None,
        });
    } else {
        matches[0].clone()
    };

    dispatcher
        .cache_elements(vec![(chosen.node.element_ref, chosen.fingerprint.clone())])
        .await;
    Ok(chosen.fingerprint)
}
