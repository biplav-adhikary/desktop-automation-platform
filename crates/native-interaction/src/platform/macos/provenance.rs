use std::io::Cursor;
use std::path::Path;

use crate::scope::sanitize_hostname;

#[derive(Debug, Default, Clone)]
pub struct MacOsProvenance {
    pub is_screenshot: bool,
    pub source_domain: Option<String>,
    pub finder_tags: Vec<String>,
}

/// Reads native macOS extended attributes (`xattr`) without spawning external processes:
/// - `com.apple.metadata:kMDItemWhereFroms` -> strictly sanitized hostname only (privacy guard)
/// - `com.apple.metadata:kMDItemIsScreenCapture` -> true screenshot flag
/// - `com.apple.metadata:_kMDItemUserTags` -> user Finder tags
pub fn read_provenance(path: &Path) -> MacOsProvenance {
    MacOsProvenance {
        is_screenshot: read_is_screenshot(path),
        source_domain: read_source_domain(path),
        finder_tags: read_finder_tags(path),
    }
}

fn read_is_screenshot(path: &Path) -> bool {
    let Ok(Some(bytes)) = xattr::get(path, "com.apple.metadata:kMDItemIsScreenCapture") else {
        return false;
    };
    let Ok(value) = plist::Value::from_reader(Cursor::new(&bytes)) else {
        return false;
    };
    matches!(value, plist::Value::Boolean(true))
}

fn read_source_domain(path: &Path) -> Option<String> {
    let bytes = xattr::get(path, "com.apple.metadata:kMDItemWhereFroms")
        .ok()
        .flatten()?;
    let value = plist::Value::from_reader(Cursor::new(&bytes)).ok()?;
    let arr = value.as_array()?;
    for item in arr {
        if let Some(raw_url) = item.as_string() {
            if let Some(domain) = sanitize_hostname(raw_url) {
                return Some(domain);
            }
        }
    }
    None
}

fn read_finder_tags(path: &Path) -> Vec<String> {
    let Ok(Some(bytes)) = xattr::get(path, "com.apple.metadata:_kMDItemUserTags") else {
        return Vec::new();
    };
    let Ok(value) = plist::Value::from_reader(Cursor::new(&bytes)) else {
        return Vec::new();
    };
    let Some(arr) = value.as_array() else {
        return Vec::new();
    };

    arr.iter()
        .filter_map(|v| v.as_string())
        .map(|raw| {
            // macOS stores Finder tags as "TagName\n<colorIndex>". Strip color index cleanly.
            raw.split('\n').next().unwrap_or(raw).trim().to_string()
        })
        .filter(|tag| !tag.is_empty())
        .collect()
}
