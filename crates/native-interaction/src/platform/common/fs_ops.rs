use std::collections::VecDeque;
use std::fs::File;
use std::io::Read;
use std::path::{Path, PathBuf};
use std::time::UNIX_EPOCH;

use sha2::{Digest, Sha256};

use crate::contract::{
    CapabilityError, CapabilityErrorCode, FsEntry, FsHashedItem, FsInspectedItem, FsMetadata,
    FsMkdirResult, FsMoveResult, FsRmdirResult, FsScanResult, FsScannedEntry,
};
use crate::scope::resolve_existing_scoped_path;

const MAX_SCAN_DEPTH: usize = 12;
const MAX_SCAN_ENTRIES: usize = 5_000;
const DEFAULT_MAX_HASH_BYTES: u64 = 2 * 1024 * 1024 * 1024; // 2 GiB safety limit
const TEXT_PEEK_BYTES: usize = 8192;
const PDF_HEADER_PEEK_BYTES: usize = 32768;

const PARTIAL_DOWNLOAD_EXTENSIONS: &[&str] = &[
    "crdownload",
    "part",
    "download",
    "opdownload",
    "filepart",
    "tmp",
];

/// Lists immediate entries inside a pre-validated, canonical directory path.
pub fn list_directory(path: &Path) -> Result<Vec<FsEntry>, CapabilityError> {
    let entries = std::fs::read_dir(path).map_err(|err| CapabilityError {
        code: CapabilityErrorCode::InvalidRequest,
        message: format!("Failed to read directory '{}': {err}", path.display()),
        retryable: false,
        recovery_hint: None,
    })?;

    let mut result = Vec::new();
    for entry in entries.flatten() {
        let entry_path = entry.path();
        let meta = entry.metadata().ok();
        result.push(FsEntry {
            name: entry.file_name().to_string_lossy().to_string(),
            path: entry_path.to_string_lossy().to_string(),
            is_dir: meta.as_ref().is_some_and(|m| m.is_dir()),
            size_bytes: meta.as_ref().map_or(0, |m| m.len()),
        });
    }
    result.sort_by(|a, b| a.name.cmp(&b.name));
    Ok(result)
}

fn is_hidden_entry(name: &str, sym_meta: &std::fs::Metadata) -> bool {
    if name.starts_with('.') {
        return true;
    }
    #[cfg(target_os = "windows")]
    {
        use std::os::windows::fs::MetadataExt;
        const FILE_ATTRIBUTE_HIDDEN: u32 = 0x2;
        const FILE_ATTRIBUTE_SYSTEM: u32 = 0x4;
        if (sym_meta.file_attributes() & (FILE_ATTRIBUTE_HIDDEN | FILE_ATTRIBUTE_SYSTEM)) != 0 {
            return true;
        }
    }
    #[cfg(not(target_os = "windows"))]
    let _ = sym_meta;
    false
}

/// Performs a bounded directory scan with symlink escape protection and active-download flagging.
pub fn scan_directory(
    root: &Path,
    allowed_roots: &[PathBuf],
    max_depth: usize,
    include_hidden: bool,
    max_entries: usize,
) -> Result<FsScanResult, CapabilityError> {
    let effective_depth = max_depth.clamp(1, MAX_SCAN_DEPTH);
    let effective_limit = max_entries.clamp(1, MAX_SCAN_ENTRIES);

    let mut entries = Vec::new();
    let mut skipped_count = 0usize;
    let mut truncated = false;

    let mut queue: VecDeque<(PathBuf, usize)> = VecDeque::new();
    queue.push_back((root.to_path_buf(), 0));

    while let Some((dir, depth)) = queue.pop_front() {
        if entries.len() >= effective_limit {
            truncated = true;
            break;
        }

        let Ok(read_dir) = std::fs::read_dir(&dir) else {
            skipped_count += 1;
            continue;
        };

        let mut dir_children: Vec<_> = read_dir.flatten().collect();
        dir_children.sort_by_key(|a| a.file_name());

        for child in dir_children {
            if entries.len() >= effective_limit {
                truncated = true;
                break;
            }

            let name = child.file_name().to_string_lossy().to_string();
            if is_disposable_os_metadata_file(&name) {
                continue;
            }

            let child_path = child.path();
            let Ok(sym_meta) = std::fs::symlink_metadata(&child_path) else {
                skipped_count += 1;
                continue;
            };
            if !include_hidden && is_hidden_entry(&name, &sym_meta) {
                continue;
            }
            let is_symlink = sym_meta.file_type().is_symlink();

            // Verify symlinks never escape granted scope.allowedPaths.
            if is_symlink {
                let raw = child_path.to_string_lossy();
                if resolve_existing_scoped_path(&raw, allowed_roots).is_err() {
                    skipped_count += 1;
                    continue;
                }
            }

            let meta = match std::fs::metadata(&child_path) {
                Ok(m) => m,
                Err(_) => {
                    skipped_count += 1;
                    continue;
                }
            };

            let is_dir = meta.is_dir();
            let extension = if is_dir {
                None
            } else {
                child_path
                    .extension()
                    .and_then(|e| e.to_str())
                    .map(|e| e.to_ascii_lowercase())
            };

            let is_partial_download = extension
                .as_deref()
                .is_some_and(|ext| PARTIAL_DOWNLOAD_EXTENSIONS.contains(&ext));

            let relative_path = child_path
                .strip_prefix(root)
                .unwrap_or(&child_path)
                .to_string_lossy()
                .replace('\\', "/");

            entries.push(FsScannedEntry {
                path: child_path.to_string_lossy().to_string(),
                relative_path,
                name,
                extension,
                is_dir,
                is_symlink,
                size_bytes: if is_dir { 0 } else { meta.len() },
                created_epoch_ms: meta
                    .created()
                    .ok()
                    .and_then(|t| t.duration_since(UNIX_EPOCH).ok())
                    .map(|d| d.as_millis() as u64),
                modified_epoch_ms: meta
                    .modified()
                    .ok()
                    .and_then(|t| t.duration_since(UNIX_EPOCH).ok())
                    .map(|d| d.as_millis() as u64),
                is_partial_download,
            });

            if is_dir && depth + 1 < effective_depth {
                queue.push_back((child_path, depth + 1));
            }
        }
    }

    Ok(FsScanResult {
        root_path: root.to_string_lossy().to_string(),
        entries,
        truncated,
        skipped_count,
    })
}

/// Inspects magic bytes and bounded local text headers for a single file (platform-neutral core).
pub fn inspect_file_core(
    path: &Path,
    sniff_magic_bytes: bool,
    read_text_snippet: bool,
) -> FsInspectedItem {
    std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        inspect_file_core_inner(path, sniff_magic_bytes, read_text_snippet)
    }))
    .unwrap_or_else(|_| FsInspectedItem {
        path: path.to_string_lossy().to_string(),
        detected_mime: None,
        detected_category: None,
        extension_mismatch: false,
        is_screenshot: false,
        source_domain: None,
        finder_tags: Vec::new(),
        text_snippet: None,
        error: Some("Unexpected error while inspecting file header.".to_string()),
    })
}

fn inspect_file_core_inner(
    path: &Path,
    sniff_magic_bytes: bool,
    read_text_snippet: bool,
) -> FsInspectedItem {
    let mut item = FsInspectedItem {
        path: path.to_string_lossy().to_string(),
        detected_mime: None,
        detected_category: None,
        extension_mismatch: false,
        is_screenshot: false,
        source_domain: None,
        finder_tags: Vec::new(),
        text_snippet: None,
        error: None,
    };

    if path.is_dir() {
        return item;
    }

    let ext = path
        .extension()
        .and_then(|e| e.to_str())
        .map(|e| e.to_ascii_lowercase());

    let mut file = match File::open(path) {
        Ok(f) => f,
        Err(err) => {
            item.error = Some(format!("Unable to open file: {err}"));
            return item;
        }
    };

    let read_limit = if read_text_snippet {
        PDF_HEADER_PEEK_BYTES
    } else {
        512
    };
    let mut buf = vec![0u8; read_limit];
    let n = match file.read(&mut buf) {
        Ok(read) => read,
        Err(err) => {
            item.error = Some(format!("Unable to read file header: {err}"));
            return item;
        }
    };
    buf.truncate(n);

    if sniff_magic_bytes {
        let (mime, category, mismatch) = detect_magic_mime(&buf, ext.as_deref());
        item.detected_mime = mime;
        item.detected_category = category;
        item.extension_mismatch = mismatch;
    }

    if read_text_snippet {
        item.text_snippet =
            extract_bounded_text_snippet(&buf, item.detected_mime.as_deref(), ext.as_deref());
    }

    item
}

/// Computes streaming SHA-256 hashes for a bounded list of pre-validated paths.
pub fn hash_files_sha256(paths: &[PathBuf], max_file_bytes: Option<u64>) -> Vec<FsHashedItem> {
    let cap = max_file_bytes.unwrap_or(DEFAULT_MAX_HASH_BYTES);
    paths
        .iter()
        .map(|p| {
            std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| hash_single_file(p, cap)))
                .unwrap_or_else(|_| FsHashedItem {
                    path: p.to_string_lossy().to_string(),
                    sha256: None,
                    bytes_hashed: 0,
                    error: Some("Unexpected error while hashing file.".to_string()),
                })
        })
        .collect()
}

fn hash_single_file(path: &Path, max_file_bytes: u64) -> FsHashedItem {
    let path_str = path.to_string_lossy().to_string();
    let meta = match std::fs::metadata(path) {
        Ok(m) => m,
        Err(err) => {
            return FsHashedItem {
                path: path_str,
                sha256: None,
                bytes_hashed: 0,
                error: Some(format!("Metadata error: {err}")),
            }
        }
    };

    if !meta.is_file() {
        return FsHashedItem {
            path: path_str,
            sha256: None,
            bytes_hashed: 0,
            error: Some("Target is not a regular file.".to_string()),
        };
    }

    if meta.len() > max_file_bytes {
        return FsHashedItem {
            path: path_str,
            sha256: None,
            bytes_hashed: 0,
            error: Some(format!(
                "File size ({} bytes) exceeds maxFileBytes limit ({max_file_bytes}).",
                meta.len()
            )),
        };
    }

    let mut file = match File::open(path) {
        Ok(f) => f,
        Err(err) => {
            return FsHashedItem {
                path: path_str,
                sha256: None,
                bytes_hashed: 0,
                error: Some(format!("Open error: {err}")),
            }
        }
    };

    let mut hasher = Sha256::new();
    let mut buffer = [0u8; 65536];
    let mut total = 0u64;
    loop {
        match file.read(&mut buffer) {
            Ok(0) => break,
            Ok(n) => {
                hasher.update(&buffer[..n]);
                total += n as u64;
            }
            Err(err) => {
                return FsHashedItem {
                    path: path_str,
                    sha256: None,
                    bytes_hashed: total,
                    error: Some(format!("Read error: {err}")),
                }
            }
        }
    }

    let digest = hasher.finalize();
    let mut hex = String::with_capacity(digest.len() * 2);
    for b in digest {
        use std::fmt::Write as _;
        let _ = write!(&mut hex, "{b:02x}");
    }

    FsHashedItem {
        path: path_str,
        sha256: Some(hex),
        bytes_hashed: total,
        error: None,
    }
}

/// Idempotently creates a directory at a pre-validated scoped path.
pub fn mkdir_scoped(path: &Path, recursive: bool) -> Result<FsMkdirResult, CapabilityError> {
    if path.exists() {
        if !path.is_dir() {
            return Err(CapabilityError {
                code: CapabilityErrorCode::UnsafeTargetRejected,
                message: format!(
                    "Cannot create directory '{}': a regular file already exists there.",
                    path.display()
                ),
                retryable: false,
                recovery_hint: None,
            });
        }
        return Ok(FsMkdirResult {
            path: path.to_string_lossy().to_string(),
            created: false,
            already_existed: true,
        });
    }

    let res = if recursive {
        std::fs::create_dir_all(path)
    } else {
        std::fs::create_dir(path)
    };
    res.map_err(|err| CapabilityError {
        code: CapabilityErrorCode::InternalError,
        message: format!("Failed to create directory '{}': {err}", path.display()),
        retryable: false,
        recovery_hint: None,
    })?;

    Ok(FsMkdirResult {
        path: path.to_string_lossy().to_string(),
        created: true,
        already_existed: false,
    })
}

/// Disposable OS-generated folder metadata files that may safely be ignored when checking
/// whether a directory is effectively empty.
///
/// Strictly excludes user dotfiles (such as `.env`, `.gitignore`, `.git`), symlinks, and
/// subdirectories so user data is never removed.
fn is_disposable_os_metadata_file(file_name: &str) -> bool {
    matches!(
        file_name.to_ascii_lowercase().as_str(),
        ".ds_store"
            | "thumbs.db"
            | "ehthumbs.db"
            | "ehthumbs_vista.db"
            | "desktop.ini"
            | ".directory"
    )
}

/// Removes a directory only if it is empty (or contains exclusively disposable OS metadata files
/// such as macOS `.DS_Store` or Windows `Thumbs.db`), and never removes any granted root scope.
pub fn rmdir_if_empty(
    path: &Path,
    allowed_roots: &[PathBuf],
) -> Result<FsRmdirResult, CapabilityError> {
    if allowed_roots.iter().any(|root| root == path) {
        return Err(CapabilityError {
            code: CapabilityErrorCode::UnsafeTargetRejected,
            message: "Refusing to remove a granted root scope directory.".to_string(),
            retryable: false,
            recovery_hint: None,
        });
    }

    if !path.exists() {
        return Ok(FsRmdirResult {
            path: path.to_string_lossy().to_string(),
            removed: false,
            skipped_non_empty: false,
        });
    }

    let entries = std::fs::read_dir(path).map_err(|err| CapabilityError {
        code: CapabilityErrorCode::InvalidRequest,
        message: format!("Failed to inspect directory '{}': {err}", path.display()),
        retryable: false,
        recovery_hint: None,
    })?;

    let mut disposable_metadata_paths = Vec::new();
    for entry_res in entries {
        let entry = entry_res.map_err(|err| CapabilityError {
            code: CapabilityErrorCode::InvalidRequest,
            message: format!(
                "Failed to inspect directory entry in '{}': {err}",
                path.display()
            ),
            retryable: false,
            recovery_hint: None,
        })?;
        let entry_path = entry.path();
        let meta = std::fs::symlink_metadata(&entry_path).map_err(|err| CapabilityError {
            code: CapabilityErrorCode::InvalidRequest,
            message: format!(
                "Failed to inspect metadata for '{}': {err}",
                entry_path.display()
            ),
            retryable: false,
            recovery_hint: None,
        })?;
        let name = entry.file_name().to_string_lossy().to_string();
        if meta.is_file() && is_disposable_os_metadata_file(&name) {
            disposable_metadata_paths.push(entry_path);
        } else {
            return Ok(FsRmdirResult {
                path: path.to_string_lossy().to_string(),
                removed: false,
                skipped_non_empty: true,
            });
        }
    }

    // Remove disposable OS metadata files only after verifying zero user files/dirs remain.
    for metadata_file in disposable_metadata_paths {
        // Clear read-only attribute first so Windows NTFS system metadata (e.g. desktop.ini,
        // Thumbs.db) can be cleaned up without PermissionDenied.
        if let Ok(m) = std::fs::metadata(&metadata_file) {
            let mut perms = m.permissions();
            if perms.readonly() {
                #[allow(clippy::permissions_set_readonly_false)]
                perms.set_readonly(false);
                let _ = std::fs::set_permissions(&metadata_file, perms);
            }
        }
        std::fs::remove_file(&metadata_file).map_err(|err| CapabilityError {
            code: CapabilityErrorCode::InternalError,
            message: format!(
                "Failed to remove disposable OS metadata file '{}': {err}",
                metadata_file.display()
            ),
            retryable: false,
            recovery_hint: None,
        })?;
    }

    std::fs::remove_dir(path).map_err(|err| CapabilityError {
        code: CapabilityErrorCode::InternalError,
        message: format!(
            "Failed to remove empty directory '{}': {err}",
            path.display()
        ),
        retryable: false,
        recovery_hint: None,
    })?;

    Ok(FsRmdirResult {
        path: path.to_string_lossy().to_string(),
        removed: true,
        skipped_non_empty: false,
    })
}

/// Reads basic filesystem metadata for a pre-validated, canonical path.
pub fn read_metadata(path: &Path) -> Result<FsMetadata, CapabilityError> {
    let meta = std::fs::metadata(path).map_err(|err| CapabilityError {
        code: CapabilityErrorCode::InvalidRequest,
        message: format!("Failed to read metadata for '{}': {err}", path.display()),
        retryable: false,
        recovery_hint: None,
    })?;

    let modified_epoch_ms = meta
        .modified()
        .ok()
        .and_then(|t| t.duration_since(UNIX_EPOCH).ok())
        .map(|d| d.as_millis() as u64);

    Ok(FsMetadata {
        path: path.to_string_lossy().to_string(),
        is_dir: meta.is_dir(),
        is_file: meta.is_file(),
        size_bytes: meta.len(),
        modified_epoch_ms,
        readonly: meta.permissions().readonly(),
    })
}

/// Moves or renames a file between two pre-validated paths, refusing silent overwrites.
pub fn move_entry(
    source: &Path,
    destination: &Path,
    overwrite: bool,
) -> Result<FsMoveResult, CapabilityError> {
    if destination.exists() && !overwrite {
        return Err(CapabilityError {
            code: CapabilityErrorCode::UnsafeTargetRejected,
            message: format!(
                "Destination '{}' already exists and overwrite=false.",
                destination.display()
            ),
            retryable: false,
            recovery_hint: None,
        });
    }

    let rename_res = {
        #[cfg(target_os = "windows")]
        {
            if destination.exists() && overwrite {
                crate::platform::windows::fs::replace_file_atomic(source, destination)
            } else {
                std::fs::rename(source, destination)
            }
        }
        #[cfg(not(target_os = "windows"))]
        {
            std::fs::rename(source, destination)
        }
    };

    rename_res.map_err(|err| CapabilityError {
        code: CapabilityErrorCode::InternalError,
        message: format!(
            "Failed to move '{}' to '{}': {err}",
            source.display(),
            destination.display()
        ),
        retryable: false,
        recovery_hint: None,
    })?;

    Ok(FsMoveResult {
        source_path: source.to_string_lossy().to_string(),
        destination_path: destination.to_string_lossy().to_string(),
        moved: true,
    })
}

fn detect_magic_mime(bytes: &[u8], ext: Option<&str>) -> (Option<String>, Option<String>, bool) {
    if bytes.is_empty() {
        return (None, None, false);
    }

    if bytes.starts_with(b"%PDF-") {
        let mismatch = matches!(
            ext,
            Some("jpg" | "jpeg" | "png" | "gif" | "webp" | "zip" | "dmg" | "mp4" | "mp3")
        );
        return (
            Some("application/pdf".to_string()),
            Some("DOCUMENT".to_string()),
            mismatch,
        );
    }
    if bytes.starts_with(&[0x89, b'P', b'N', b'G', 0x0D, 0x0A, 0x1A, 0x0A]) {
        let mismatch = matches!(ext, Some("jpg" | "jpeg" | "gif" | "webp" | "pdf" | "txt"));
        return (
            Some("image/png".to_string()),
            Some("IMAGE".to_string()),
            mismatch,
        );
    }
    if bytes.starts_with(&[0xFF, 0xD8, 0xFF]) {
        let mismatch = matches!(ext, Some("png" | "gif" | "webp" | "pdf" | "txt"));
        return (
            Some("image/jpeg".to_string()),
            Some("IMAGE".to_string()),
            mismatch,
        );
    }
    if bytes.starts_with(b"GIF87a") || bytes.starts_with(b"GIF89a") {
        let mismatch = matches!(ext, Some("jpg" | "jpeg" | "png" | "pdf"));
        return (
            Some("image/gif".to_string()),
            Some("IMAGE".to_string()),
            mismatch,
        );
    }
    if bytes.len() >= 12 && bytes.starts_with(b"RIFF") && &bytes[8..12] == b"WEBP" {
        let mismatch = matches!(ext, Some("jpg" | "jpeg" | "png" | "gif" | "pdf"));
        return (
            Some("image/webp".to_string()),
            Some("IMAGE".to_string()),
            mismatch,
        );
    }
    if bytes.starts_with(b"PK\x03\x04") || bytes.starts_with(b"PK\x05\x06") {
        // Office Open XML formats (.docx, .xlsx, .pptx) and .jar/.epub are ZIP containers.
        if matches!(ext, Some("docx" | "doc" | "odt")) {
            return (
                Some(
                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                        .to_string(),
                ),
                Some("DOCUMENT".to_string()),
                false,
            );
        }
        if matches!(ext, Some("xlsx" | "xlsm" | "ods")) {
            return (
                Some(
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet".to_string(),
                ),
                Some("SPREADSHEET".to_string()),
                false,
            );
        }
        if matches!(ext, Some("pptx" | "odp")) {
            return (
                Some(
                    "application/vnd.openxmlformats-officedocument.presentationml.presentation"
                        .to_string(),
                ),
                Some("DOCUMENT".to_string()),
                false,
            );
        }
        let mismatch = matches!(ext, Some("pdf" | "jpg" | "png" | "txt"));
        return (
            Some("application/zip".to_string()),
            Some("ARCHIVE".to_string()),
            mismatch,
        );
    }
    if bytes.starts_with(&[0x1F, 0x8B]) {
        let mismatch = matches!(ext, Some("pdf" | "jpg" | "png" | "txt"));
        return (
            Some("application/gzip".to_string()),
            Some("ARCHIVE".to_string()),
            mismatch,
        );
    }
    if bytes.starts_with(b"xar!") {
        return (
            Some("application/x-newton-compatible-pkg".to_string()),
            Some("INSTALLER".to_string()),
            false,
        );
    }
    if bytes.len() >= 12 && &bytes[4..8] == b"ftyp" {
        return (
            Some("video/mp4".to_string()),
            Some("MEDIA".to_string()),
            matches!(ext, Some("pdf" | "png" | "jpg" | "zip")),
        );
    }
    if bytes.starts_with(b"ID3") {
        return (
            Some("audio/mpeg".to_string()),
            Some("MEDIA".to_string()),
            matches!(ext, Some("pdf" | "png" | "jpg" | "zip")),
        );
    }

    // Check UTF-8 text heuristics cleanly (reject binary NUL bytes).
    let sample = &bytes[..bytes.len().min(TEXT_PEEK_BYTES)];
    if !sample.contains(&0) {
        if let Ok(text) = std::str::from_utf8(sample) {
            let trimmed = text.trim_start();
            let trimmed_lower = trimmed.to_ascii_lowercase();
            if trimmed_lower.starts_with("<!doctype html") || trimmed_lower.starts_with("<html") {
                let mismatch = matches!(ext, Some("pdf" | "jpg" | "jpeg" | "png" | "zip" | "dmg"));
                return (
                    Some("text/html".to_string()),
                    Some("DOCUMENT".to_string()),
                    mismatch,
                );
            }
            if (trimmed.starts_with('{') || trimmed.starts_with('[')) && ext == Some("json") {
                return (
                    Some("application/json".to_string()),
                    Some("CODE".to_string()),
                    false,
                );
            }
            if ext == Some("csv") {
                return (
                    Some("text/csv".to_string()),
                    Some("SPREADSHEET".to_string()),
                    false,
                );
            }
            let mismatch = matches!(ext, Some("pdf" | "jpg" | "jpeg" | "png" | "zip"));
            return (
                Some("text/plain".to_string()),
                Some("DOCUMENT".to_string()),
                mismatch,
            );
        }
    }

    (None, None, false)
}

fn extract_bounded_text_snippet(
    bytes: &[u8],
    detected_mime: Option<&str>,
    ext: Option<&str>,
) -> Option<String> {
    if detected_mime == Some("application/pdf") || ext == Some("pdf") {
        let header_slice = &bytes[..bytes.len().min(PDF_HEADER_PEEK_BYTES)];
        let lossy = String::from_utf8_lossy(header_slice);
        // Extract parenthesized PDF metadata/text literals cleanly while ignoring binary noise.
        let mut collected = String::new();
        let mut inside = false;
        let mut escaped = false;
        let mut current = String::new();
        for ch in lossy.chars() {
            if inside {
                if escaped {
                    escaped = false;
                    continue;
                }
                if ch == '\\' {
                    escaped = true;
                    continue;
                }
                if ch == ')' {
                    inside = false;
                    let cleaned = current.trim();
                    if cleaned.len() >= 3
                        && cleaned.chars().all(|c| !c.is_control() && c != '\u{FFFD}')
                    {
                        if !collected.is_empty() {
                            collected.push(' ');
                        }
                        collected.push_str(cleaned);
                        if collected.len() >= 512 {
                            break;
                        }
                    }
                    current.clear();
                } else if current.len() < 200 {
                    current.push(ch);
                }
            } else if ch == '(' {
                inside = true;
                current.clear();
            }
        }
        return normalize_snippet(&collected, 512);
    }

    let is_text_like = detected_mime
        .is_some_and(|m| m.starts_with("text/") || m == "application/json")
        || matches!(
            ext,
            Some(
                "txt"
                    | "md"
                    | "markdown"
                    | "csv"
                    | "json"
                    | "html"
                    | "htm"
                    | "xml"
                    | "log"
                    | "yaml"
                    | "yml"
            )
        );

    if !is_text_like {
        return None;
    }

    let sample = &bytes[..bytes.len().min(TEXT_PEEK_BYTES)];
    if sample.contains(&0) {
        return None;
    }
    let text = String::from_utf8_lossy(sample);
    normalize_snippet(&text, 1024)
}

fn normalize_snippet(raw: &str, max_chars: usize) -> Option<String> {
    let collapsed: String = raw
        .split_whitespace()
        .collect::<Vec<_>>()
        .join(" ")
        .chars()
        .take(max_chars)
        .collect();
    if collapsed.is_empty() {
        None
    } else {
        Some(collapsed)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn scan_skips_os_metadata_and_normalizes_relative_paths() {
        let tmp = std::env::temp_dir().join(format!("dap-fsops-scan-{}", std::process::id()));
        let sub = tmp.join("Nested");
        let _ = std::fs::remove_dir_all(&tmp);
        std::fs::create_dir_all(&sub).unwrap();
        std::fs::write(tmp.join(".DS_Store"), b"junk").unwrap();
        std::fs::write(tmp.join("Thumbs.db"), b"junk").unwrap();
        std::fs::write(tmp.join("desktop.ini"), b"junk").unwrap();
        std::fs::write(sub.join("notes.txt"), b"hello").unwrap();

        let root = std::fs::canonicalize(&tmp).unwrap();
        let res = scan_directory(&root, std::slice::from_ref(&root), 4, false, 100).unwrap();
        let rel_paths: Vec<&str> = res
            .entries
            .iter()
            .map(|e| e.relative_path.as_str())
            .collect();
        assert!(rel_paths.contains(&"Nested"));
        assert!(rel_paths.contains(&"Nested/notes.txt"));
        assert!(!rel_paths.iter().any(|p| p.contains("Thumbs.db")));
        assert!(!rel_paths.iter().any(|p| p.contains("desktop.ini")));
        assert!(!rel_paths.iter().any(|p| p.contains(".DS_Store")));

        let _ = std::fs::remove_dir_all(&tmp);
    }

    #[test]
    fn rmdir_if_empty_removes_readonly_windows_metadata_files() {
        let tmp = std::env::temp_dir().join(format!("dap-fsops-rmdir-{}", std::process::id()));
        let child = tmp.join("empty_with_meta");
        let _ = std::fs::remove_dir_all(&tmp);
        std::fs::create_dir_all(&child).unwrap();
        let meta_file = child.join("desktop.ini");
        std::fs::write(&meta_file, b"[.ShellClassInfo]").unwrap();
        let mut perms = std::fs::metadata(&meta_file).unwrap().permissions();
        perms.set_readonly(true);
        std::fs::set_permissions(&meta_file, perms).unwrap();

        let root = std::fs::canonicalize(&tmp).unwrap();
        let target = std::fs::canonicalize(&child).unwrap();
        let removed = rmdir_if_empty(&target, &[root]).unwrap();
        assert!(removed.removed);
        assert!(!target.exists());

        let _ = std::fs::remove_dir_all(&tmp);
    }
}
