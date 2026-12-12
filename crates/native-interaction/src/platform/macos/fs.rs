use std::path::{Path, PathBuf};

use crate::contract::{
    CapabilityError, FsEntry, FsExtractTextResult, FsHashedItem, FsInspectedItem, FsMetadata,
    FsMkdirResult, FsMoveResult, FsRmdirResult, FsScanResult,
};
use crate::platform::common::{doc_extract, fs_ops};
use crate::platform::macos::{ocr, provenance};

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
                let prov = provenance::read_provenance(path);
                item.is_screenshot = prov.is_screenshot;
                item.source_domain = prov.source_domain;
                item.finder_tags = prov.finder_tags;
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
