use std::fs::File;
use std::io::Read;
use std::path::Path;

use crate::platform::common::windows_helpers::parse_zone_identifier_source_domain;

const MAX_ADS_BYTES: usize = 4096;

/// Reads Windows NTFS Mark-of-the-Web (`<path>:Zone.Identifier`) Alternate Data Stream and
/// extracts only a strictly sanitized hostname (mirroring macOS `kMDItemWhereFroms`).
pub fn read_source_domain(path: &Path) -> Option<String> {
    let raw = path.to_string_lossy();
    let ads_path = format!("{raw}:Zone.Identifier");
    let mut file = File::open(&ads_path).ok()?;
    let mut buf = vec![0u8; MAX_ADS_BYTES];
    let n = file.read(&mut buf).ok()?;
    buf.truncate(n);
    let contents = String::from_utf8_lossy(&buf);
    parse_zone_identifier_source_domain(&contents)
}
