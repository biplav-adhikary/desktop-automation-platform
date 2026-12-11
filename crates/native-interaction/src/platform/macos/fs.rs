use std::path::Path;

use crate::contract::{CapabilityError, FsEntry, FsMetadata, FsMoveResult};
use crate::platform::common::fs_ops;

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
