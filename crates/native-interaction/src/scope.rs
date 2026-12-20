use std::path::{Component, Path, PathBuf};

use crate::contract::{CapabilityError, CapabilityErrorCode, InvocationScope};

pub const MAX_ELEMENT_VALUE_BYTES: usize = 4096;
pub const MAX_INSPECT_DEPTH_DEFAULT: usize = 4;
pub const MAX_INSPECT_DEPTH_HARD_CAP: usize = 28;
pub const MAX_INSPECT_NODES_DEFAULT: usize = 250;
pub const MAX_INSPECT_NODES_HARD_CAP: usize = 3000;

const RESTRICTED_BUNDLE_IDS: &[&str] = &[
    "com.apple.SecurityAgent",
    "com.apple.keychainaccess",
    "com.apple.LocalAuthentication.UIAgent",
    "com.apple.loginwindow",
    "com.apple.Passwords",
];

const RESTRICTED_WINDOWS_EXECUTABLES: &[&str] = &[
    "consent.exe",
    "credentialuibroker.exe",
    "logonui.exe",
    "lockapp.exe",
    "1password.exe",
    "bitwarden.exe",
    "keepassxc.exe",
    "keepass.exe",
    "dashlane.exe",
    "lastpass.exe",
    "nordpass.exe",
    "enpass.exe",
    "roboform.exe",
];

const RESTRICTED_BUNDLE_PREFIXES: &[&str] = &[
    "com.1password.",
    "com.agilebits.",
    "com.bitwarden.",
    "org.keepassxc.",
    "com.dashlane.",
    "com.lastpass.",
    "com.nordpass.",
];

/// Returns `true` when `bundle_id` (or Windows executable name) belongs to a protected OS
/// security prompt or password manager.
pub fn is_restricted_bundle_id(bundle_id: &str) -> bool {
    let trimmed = bundle_id.trim();
    if trimmed.is_empty() {
        return false;
    }
    let lower = trimmed.to_ascii_lowercase();
    let basename = lower.rsplit(['\\', '/']).next().unwrap_or(lower.as_str());
    RESTRICTED_BUNDLE_IDS
        .iter()
        .any(|restricted| restricted.eq_ignore_ascii_case(trimmed))
        || RESTRICTED_WINDOWS_EXECUTABLES
            .iter()
            .any(|restricted| *restricted == lower || *restricted == basename)
        || RESTRICTED_BUNDLE_PREFIXES
            .iter()
            .any(|prefix| lower.starts_with(prefix))
}

/// Strips Windows extended-length verbatim prefixes (`\\?\C:\...` and `\\?\UNC\server\share`)
/// when the resulting path stays within traditional Win32 length limits (`<= 248` chars).
///
/// Leaves POSIX paths and Windows long paths (`> 248` chars) untouched so OS APIs continue
/// working seamlessly without leaking ugly `\\?\` prefixes into the UI or breaking `explorer.exe`.
pub fn strip_windows_verbatim_prefix(raw: &str) -> String {
    if let Some(rest) = raw.strip_prefix(r"\\?\UNC\") {
        let candidate = format!(r"\\{rest}");
        if candidate.len() <= 248 {
            return candidate;
        }
        return raw.to_string();
    }
    if let Some(rest) = raw.strip_prefix(r"\\?\") {
        let bytes = rest.as_bytes();
        if bytes.len() >= 3
            && bytes[0].is_ascii_alphabetic()
            && bytes[1] == b':'
            && bytes[2] == b'\\'
            && rest.len() <= 248
        {
            return rest.to_string();
        }
    }
    raw.to_string()
}

/// Normalizes a canonicalized path for cross-layer consistency (strips Windows `\\?\` verbatim
/// prefix when safe; no-op on macOS/Linux).
pub fn normalize_canonical_path(path: PathBuf) -> PathBuf {
    #[cfg(target_os = "windows")]
    {
        let normalized = strip_windows_verbatim_prefix(&path.to_string_lossy());
        PathBuf::from(normalized)
    }
    #[cfg(not(target_os = "windows"))]
    {
        path
    }
}

pub fn truncate_untrusted_text(value: Option<String>) -> Option<String> {
    value.map(|s| {
        if s.len() <= MAX_ELEMENT_VALUE_BYTES {
            s
        } else {
            let mut end = MAX_ELEMENT_VALUE_BYTES;
            while end > 0 && !s.is_char_boundary(end) {
                end -= 1;
            }
            format!("{}...[truncated]", &s[..end])
        }
    })
}

pub fn validate_target_app_allowed(
    self_pid: i32,
    target_pid: i32,
    target_bundle_id: Option<&str>,
    scope: &InvocationScope,
) -> Result<(), CapabilityError> {
    if target_pid == self_pid {
        return Err(unsafe_target_error(
            "Self-targeting the Desktop Automation Platform host process is not permitted.",
        ));
    }

    if let Some(bundle_id) = target_bundle_id {
        if is_restricted_bundle_id(bundle_id) {
            return Err(unsafe_target_error(&format!(
                "Target application '{bundle_id}' is a protected security prompt or password manager."
            )));
        }

        if !scope.allowed_app_bundle_ids.is_empty()
            && !scope
                .allowed_app_bundle_ids
                .iter()
                .any(|allowed| allowed.eq_ignore_ascii_case(bundle_id))
        {
            return Err(unsafe_target_error(&format!(
                "Target application '{bundle_id}' is outside the granted workflow scope."
            )));
        }
    } else if !scope.allowed_app_bundle_ids.is_empty() {
        return Err(unsafe_target_error(
            "Target application bundle identifier could not be verified against granted scope.",
        ));
    }

    Ok(())
}

pub fn validate_element_role_not_sensitive(role: &str) -> Result<(), CapabilityError> {
    if role.eq_ignore_ascii_case("AXSecureTextField")
        || role.eq_ignore_ascii_case("UIA_PasswordField")
        || role.eq_ignore_ascii_case("PasswordField")
    {
        return Err(unsafe_target_error(
            "Interacting with secure password fields is blocked by default.",
        ));
    }
    Ok(())
}

pub fn validate_hotkey_allowed(key: &str, modifiers: &[String]) -> Result<(), CapabilityError> {
    let normalized_key = key.trim().to_ascii_lowercase();
    if normalized_key.is_empty() {
        return Err(CapabilityError {
            code: CapabilityErrorCode::InvalidRequest,
            message: "Hotkey 'key' must not be empty.".to_string(),
            retryable: false,
            recovery_hint: None,
        });
    }

    let has_cmd = modifiers.iter().any(|m| {
        matches!(
            m.to_ascii_lowercase().as_str(),
            "cmd" | "command" | "meta" | "win" | "windows" | "super"
        )
    });
    let has_ctrl = modifiers
        .iter()
        .any(|m| matches!(m.to_ascii_lowercase().as_str(), "ctrl" | "control"));
    let has_shift = modifiers
        .iter()
        .any(|m| matches!(m.to_ascii_lowercase().as_str(), "shift"));
    let has_alt = modifiers
        .iter()
        .any(|m| matches!(m.to_ascii_lowercase().as_str(), "alt" | "option"));

    // Block macOS screen-lock (Ctrl+Cmd+Q) and force-quit / logout system chords.
    if has_cmd && has_ctrl && normalized_key == "q" {
        return Err(unsafe_target_error(
            "System lock-screen shortcut is blocked.",
        ));
    }
    if has_cmd && has_shift && normalized_key == "q" {
        return Err(unsafe_target_error("System logout shortcut is blocked."));
    }
    if has_cmd && has_alt && matches!(normalized_key.as_str(), "escape" | "esc") {
        return Err(unsafe_target_error(
            "System Force Quit shortcut is blocked.",
        ));
    }
    // Block Windows Secure Attention Sequence, screen-lock (Win+L), and Task Manager chords.
    if has_ctrl && has_alt && matches!(normalized_key.as_str(), "delete" | "del") {
        return Err(unsafe_target_error(
            "System security shortcut (Ctrl+Alt+Delete) is blocked.",
        ));
    }
    if has_cmd && normalized_key == "l" {
        return Err(unsafe_target_error(
            "System lock-screen shortcut (Win+L) is blocked.",
        ));
    }
    if has_ctrl && has_shift && matches!(normalized_key.as_str(), "escape" | "esc") {
        return Err(unsafe_target_error(
            "System Task Manager shortcut (Ctrl+Shift+Escape) is blocked.",
        ));
    }
    Ok(())
}

pub fn canonicalize_allowed_roots(
    allowed_paths: &[String],
) -> Result<Vec<PathBuf>, CapabilityError> {
    if allowed_paths.is_empty() {
        return Err(unsafe_target_error(
            "Filesystem operations require at least one explicitly granted path in scope.allowedPaths.",
        ));
    }

    let mut roots = Vec::with_capacity(allowed_paths.len());
    for raw in allowed_paths {
        let p = Path::new(raw);
        if !p.is_absolute() {
            return Err(unsafe_target_error(&format!(
                "Allowed scope path '{raw}' must be absolute."
            )));
        }
        let canonical = normalize_canonical_path(std::fs::canonicalize(p).map_err(|err| {
            unsafe_target_error(&format!(
                "Allowed scope path '{raw}' could not be canonicalized: {err}"
            ))
        })?);
        if canonical.parent().is_none() {
            return Err(unsafe_target_error(
                "Root filesystem cannot be granted as an allowed scope.",
            ));
        }
        roots.push(canonical);
    }

    Ok(roots)
}

pub fn resolve_existing_scoped_path(
    raw_path: &str,
    allowed_roots: &[PathBuf],
) -> Result<PathBuf, CapabilityError> {
    reject_parent_traversal(raw_path)?;
    let candidate = Path::new(raw_path);
    if !candidate.is_absolute() {
        return Err(unsafe_target_error("Filesystem paths must be absolute."));
    }
    let canonical = normalize_canonical_path(std::fs::canonicalize(candidate).map_err(|err| {
        CapabilityError {
            code: CapabilityErrorCode::InvalidRequest,
            message: format!("Target path '{raw_path}' cannot be resolved: {err}"),
            retryable: false,
            recovery_hint: None,
        }
    })?);
    ensure_within_roots(&canonical, allowed_roots)?;
    Ok(canonical)
}

pub fn resolve_destination_scoped_path(
    raw_path: &str,
    allowed_roots: &[PathBuf],
) -> Result<PathBuf, CapabilityError> {
    reject_parent_traversal(raw_path)?;
    let candidate = Path::new(raw_path);
    if !candidate.is_absolute() {
        return Err(unsafe_target_error("Destination path must be absolute."));
    }
    let parent = candidate
        .parent()
        .ok_or_else(|| unsafe_target_error("Destination path must include a parent directory."))?;
    let file_name = candidate
        .file_name()
        .ok_or_else(|| unsafe_target_error("Destination path must include a target file name."))?;
    let canonical_parent = normalize_canonical_path(std::fs::canonicalize(parent).map_err(
        |err| CapabilityError {
            code: CapabilityErrorCode::InvalidRequest,
            message: format!("Destination parent directory cannot be resolved: {err}"),
            retryable: false,
            recovery_hint: None,
        },
    )?);
    ensure_within_roots(&canonical_parent, allowed_roots)?;
    Ok(canonical_parent.join(file_name))
}

/// Resolves a potentially non-existent directory path (used for `native.fs.mkdir@1`) by walking
/// up to the nearest existing ancestor, canonicalizing it, and verifying it stays inside `allowed_roots`.
pub fn resolve_new_scoped_path(
    raw_path: &str,
    allowed_roots: &[PathBuf],
) -> Result<PathBuf, CapabilityError> {
    reject_parent_traversal(raw_path)?;
    let candidate = Path::new(raw_path);
    if !candidate.is_absolute() {
        return Err(unsafe_target_error("Filesystem paths must be absolute."));
    }

    if candidate.exists() || candidate.symlink_metadata().is_ok() {
        let canonical =
            normalize_canonical_path(std::fs::canonicalize(candidate).map_err(|err| {
                CapabilityError {
                    code: CapabilityErrorCode::InvalidRequest,
                    message: format!("Target path '{raw_path}' cannot be resolved: {err}"),
                    retryable: false,
                    recovery_hint: None,
                }
            })?);
        ensure_within_roots(&canonical, allowed_roots)?;
        return Ok(canonical);
    }

    let mut pending_segments: Vec<std::ffi::OsString> = Vec::new();
    let mut cursor = candidate.to_path_buf();
    while !cursor.exists() {
        let name = cursor
            .file_name()
            .ok_or_else(|| unsafe_target_error("Filesystem path has no resolvable ancestor."))?
            .to_os_string();
        pending_segments.push(name);
        cursor = cursor
            .parent()
            .ok_or_else(|| unsafe_target_error("Filesystem path has no resolvable ancestor."))?
            .to_path_buf();
    }

    let mut resolved = normalize_canonical_path(std::fs::canonicalize(&cursor).map_err(|err| {
        CapabilityError {
            code: CapabilityErrorCode::InvalidRequest,
            message: format!("Target ancestor cannot be resolved: {err}"),
            retryable: false,
            recovery_hint: None,
        }
    })?);
    ensure_within_roots(&resolved, allowed_roots)?;
    for segment in pending_segments.into_iter().rev() {
        resolved.push(segment);
    }
    Ok(resolved)
}

/// Extracts and strictly sanitizes a hostname from an untrusted URL (such as macOS `kMDItemWhereFroms`).
///
/// Strips protocol, credentials, port, path, and query tokens so no secrets or path-traversal
/// payloads leak out of the native boundary.
pub fn sanitize_hostname(raw_url: &str) -> Option<String> {
    let trimmed = raw_url.trim();
    let after_scheme = trimmed
        .strip_prefix("https://")
        .or_else(|| trimmed.strip_prefix("http://"))?;
    let authority = after_scheme.split(['/', '?', '#']).next()?.trim();
    if authority.is_empty() {
        return None;
    }
    // Drop optional userinfo (user:pass@host) and :port
    let host_part = authority.rsplit('@').next().unwrap_or(authority);
    let host = host_part.split(':').next()?.trim().to_ascii_lowercase();
    if host.is_empty()
        || host.len() > 253
        || host.contains("..")
        || host.starts_with('.')
        || host.ends_with('.')
        || !host
            .bytes()
            .all(|b| b.is_ascii_lowercase() || b.is_ascii_digit() || b == b'.' || b == b'-')
    {
        return None;
    }
    Some(host)
}

fn reject_parent_traversal(raw_path: &str) -> Result<(), CapabilityError> {
    for component in Path::new(raw_path).components() {
        if matches!(component, Component::ParentDir) {
            return Err(unsafe_target_error(
                "Path traversal ('..') is not permitted in filesystem capability requests.",
            ));
        }
    }
    Ok(())
}

fn ensure_within_roots(path: &Path, roots: &[PathBuf]) -> Result<(), CapabilityError> {
    if roots.iter().any(|root| path.starts_with(root)) {
        Ok(())
    } else {
        Err(unsafe_target_error(&format!(
            "Path '{}' is outside granted scope.allowedPaths.",
            path.display()
        )))
    }
}

pub fn constant_time_eq(expected: &str, provided: &str) -> bool {
    let a = expected.as_bytes();
    let b = provided.as_bytes();
    if a.len() != b.len() {
        return false;
    }
    let mut diff = 0u8;
    for (x, y) in a.iter().zip(b.iter()) {
        diff |= x ^ y;
    }
    diff == 0
}

pub fn unsafe_target_error(message: &str) -> CapabilityError {
    CapabilityError {
        code: CapabilityErrorCode::UnsafeTargetRejected,
        message: message.to_string(),
        retryable: false,
        recovery_hint: None,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn rejects_self_and_security_bundle_targets() {
        let scope = InvocationScope::default();
        let err = validate_target_app_allowed(100, 100, Some("com.example.app"), &scope)
            .expect_err("self pid must be rejected");
        assert_eq!(err.code, CapabilityErrorCode::UnsafeTargetRejected);

        let sec_err =
            validate_target_app_allowed(100, 200, Some("com.apple.SecurityAgent"), &scope)
                .expect_err("SecurityAgent must be rejected");
        assert_eq!(sec_err.code, CapabilityErrorCode::UnsafeTargetRejected);

        for pm_bundle in [
            "com.apple.Passwords",
            "com.1password.1password",
            "com.agilebits.onepassword7",
            "com.bitwarden.desktop",
            "org.keepassxc.keepassxc",
            "com.dashlane.Dashlane",
            "com.lastpass.LastPass",
            "com.nordpass.macos.NordPass",
        ] {
            let pm_err = validate_target_app_allowed(100, 201, Some(pm_bundle), &scope)
                .expect_err("Password manager must be rejected");
            assert_eq!(pm_err.code, CapabilityErrorCode::UnsafeTargetRejected);
        }
    }

    #[test]
    fn enforces_bundle_scope_and_sensitive_roles() {
        let scope = InvocationScope {
            allowed_app_bundle_ids: vec!["com.apple.TextEdit".to_string()],
            allowed_paths: vec![],
        };
        validate_target_app_allowed(100, 200, Some("com.apple.TextEdit"), &scope)
            .expect("granted bundle should pass");
        assert!(validate_target_app_allowed(100, 200, Some("com.apple.Safari"), &scope).is_err());
        assert!(validate_element_role_not_sensitive("AXSecureTextField").is_err());
        assert!(validate_element_role_not_sensitive("AXTextField").is_ok());
    }

    #[test]
    fn prevents_path_traversal_and_escape_outside_allowed_roots() {
        let tmp = std::env::temp_dir().join("dap-scope-test");
        let allowed = tmp.join("allowed");
        let outside = tmp.join("outside");
        let _ = std::fs::remove_dir_all(&tmp);
        std::fs::create_dir_all(&allowed).unwrap();
        std::fs::create_dir_all(&outside).unwrap();
        std::fs::write(allowed.join("ok.txt"), b"ok").unwrap();
        std::fs::write(outside.join("secret.txt"), b"no").unwrap();

        let roots =
            canonicalize_allowed_roots(&[allowed.to_string_lossy().to_string()]).expect("roots");

        let ok = resolve_existing_scoped_path(&allowed.join("ok.txt").to_string_lossy(), &roots);
        assert!(ok.is_ok());

        let traversal = resolve_existing_scoped_path(
            &format!("{}/../outside/secret.txt", allowed.display()),
            &roots,
        );
        assert_eq!(
            traversal.unwrap_err().code,
            CapabilityErrorCode::UnsafeTargetRejected
        );

        let escaped =
            resolve_existing_scoped_path(&outside.join("secret.txt").to_string_lossy(), &roots);
        assert_eq!(
            escaped.unwrap_err().code,
            CapabilityErrorCode::UnsafeTargetRejected
        );

        let _ = std::fs::remove_dir_all(&tmp);
    }

    #[test]
    fn constant_time_compare_works() {
        assert!(constant_time_eq("abc123", "abc123"));
        assert!(!constant_time_eq("abc123", "abc124"));
        assert!(!constant_time_eq("abc123", "abc12"));
    }

    #[test]
    fn sanitizes_provenance_hostnames_and_rejects_traversal() {
        assert_eq!(
            sanitize_hostname("https://GitHub.com/org/repo?token=secret123"),
            Some("github.com".to_string())
        );
        assert_eq!(
            sanitize_hostname("http://user:pass@downloads.irs.gov:8443/forms/w2.pdf"),
            Some("downloads.irs.gov".to_string())
        );
        assert_eq!(sanitize_hostname("https://../../evil.com/path"), None);
        assert_eq!(sanitize_hostname("javascript:alert(1)"), None);
    }

    #[test]
    fn resolves_nested_new_scoped_directories_safely() {
        let tmp = std::env::temp_dir().join("dap-new-scope-test");
        let _ = std::fs::remove_dir_all(&tmp);
        std::fs::create_dir_all(&tmp).unwrap();
        let roots = canonicalize_allowed_roots(&[tmp.to_string_lossy().to_string()]).unwrap();

        let nested = tmp.join("Govt & Official").join("2026");
        let resolved = resolve_new_scoped_path(&nested.to_string_lossy(), &roots).unwrap();
        assert!(resolved.starts_with(&roots[0]));

        let escape = tmp.join("..").join("escape");
        assert!(resolve_new_scoped_path(&escape.to_string_lossy(), &roots).is_err());

        let _ = std::fs::remove_dir_all(&tmp);
    }

    #[test]
    fn strips_windows_verbatim_prefix_when_within_legacy_length_limit() {
        assert_eq!(
            strip_windows_verbatim_prefix(r"\\?\C:\Users\biplav\Downloads"),
            r"C:\Users\biplav\Downloads"
        );
        assert_eq!(
            strip_windows_verbatim_prefix(r"\\?\UNC\nas\share\reports\q4.pdf"),
            r"\\nas\share\reports\q4.pdf"
        );
        let long_path = format!(r"\\?\C:\{}", "a\\".repeat(130) + "file.txt");
        assert_eq!(strip_windows_verbatim_prefix(&long_path), long_path);
        assert_eq!(
            strip_windows_verbatim_prefix("/Users/biplav/Downloads"),
            "/Users/biplav/Downloads"
        );
    }

    #[test]
    fn rejects_windows_protected_executables_password_roles_and_system_hotkeys() {
        let scope = InvocationScope::default();
        for exe in [
            "consent.exe",
            "CredentialUIBroker.exe",
            "LogonUI.exe",
            "LockApp.exe",
            "1Password.exe",
            "Bitwarden.exe",
            "KeePassXC.exe",
            r"C:\Program Files\Bitwarden\Bitwarden.exe",
        ] {
            let err = validate_target_app_allowed(100, 202, Some(exe), &scope)
                .expect_err("Windows protected executable must be rejected");
            assert_eq!(err.code, CapabilityErrorCode::UnsafeTargetRejected);
        }

        assert!(validate_element_role_not_sensitive("UIA_PasswordField").is_err());
        assert!(validate_element_role_not_sensitive("PasswordField").is_err());
        assert!(validate_hotkey_allowed("delete", &["ctrl".into(), "alt".into()]).is_err());
        assert!(validate_hotkey_allowed("l", &["win".into()]).is_err());
        assert!(validate_hotkey_allowed("escape", &["ctrl".into(), "shift".into()]).is_err());
        assert!(validate_hotkey_allowed("c", &["ctrl".into()]).is_ok());
    }
}
