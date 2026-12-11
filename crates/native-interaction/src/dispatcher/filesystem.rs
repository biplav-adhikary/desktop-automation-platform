use serde_json::json;

use crate::contract::{CapabilityInvokeRequest, FsMoveRequest, FsPathRequest};
use crate::dispatcher::{parse_args, to_json, CapabilityDispatcher, DispatchResult};
use crate::scope::{
    canonicalize_allowed_roots, resolve_destination_scoped_path, resolve_existing_scoped_path,
};

/// Handles Headless scoped filesystem capabilities (`native.fs.*`).
///
/// Every target path is canonicalized and verified against `req.scope.allowed_paths`
/// before any OS filesystem call executes.
pub async fn handle(
    dispatcher: &CapabilityDispatcher,
    req: &CapabilityInvokeRequest,
) -> Option<DispatchResult> {
    let result = match req.capability_id.as_str() {
        "native.fs.list@1" => fs_list(dispatcher, req).await,
        "native.fs.read_meta@1" => fs_read_meta(dispatcher, req).await,
        "native.fs.move@1" => fs_move(dispatcher, req).await,
        _ => return None,
    };
    Some(result)
}

async fn fs_list(
    dispatcher: &CapabilityDispatcher,
    req: &CapabilityInvokeRequest,
) -> DispatchResult {
    let args: FsPathRequest = parse_args(&req.arguments)?;
    let roots = canonicalize_allowed_roots(&req.scope.allowed_paths)?;
    let target = resolve_existing_scoped_path(&args.path, &roots)?;
    let entries = dispatcher
        .run_blocking(req.timeout_ms, move |a| a.fs_list(&target))
        .await?;
    Ok((json!({ "entries": entries }), None, true))
}

async fn fs_read_meta(
    dispatcher: &CapabilityDispatcher,
    req: &CapabilityInvokeRequest,
) -> DispatchResult {
    let args: FsPathRequest = parse_args(&req.arguments)?;
    let roots = canonicalize_allowed_roots(&req.scope.allowed_paths)?;
    let target = resolve_existing_scoped_path(&args.path, &roots)?;
    let meta = dispatcher
        .run_blocking(req.timeout_ms, move |a| a.fs_read_meta(&target))
        .await?;
    Ok((to_json(meta)?, None, true))
}

async fn fs_move(
    dispatcher: &CapabilityDispatcher,
    req: &CapabilityInvokeRequest,
) -> DispatchResult {
    let args: FsMoveRequest = parse_args(&req.arguments)?;
    let roots = canonicalize_allowed_roots(&req.scope.allowed_paths)?;
    let src = resolve_existing_scoped_path(&args.source_path, &roots)?;
    let dst = resolve_destination_scoped_path(&args.destination_path, &roots)?;
    let result = dispatcher
        .run_blocking(req.timeout_ms, move |a| {
            a.fs_move(&src, &dst, args.overwrite)
        })
        .await?;
    let evidence = json!({
        "destinationExists": std::path::Path::new(&result.destination_path).exists()
    });
    Ok((to_json(result)?, Some(evidence), false))
}
