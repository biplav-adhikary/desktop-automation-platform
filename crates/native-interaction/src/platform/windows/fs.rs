use std::path::{Path, PathBuf};

use windows::core::PCWSTR;
use windows::Win32::Storage::FileSystem::{
    MoveFileExW, MOVEFILE_REPLACE_EXISTING, MOVEFILE_WRITE_THROUGH,
};

use crate::contract::{
    CapabilityError, FsEntry, FsExtractTextResult, FsHashedItem, FsInspectedItem, FsMetadata,
    FsMkdirResult, FsMoveResult, FsRmdirResult, FsScanResult,
};
use crate::platform::common::{doc_extract, fs_ops};
use crate::platform::windows::{ocr, provenance, shell};

pub fn list(path: &Path) -> Result<Vec<FsEntry>, CapabilityError> {
    fs_ops::list_directory(path)
}

pub fn read_meta(path: &Path) -> Result<FsMetadata, CapabilityError> {
    fs_ops::read_metadata(path)
}

pub fn move_file(
    source: &Path,
    destination: &Path,
    overwrite: bool,
) -> Result<FsMoveResult, CapabilityError> {
    fs_ops::move_entry(source, destination, overwrite)
}

/// Replaces an existing file atomically on Windows NTFS using `MoveFileExW`
/// (`MOVEFILE_REPLACE_EXISTING | MOVEFILE_WRITE_THROUGH`).
pub fn replace_file_atomic(source: &Path, destination: &Path) -> std::io::Result<()> {
    let src_wide = shell::to_wide_null(&source.to_string_lossy());
    let dst_wide = shell::to_wide_null(&destination.to_string_lossy());
    // SAFETY: Both buffers are valid null-terminated UTF-16 strings alive for the call duration.
    unsafe {
        MoveFileExW(
            PCWSTR(src_wide.as_ptr()),
            PCWSTR(dst_wide.as_ptr()),
            MOVEFILE_REPLACE_EXISTING | MOVEFILE_WRITE_THROUGH,
        )
    }
    .map_err(|err| std::io::Error::from_raw_os_error(err.code().0))
}

pub fn scan(
    root: &Path,
    allowed_roots: &[PathBuf],
    max_depth: usize,
    include_hidden: bool,
    max_entries: usize,
) -> Result<FsScanResult, CapabilityError> {
    fs_ops::scan_directory(root, allowed_roots, max_depth, include_hidden, max_entries)
}

pub fn inspect_files(
    paths: &[PathBuf],
    read_provenance: bool,
    sniff_magic_bytes: bool,
    read_text_snippet: bool,
) -> Vec<FsInspectedItem> {
    paths
        .iter()
        .map(|path| {
            let mut item = fs_ops::inspect_file_core(path, sniff_magic_bytes, read_text_snippet);
            if read_provenance && item.error.is_none() && !path.is_dir() {
                item.source_domain = provenance::read_source_domain(path);
            }
            item
        })
        .collect()
}

pub fn hash_files(paths: &[PathBuf], max_file_bytes: Option<u64>) -> Vec<FsHashedItem> {
    fs_ops::hash_files_sha256(paths, max_file_bytes)
}

pub fn mkdir(path: &Path, recursive: bool) -> Result<FsMkdirResult, CapabilityError> {
    fs_ops::mkdir_scoped(path, recursive)
}

pub fn rmdir_if_empty(
    path: &Path,
    allowed_roots: &[PathBuf],
) -> Result<FsRmdirResult, CapabilityError> {
    fs_ops::rmdir_if_empty(path, allowed_roots)
}

pub fn extract_text(
    paths: &[PathBuf],
    max_chars_per_file: Option<usize>,
    max_total_chars: Option<usize>,
    max_file_bytes: Option<u64>,
    enable_ocr: bool,
) -> FsExtractTextResult {
    doc_extract::extract_text_batch(
        paths,
        max_chars_per_file,
        max_total_chars,
        max_file_bytes,
        enable_ocr,
        Some(&ocr::recognize_text_in_image),
    )
}
