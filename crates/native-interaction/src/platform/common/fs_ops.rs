use std::path::Path;
use std::time::UNIX_EPOCH;

use crate::contract::{CapabilityError, CapabilityErrorCode, FsEntry, FsMetadata, FsMoveResult};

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

    std::fs::rename(source, destination).map_err(|err| CapabilityError {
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
