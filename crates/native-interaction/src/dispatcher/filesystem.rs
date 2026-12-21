use serde_json::json;

use crate::contract::{
    CapabilityErrorCode, CapabilityInvokeRequest, FsExtractTextRequest, FsExtractedDocument,
    FsHashRequest, FsHashedItem, FsInspectRequest, FsInspectedItem, FsMkdirRequest, FsMoveRequest,
    FsPathRequest, FsScanRequest,
};
use crate::dispatcher::{parse_args, to_json, CapabilityDispatcher, DispatchResult};
use crate::scope::{
    canonicalize_allowed_roots, resolve_destination_scoped_path, resolve_existing_scoped_path,
    resolve_new_scoped_path,
};

const MAX_INSPECT_BATCH: usize = 500;
const MAX_HASH_BATCH: usize = 500;
const MAX_EXTRACT_BATCH: usize = 200;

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
        "native.fs.scan@1" => fs_scan(dispatcher, req).await,
        "native.fs.inspect@1" => fs_inspect(dispatcher, req).await,
        "native.fs.hash@1" => fs_hash(dispatcher, req).await,
        "native.fs.mkdir@1" => fs_mkdir(dispatcher, req).await,
        "native.fs.rmdir_if_empty@1" => fs_rmdir_if_empty(dispatcher, req).await,
        "native.fs.extract_text@1" => fs_extract_text(dispatcher, req).await,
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

async fn fs_scan(
    dispatcher: &CapabilityDispatcher,
    req: &CapabilityInvokeRequest,
) -> DispatchResult {
    let args: FsScanRequest = parse_args(&req.arguments)?;
    let roots = canonicalize_allowed_roots(&req.scope.allowed_paths)?;
    let root = resolve_existing_scoped_path(&args.path, &roots)?;
    let max_depth = args.max_depth.unwrap_or(if args.recursive { 8 } else { 1 });
    let max_entries = args.max_entries.unwrap_or(2_000);
    let include_hidden = args.include_hidden;
    let result = dispatcher
        .run_blocking(req.timeout_ms, move |a| {
            a.fs_scan(&root, &roots, max_depth, include_hidden, max_entries)
        })
        .await?;
    Ok((to_json(result)?, None, true))
}

async fn fs_inspect(
    dispatcher: &CapabilityDispatcher,
    req: &CapabilityInvokeRequest,
) -> DispatchResult {
    let args: FsInspectRequest = parse_args(&req.arguments)?;
    let roots = canonicalize_allowed_roots(&req.scope.allowed_paths)?;
    if args.paths.len() > MAX_INSPECT_BATCH {
        return Err(crate::dispatcher::invalid_req(&format!(
            "native.fs.inspect@1 accepts at most {MAX_INSPECT_BATCH} paths per batch."
        )));
    }
    let mut validated_paths = Vec::with_capacity(args.paths.len());
    let mut skipped_items = Vec::new();
    for raw in &args.paths {
        match resolve_existing_scoped_path(raw, &roots) {
            Ok(p) => validated_paths.push(p),
            Err(err) if err.code == CapabilityErrorCode::UnsafeTargetRejected => return Err(err),
            Err(err) => skipped_items.push(FsInspectedItem {
                path: raw.clone(),
                detected_mime: None,
                detected_category: None,
                extension_mismatch: false,
                is_screenshot: false,
                source_domain: None,
                finder_tags: Vec::new(),
                text_snippet: None,
                error: Some(err.message),
            }),
        }
    }
    let read_provenance = args.read_provenance;
    let sniff_magic = args.sniff_magic_bytes;
    let read_snippet = args.read_text_snippet;
    let mut items = if validated_paths.is_empty() {
        Vec::new()
    } else {
        dispatcher
            .run_blocking(req.timeout_ms, move |a| {
                Ok(a.fs_inspect(&validated_paths, read_provenance, sniff_magic, read_snippet))
            })
            .await?
    };
    items.extend(skipped_items);
    Ok((json!({ "items": items }), None, true))
}

async fn fs_hash(
    dispatcher: &CapabilityDispatcher,
    req: &CapabilityInvokeRequest,
) -> DispatchResult {
    let args: FsHashRequest = parse_args(&req.arguments)?;
    let roots = canonicalize_allowed_roots(&req.scope.allowed_paths)?;
    if args.paths.len() > MAX_HASH_BATCH {
        return Err(crate::dispatcher::invalid_req(&format!(
            "native.fs.hash@1 accepts at most {MAX_HASH_BATCH} paths per batch."
        )));
    }
    let mut validated_paths = Vec::with_capacity(args.paths.len());
    let mut skipped_hashes = Vec::new();
    for raw in &args.paths {
        match resolve_existing_scoped_path(raw, &roots) {
            Ok(p) => validated_paths.push(p),
            Err(err) if err.code == CapabilityErrorCode::UnsafeTargetRejected => return Err(err),
            Err(err) => skipped_hashes.push(FsHashedItem {
                path: raw.clone(),
                sha256: None,
                bytes_hashed: 0,
                error: Some(err.message),
            }),
        }
    }
    let max_bytes = args.max_file_bytes;
    let mut hashes = if validated_paths.is_empty() {
        Vec::new()
    } else {
        dispatcher
            .run_blocking(req.timeout_ms, move |a| {
                Ok(a.fs_hash(&validated_paths, max_bytes))
            })
            .await?
    };
    hashes.extend(skipped_hashes);
    Ok((json!({ "hashes": hashes }), None, true))
}

async fn fs_mkdir(
    dispatcher: &CapabilityDispatcher,
    req: &CapabilityInvokeRequest,
) -> DispatchResult {
    let args: FsMkdirRequest = parse_args(&req.arguments)?;
    let roots = canonicalize_allowed_roots(&req.scope.allowed_paths)?;
    let target = resolve_new_scoped_path(&args.path, &roots)?;
    let recursive = args.recursive;
    let result = dispatcher
        .run_blocking(req.timeout_ms, move |a| a.fs_mkdir(&target, recursive))
        .await?;
    let evidence = json!({
        "directoryExists": std::path::Path::new(&result.path).is_dir()
    });
    Ok((to_json(result)?, Some(evidence), false))
}

async fn fs_rmdir_if_empty(
    dispatcher: &CapabilityDispatcher,
    req: &CapabilityInvokeRequest,
) -> DispatchResult {
    let args: FsPathRequest = parse_args(&req.arguments)?;
    let roots = canonicalize_allowed_roots(&req.scope.allowed_paths)?;
    let target = resolve_new_scoped_path(&args.path, &roots)?;
    let result = dispatcher
        .run_blocking(req.timeout_ms, move |a| {
            a.fs_rmdir_if_empty(&target, &roots)
        })
        .await?;
    Ok((to_json(result)?, None, false))
}

async fn fs_extract_text(
    dispatcher: &CapabilityDispatcher,
    req: &CapabilityInvokeRequest,
) -> DispatchResult {
    let args: FsExtractTextRequest = parse_args(&req.arguments)?;
    let roots = canonicalize_allowed_roots(&req.scope.allowed_paths)?;
    if args.paths.len() > MAX_EXTRACT_BATCH {
        return Err(crate::dispatcher::invalid_req(&format!(
            "native.fs.extract_text@1 accepts at most {MAX_EXTRACT_BATCH} paths per batch."
        )));
    }
    let mut validated_paths = Vec::with_capacity(args.paths.len());
    let mut skipped_docs = Vec::new();
    for raw in &args.paths {
        match resolve_existing_scoped_path(raw, &roots) {
            Ok(p) => validated_paths.push(p),
            Err(err) if err.code == CapabilityErrorCode::UnsafeTargetRejected => return Err(err),
            Err(err) => skipped_docs.push(FsExtractedDocument {
                path: raw.clone(),
                mime_type: None,
                extraction_method: "skipped".to_string(),
                text: None,
                char_count: 0,
                truncated: false,
                error: Some(err.message),
            }),
        }
    }
    let max_chars_per_file = args.max_chars_per_file;
    let max_total_chars = args.max_total_chars;
    let max_file_bytes = args.max_file_bytes;
    let enable_ocr = args.enable_ocr;
    // Allow generous timeout for multi-file PDF + OCR extraction if not explicitly provided.
    let timeout_ms = req.timeout_ms.or(Some(30_000));
    let mut result = if validated_paths.is_empty() {
        crate::contract::FsExtractTextResult {
            documents: Vec::new(),
            total_chars_extracted: 0,
            budget_exhausted: false,
        }
    } else {
        dispatcher
            .run_blocking(timeout_ms, move |a| {
                Ok(a.fs_extract_text(
                    &validated_paths,
                    max_chars_per_file,
                    max_total_chars,
                    max_file_bytes,
                    enable_ocr,
                ))
            })
            .await?
    };
    result.documents.extend(skipped_docs);
    Ok((to_json(result)?, None, true))
}

#[cfg(test)]
mod tests {
    use std::sync::Arc;

    use serde_json::json;

    use crate::contract::{CapabilityInvokeRequest, InvocationScope, ResponseStatus};
    use crate::dispatcher::CapabilityDispatcher;
    use crate::platform::mock::MockPlatformAdapter;

    fn fs_req(
        cap_id: &str,
        root: &std::path::Path,
        args: serde_json::Value,
    ) -> CapabilityInvokeRequest {
        CapabilityInvokeRequest {
            request_id: "req-fs".to_string(),
            execution_id: "exec-fs".to_string(),
            capability_id: cap_id.to_string(),
            lease_id: None,
            timeout_ms: None,
            scope: InvocationScope {
                allowed_app_bundle_ids: vec![],
                allowed_paths: vec![root.to_string_lossy().to_string()],
            },
            arguments: args,
        }
    }

    #[tokio::test]
    async fn scan_inspect_hash_mkdir_and_rmdir_enforce_safety_and_accuracy() {
        let dispatcher = CapabilityDispatcher::with_adapter(Arc::new(MockPlatformAdapter::new()));
        let base = std::env::temp_dir().join("dap-fs-capabilities-test");
        let outside = std::env::temp_dir().join("dap-fs-outside-test");
        let _ = std::fs::remove_dir_all(&base);
        let _ = std::fs::remove_dir_all(&outside);
        std::fs::create_dir_all(&base).unwrap();
        std::fs::create_dir_all(&outside).unwrap();

        // Populate test fixtures
        let pdf_a = base.join("invoice.pdf");
        let pdf_dup = base.join("invoice (1).pdf");
        let spoofed_img = base.join("photo.jpg");
        let text_note = base.join("scan_01.txt");
        let partial_dl = base.join("installer.crdownload");
        let secret = outside.join("secret.txt");

        std::fs::write(&pdf_a, b"%PDF-1.4\n1 0 obj\n(Invoice #1042 Acme Corp)\n").unwrap();
        std::fs::write(&pdf_dup, b"%PDF-1.4\n1 0 obj\n(Invoice #1042 Acme Corp)\n").unwrap();
        std::fs::write(
            &spoofed_img,
            [0x89, b'P', b'N', b'G', 0x0D, 0x0A, 0x1A, 0x0A, 0x00],
        )
        .unwrap();
        std::fs::write(&text_note, b"Passport renewal application receipt 2026").unwrap();
        std::fs::write(&partial_dl, b"partial-bytes").unwrap();
        std::fs::write(&secret, b"top-secret").unwrap();

        let symlink_created = {
            let link_path = base.join("escape_link.txt");
            #[cfg(unix)]
            {
                std::os::unix::fs::symlink(&secret, &link_path).unwrap();
                true
            }
            #[cfg(windows)]
            {
                std::os::windows::fs::symlink_file(&secret, &link_path).is_ok()
            }
            #[cfg(not(any(unix, windows)))]
            {
                let _ = link_path;
                false
            }
        };

        // 1. Scan directory -> skips escaping symlink, flags .crdownload
        let scan_res = dispatcher
            .invoke(fs_req("native.fs.scan@1", &base, json!({ "path": base })))
            .await;
        assert_eq!(scan_res.status, ResponseStatus::Ok);
        assert!(scan_res.untrusted_data);
        let scan_val = scan_res.result.unwrap();
        assert_eq!(scan_val["skippedCount"], usize::from(symlink_created));
        let entries = scan_val["entries"].as_array().unwrap();
        let partial = entries
            .iter()
            .find(|e| e["name"] == "installer.crdownload")
            .unwrap();
        assert_eq!(partial["isPartialDownload"], true);

        // 2. Inspect -> catches PNG-in-JPG mismatch & extracts local text snippet
        let inspect_res = dispatcher
            .invoke(fs_req(
                "native.fs.inspect@1",
                &base,
                json!({
                    "paths": [
                        spoofed_img.to_string_lossy(),
                        text_note.to_string_lossy(),
                        pdf_a.to_string_lossy()
                    ],
                    "readProvenance": false,
                    "sniffMagicBytes": true,
                    "readTextSnippet": true
                }),
            ))
            .await;
        assert_eq!(inspect_res.status, ResponseStatus::Ok);
        let items = inspect_res.result.unwrap()["items"]
            .as_array()
            .unwrap()
            .clone();
        assert_eq!(items[0]["detectedMime"], "image/png");
        assert_eq!(items[0]["extensionMismatch"], true);
        assert!(items[1]["textSnippet"]
            .as_str()
            .unwrap()
            .contains("Passport renewal"));
        assert!(items[2]["textSnippet"]
            .as_str()
            .unwrap()
            .contains("Invoice #1042"));

        // 3. Hash -> identical SHA-256 for invoice.pdf and invoice (1).pdf
        let hash_res = dispatcher
            .invoke(fs_req(
                "native.fs.hash@1",
                &base,
                json!({ "paths": [pdf_a.to_string_lossy(), pdf_dup.to_string_lossy()] }),
            ))
            .await;
        assert_eq!(hash_res.status, ResponseStatus::Ok);
        let hashes = hash_res.result.unwrap()["hashes"]
            .as_array()
            .unwrap()
            .clone();
        assert_eq!(hashes[0]["sha256"], hashes[1]["sha256"]);

        // 4. Mkdir + Rmdir_if_empty -> creates, refuses non-empty, deletes empty, refuses root
        let work_dir = base.join("Work");
        let mk_res = dispatcher
            .invoke(fs_req(
                "native.fs.mkdir@1",
                &base,
                json!({ "path": work_dir.to_string_lossy() }),
            ))
            .await;
        assert_eq!(mk_res.status, ResponseStatus::Ok);
        assert_eq!(mk_res.result.unwrap()["created"], true);

        let rm_root = dispatcher
            .invoke(fs_req(
                "native.fs.rmdir_if_empty@1",
                &base,
                json!({ "path": base.to_string_lossy() }),
            ))
            .await;
        assert_eq!(rm_root.status, ResponseStatus::Error);

        let rm_work = dispatcher
            .invoke(fs_req(
                "native.fs.rmdir_if_empty@1",
                &base,
                json!({ "path": work_dir.to_string_lossy() }),
            ))
            .await;
        assert_eq!(rm_work.status, ResponseStatus::Ok);
        assert_eq!(rm_work.result.unwrap()["removed"], true);

        let _ = std::fs::remove_dir_all(&base);
        let _ = std::fs::remove_dir_all(&outside);
    }

    #[tokio::test]
    async fn recursive_scan_discovers_deeply_nested_subfiles() {
        let base = std::env::temp_dir().join(format!(
            "dap-nested-scan-{}",
            std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .unwrap()
                .as_nanos()
        ));
        let deep_dir = base
            .join("Client_Drops")
            .join("2025_Q4")
            .join("Attachments");
        std::fs::create_dir_all(&deep_dir).unwrap();
        let top_file = base.join("top.txt");
        let deep_file = deep_dir.join("deep_tax_form.txt");
        std::fs::write(&top_file, b"top").unwrap();
        std::fs::write(&deep_file, b"deep").unwrap();

        let dispatcher = CapabilityDispatcher::with_adapter(Arc::new(MockPlatformAdapter::new()));

        // Non-recursive scan sees top file and Client_Drops dir, not deep file.
        let shallow = dispatcher
            .invoke(fs_req(
                "native.fs.scan@1",
                &base,
                json!({ "path": base, "recursive": false }),
            ))
            .await;
        assert_eq!(shallow.status, ResponseStatus::Ok);
        let shallow_entries = shallow.result.unwrap()["entries"]
            .as_array()
            .unwrap()
            .clone();
        assert!(shallow_entries.iter().any(|e| e["name"] == "top.txt"));
        assert!(!shallow_entries
            .iter()
            .any(|e| e["name"] == "deep_tax_form.txt"));

        // Recursive scan reaches depth-4 nested files by default.
        let recursive = dispatcher
            .invoke(fs_req(
                "native.fs.scan@1",
                &base,
                json!({ "path": base, "recursive": true }),
            ))
            .await;
        assert_eq!(recursive.status, ResponseStatus::Ok);
        let recursive_entries = recursive.result.unwrap()["entries"]
            .as_array()
            .unwrap()
            .clone();
        assert!(recursive_entries
            .iter()
            .any(|e| e["name"] == "deep_tax_form.txt"));

        let _ = std::fs::remove_dir_all(&base);
    }

    #[tokio::test]
    async fn rmdir_if_empty_ignores_os_metadata_files_but_protects_real_dotfiles() {
        let base = std::env::temp_dir().join(format!(
            "dap-rmdir-os-meta-{}",
            std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .unwrap()
                .as_nanos()
        ));
        let ds_store_only = base.join("OnlyMetadata");
        let with_env = base.join("HasUserDotfile");
        std::fs::create_dir_all(&ds_store_only).unwrap();
        std::fs::create_dir_all(&with_env).unwrap();

        std::fs::write(ds_store_only.join(".DS_Store"), b"finder-meta").unwrap();
        std::fs::write(ds_store_only.join("Thumbs.db"), b"explorer-meta").unwrap();
        std::fs::write(with_env.join(".DS_Store"), b"finder-meta").unwrap();
        std::fs::write(with_env.join(".env"), b"API_KEY=secret").unwrap();

        let dispatcher = CapabilityDispatcher::with_adapter(Arc::new(MockPlatformAdapter::new()));

        // Folder with only disposable OS metadata is cleanly removed.
        let removed_resp = dispatcher
            .invoke(fs_req(
                "native.fs.rmdir_if_empty@1",
                &base,
                json!({ "path": ds_store_only }),
            ))
            .await;
        assert_eq!(removed_resp.status, ResponseStatus::Ok);
        assert_eq!(removed_resp.result.unwrap()["removed"], true);
        assert!(!ds_store_only.exists());

        // Folder containing .DS_Store + real user dotfile (.env) stays untouched.
        let kept_resp = dispatcher
            .invoke(fs_req(
                "native.fs.rmdir_if_empty@1",
                &base,
                json!({ "path": with_env }),
            ))
            .await;
        assert_eq!(kept_resp.status, ResponseStatus::Ok);
        let kept_json = kept_resp.result.unwrap();
        assert_eq!(kept_json["removed"], false);
        assert_eq!(kept_json["skippedNonEmpty"], true);
        assert!(with_env.join(".env").exists());
        assert!(with_env.join(".DS_Store").exists());

        let _ = std::fs::remove_dir_all(&base);
    }

    #[tokio::test]
    async fn extract_text_skips_missing_file_in_batch_but_rejects_scope_escape() {
        let base = std::env::temp_dir().join(format!(
            "dap-extract-skip-test-{}",
            std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .unwrap()
                .as_nanos()
        ));
        let outside = std::env::temp_dir().join(format!(
            "dap-extract-outside-{}",
            std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .unwrap()
                .as_nanos()
        ));
        std::fs::create_dir_all(&base).unwrap();
        std::fs::create_dir_all(&outside).unwrap();

        let good = base.join("notes.txt");
        let missing = base.join("vanished.pdf");
        let escaped = outside.join("secret.txt");
        std::fs::write(&good, "Valid document contents").unwrap();
        std::fs::write(&escaped, "Outside scope").unwrap();

        let dispatcher = CapabilityDispatcher::with_adapter(Arc::new(MockPlatformAdapter::new()));

        // Missing file inside scope is skipped with per-file error while sibling succeeds.
        let res = dispatcher
            .invoke(fs_req(
                "native.fs.extract_text@1",
                &base,
                json!({
                    "paths": [good.to_string_lossy(), missing.to_string_lossy()],
                    "enableOcr": false
                }),
            ))
            .await;
        assert_eq!(res.status, ResponseStatus::Ok);
        let docs = res.result.unwrap()["documents"].as_array().unwrap().clone();
        assert_eq!(docs.len(), 2);
        assert!(docs
            .iter()
            .any(|d| d["error"].is_null()
                && d["text"].as_str().unwrap_or("").contains("Valid document")));
        assert!(docs
            .iter()
            .any(|d| d["error"].is_string() && d["extractionMethod"] == "skipped"));

        // Out-of-scope path must still hard-fail with UnsafeTargetRejected.
        let escape_res = dispatcher
            .invoke(fs_req(
                "native.fs.extract_text@1",
                &base,
                json!({
                    "paths": [good.to_string_lossy(), escaped.to_string_lossy()],
                    "enableOcr": false
                }),
            ))
            .await;
        assert_eq!(escape_res.status, ResponseStatus::Error);
        assert_eq!(
            escape_res.error.unwrap().code,
            crate::contract::CapabilityErrorCode::UnsafeTargetRejected
        );

        let _ = std::fs::remove_dir_all(&base);
        let _ = std::fs::remove_dir_all(&outside);
    }
}
