use crate::scope::sanitize_hostname;

/// Parses Windows NTFS Mark-of-the-Web (`:Zone.Identifier`) INI text and returns a strictly
/// sanitized hostname (never leaking full URLs, paths, query strings, or credentials).
///
/// Prefers `HostUrl=` over `ReferrerUrl=`, ignores non-HTTP(S) schemes like `about:internet`
/// or `file://`.
pub fn parse_zone_identifier_source_domain(contents: &str) -> Option<String> {
    let mut host_url: Option<&str> = None;
    let mut referrer_url: Option<&str> = None;

    for raw_line in contents.lines() {
        let line = raw_line.trim();
        if line.is_empty() || line.starts_with('[') || line.starts_with(';') {
            continue;
        }
        let Some((key, value)) = line.split_once('=') else {
            continue;
        };
        let clean_key = key.trim().to_ascii_lowercase();
        let clean_value = value.trim();
        if clean_value.is_empty() {
            continue;
        }
        match clean_key.as_str() {
            "hosturl" if host_url.is_none() => host_url = Some(clean_value),
            "referrerurl" if referrer_url.is_none() => referrer_url = Some(clean_value),
            _ => {}
        }
    }

    if let Some(url) = host_url {
        if let Some(domain) = sanitize_hostname(url) {
            return Some(domain);
        }
    }
    if let Some(url) = referrer_url {
        if let Some(domain) = sanitize_hostname(url) {
            return Some(domain);
        }
    }
    None
}

/// Maps Windows UI Automation `UIA_CONTROLTYPE_ID` values (plus optional ARIA role and password
/// flag) into the platform-neutral `AX*` role vocabulary consumed by `AxContextSerializer`,
/// `scope.rs`, and all workflows.
pub fn map_uia_control_type_to_ax_role(
    control_type_id: i32,
    aria_role: Option<&str>,
    is_password: bool,
) -> &'static str {
    if is_password {
        return "AXSecureTextField";
    }
    if let Some(aria) = aria_role {
        if aria.trim().eq_ignore_ascii_case("heading") {
            return "AXHeading";
        }
    }

    match control_type_id {
        50000 => "AXButton",      // UIA_ButtonControlTypeId
        50002 => "AXCheckBox",    // UIA_CheckBoxControlTypeId
        50003 => "AXPopUpButton", // UIA_ComboBoxControlTypeId
        50004 => "AXTextField",   // UIA_EditControlTypeId
        50005 => "AXLink",        // UIA_HyperlinkControlTypeId
        50006 => "AXImage",       // UIA_ImageControlTypeId
        50007 => "AXRow",         // UIA_ListItemControlTypeId
        50008 => "AXList",        // UIA_ListControlTypeId
        50009 => "AXMenu",        // UIA_MenuControlTypeId
        50010 => "AXMenuBar",     // UIA_MenuBarControlTypeId
        50011 => "AXMenuItem",    // UIA_MenuItemControlTypeId
        50013 => "AXRadioButton", // UIA_RadioButtonControlTypeId
        50014 => "AXScrollBar",   // UIA_ScrollBarControlTypeId
        50018 => "AXTabGroup",    // UIA_TabControlTypeId
        50019 => "AXRadioButton", // UIA_TabItemControlTypeId
        50020 => "AXStaticText",  // UIA_TextControlTypeId
        50021 => "AXToolbar",     // UIA_ToolBarControlTypeId
        50023 => "AXOutline",     // UIA_TreeControlTypeId
        50024 => "AXRow",         // UIA_TreeItemControlTypeId
        50026 => "AXGroup",       // UIA_GroupControlTypeId
        50028 => "AXTable",       // UIA_DataGridControlTypeId
        50029 => "AXRow",         // UIA_DataItemControlTypeId
        50030 => "AXWebArea",     // UIA_DocumentControlTypeId
        50032 => "AXWindow",      // UIA_WindowControlTypeId
        50033 => "AXGroup",       // UIA_PaneControlTypeId
        50034 => "AXHeading",     // UIA_HeaderControlTypeId
        50035 => "AXHeading",     // UIA_HeaderItemControlTypeId
        50036 => "AXTable",       // UIA_TableControlTypeId
        50037 => "AXToolbar",     // UIA_TitleBarControlTypeId
        _ => "AXUnknown",
    }
}

/// Maps a normalized key name into a Win32 Virtual-Key code (`VK_*`).
pub fn map_key_name_to_windows_vk(name: &str) -> Option<u16> {
    let lower = name.trim().to_ascii_lowercase();
    if lower.len() == 1 {
        let b = lower.as_bytes()[0];
        if b.is_ascii_lowercase() {
            return Some(u16::from(b.to_ascii_uppercase())); // 'A'..='Z' == 0x41..=0x5A
        }
        if b.is_ascii_digit() {
            return Some(u16::from(b)); // '0'..='9' == 0x30..=0x39
        }
    }

    match lower.as_str() {
        "return" | "enter" => Some(0x0D),  // VK_RETURN
        "tab" => Some(0x09),               // VK_TAB
        "space" => Some(0x20),             // VK_SPACE
        "backspace" => Some(0x08),         // VK_BACK
        "delete" | "del" => Some(0x2E),    // VK_DELETE
        "escape" | "esc" => Some(0x1B),    // VK_ESCAPE
        "left" => Some(0x25),              // VK_LEFT
        "up" => Some(0x26),                // VK_UP
        "right" => Some(0x27),             // VK_RIGHT
        "down" => Some(0x28),              // VK_DOWN
        "home" => Some(0x24),              // VK_HOME
        "end" => Some(0x23),               // VK_END
        "pageup" | "pgup" => Some(0x21),   // VK_PRIOR
        "pagedown" | "pgdn" => Some(0x22), // VK_NEXT
        "f1" => Some(0x70),
        "f2" => Some(0x71),
        "f3" => Some(0x72),
        "f4" => Some(0x73),
        "f5" => Some(0x74),
        "f6" => Some(0x75),
        "f7" => Some(0x76),
        "f8" => Some(0x77),
        "f9" => Some(0x78),
        "f10" => Some(0x79),
        "f11" => Some(0x7A),
        "f12" => Some(0x7B),
        ";" => Some(0xBA),  // VK_OEM_1
        "=" => Some(0xBB),  // VK_OEM_PLUS
        "," => Some(0xBC),  // VK_OEM_COMMA
        "-" => Some(0xBD),  // VK_OEM_MINUS
        "." => Some(0xBE),  // VK_OEM_PERIOD
        "/" => Some(0xBF),  // VK_OEM_2
        "`" => Some(0xC0),  // VK_OEM_3
        "[" => Some(0xDB),  // VK_OEM_4
        "\\" => Some(0xDC), // VK_OEM_5
        "]" => Some(0xDD),  // VK_OEM_6
        "'" => Some(0xDE),  // VK_OEM_7
        _ => None,
    }
}

/// Maps a hotkey modifier string into a Win32 Virtual-Key code (`VK_*`).
pub fn map_modifier_to_windows_vk(modifier: &str) -> Option<u16> {
    match modifier.trim().to_ascii_lowercase().as_str() {
        "ctrl" | "control" => Some(0x11), // VK_CONTROL
        "shift" => Some(0x10),            // VK_SHIFT
        "alt" | "option" => Some(0x12),   // VK_MENU
        "cmd" | "command" | "meta" | "win" | "windows" | "super" => Some(0x5B), // VK_LWIN
        _ => None,
    }
}

/// Normalizes a virtual-desktop pixel coordinate into Win32 `SendInput`'s `[0, 65535]` range
/// (`MOUSEEVENTF_ABSOLUTE | MOUSEEVENTF_VIRTUALDESK`), safely supporting negative multi-monitor
/// origins.
pub fn normalize_virtual_screen_coord(coord: f64, origin: i32, span: i32) -> i32 {
    let safe_span = span.max(1) as f64;
    let relative = coord - origin as f64;
    if safe_span <= 1.0 {
        return 0;
    }
    let normalized = (relative * 65_535.0) / (safe_span - 1.0);
    normalized.round().clamp(0.0, 65_535.0) as i32
}

/// Extracts a normalized lowercase executable identifier (`bundle_id`) and human-friendly display
/// name from a full Windows executable path.
pub fn normalize_exe_to_bundle_id(exe_path: &str) -> (Option<String>, String) {
    let trimmed = exe_path.trim();
    if trimmed.is_empty() {
        return (None, String::new());
    }
    let basename = trimmed.rsplit(['\\', '/']).next().unwrap_or(trimmed).trim();
    if basename.is_empty() {
        return (None, String::new());
    }
    let lower = basename.to_ascii_lowercase();
    let display = match lower.as_str() {
        "msedge.exe" => "Microsoft Edge".to_string(),
        "chrome.exe" => "Google Chrome".to_string(),
        "firefox.exe" => "Firefox".to_string(),
        "brave.exe" => "Brave".to_string(),
        "opera.exe" => "Opera".to_string(),
        "vivaldi.exe" => "Vivaldi".to_string(),
        "code.exe" => "Visual Studio Code".to_string(),
        "notepad.exe" => "Notepad".to_string(),
        "explorer.exe" => "File Explorer".to_string(),
        "acrobat.exe" | "acrord32.exe" => "Adobe Acrobat".to_string(),
        "winword.exe" => "Microsoft Word".to_string(),
        "excel.exe" => "Microsoft Excel".to_string(),
        "powerpnt.exe" => "Microsoft PowerPoint".to_string(),
        "outlook.exe" => "Microsoft Outlook".to_string(),
        "windowsterminal.exe" => "Windows Terminal".to_string(),
        "slack.exe" => "Slack".to_string(),
        "notion.exe" => "Notion".to_string(),
        _ => basename
            .strip_suffix(".exe")
            .or_else(|| basename.strip_suffix(".EXE"))
            .unwrap_or(basename)
            .to_string(),
    };
    (Some(lower), display)
}

/// Returns `true` for Windows browsers whose UIA tree may hydrate lazily on first inspection.
pub fn is_windows_browser_exe(bundle_id: Option<&str>) -> bool {
    bundle_id.is_some_and(|id| {
        matches!(
            id.trim().to_ascii_lowercase().as_str(),
            "chrome.exe" | "msedge.exe" | "brave.exe" | "firefox.exe" | "vivaldi.exe" | "opera.exe"
        )
    })
}

/// Encodes raw PNG dimensions from header bytes (shared by macOS and Windows capture modules).
pub fn parse_png_dimensions(bytes: &[u8]) -> Option<(u32, u32)> {
    const PNG_MAGIC: &[u8; 8] = b"\x89PNG\r\n\x1a\n";
    if bytes.len() < 24 || &bytes[..8] != PNG_MAGIC || &bytes[12..16] != b"IHDR" {
        return None;
    }
    let width = u32::from_be_bytes([bytes[16], bytes[17], bytes[18], bytes[19]]);
    let height = u32::from_be_bytes([bytes[20], bytes[21], bytes[22], bytes[23]]);
    Some((width, height))
}

/// Encodes raw bytes to standard base64 (no external crate dependency).
pub fn encode_base64(input: &[u8]) -> String {
    const TABLE: &[u8; 64] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    let mut out = String::with_capacity(input.len().div_ceil(3) * 4);
    for chunk in input.chunks(3) {
        let b0 = chunk[0] as usize;
        let b1 = chunk.get(1).copied().unwrap_or(0) as usize;
        let b2 = chunk.get(2).copied().unwrap_or(0) as usize;
        let n = (b0 << 16) | (b1 << 8) | b2;
        out.push(TABLE[(n >> 18) & 0x3f] as char);
        out.push(TABLE[(n >> 12) & 0x3f] as char);
        out.push(if chunk.len() > 1 {
            TABLE[(n >> 6) & 0x3f] as char
        } else {
            '='
        });
        out.push(if chunk.len() > 2 {
            TABLE[n & 0x3f] as char
        } else {
            '='
        });
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_motw_zone_identifier_and_strips_sensitive_url_parts() {
        let ini = "\
[ZoneTransfer]
ZoneId=3
ReferrerUrl=https://dashboard.stripe.com/payments?secret=abc
HostUrl=https://user:pass@files.IRS.gov:8443/forms/w2.pdf?token=xyz
";
        assert_eq!(
            parse_zone_identifier_source_domain(ini),
            Some("files.irs.gov".to_string())
        );

        let referrer_only = "\
[ZoneTransfer]
ZoneId=3
HostUrl=about:internet
ReferrerUrl=https://github.com/org/repo/releases
";
        assert_eq!(
            parse_zone_identifier_source_domain(referrer_only),
            Some("github.com".to_string())
        );

        let local_only = "[ZoneTransfer]\nZoneId=3\nHostUrl=file:///C:/Temp/doc.pdf\n";
        assert_eq!(parse_zone_identifier_source_domain(local_only), None);
    }

    #[test]
    fn maps_uia_control_types_and_passwords_to_canonical_ax_roles() {
        assert_eq!(
            map_uia_control_type_to_ax_role(50004, None, true),
            "AXSecureTextField"
        );
        assert_eq!(
            map_uia_control_type_to_ax_role(50020, Some("heading"), false),
            "AXHeading"
        );
        assert_eq!(
            map_uia_control_type_to_ax_role(50030, None, false),
            "AXWebArea"
        );
        assert_eq!(
            map_uia_control_type_to_ax_role(50000, None, false),
            "AXButton"
        );
        assert_eq!(
            map_uia_control_type_to_ax_role(50005, None, false),
            "AXLink"
        );
        assert_eq!(
            map_uia_control_type_to_ax_role(50028, None, false),
            "AXTable"
        );
        assert_eq!(map_uia_control_type_to_ax_role(50029, None, false), "AXRow");
        assert_eq!(
            map_uia_control_type_to_ax_role(50010, None, false),
            "AXMenuBar"
        );
        assert_eq!(
            map_uia_control_type_to_ax_role(99999, None, false),
            "AXUnknown"
        );
    }

    #[test]
    fn maps_keys_and_modifiers_to_windows_virtual_keys() {
        assert_eq!(map_key_name_to_windows_vk("a"), Some(0x41));
        assert_eq!(map_key_name_to_windows_vk("Z"), Some(0x5A));
        assert_eq!(map_key_name_to_windows_vk("0"), Some(0x30));
        assert_eq!(map_key_name_to_windows_vk("enter"), Some(0x0D));
        assert_eq!(map_key_name_to_windows_vk("escape"), Some(0x1B));
        assert_eq!(map_key_name_to_windows_vk("f5"), Some(0x74));
        assert_eq!(map_key_name_to_windows_vk("unknown_key"), None);

        assert_eq!(map_modifier_to_windows_vk("ctrl"), Some(0x11));
        assert_eq!(map_modifier_to_windows_vk("shift"), Some(0x10));
        assert_eq!(map_modifier_to_windows_vk("alt"), Some(0x12));
        assert_eq!(map_modifier_to_windows_vk("win"), Some(0x5B));
        assert_eq!(map_modifier_to_windows_vk("invalid"), None);
    }

    #[test]
    fn normalizes_virtual_desktop_coordinates_across_negative_origins() {
        assert_eq!(normalize_virtual_screen_coord(-1920.0, -1920, 3840), 0);
        assert_eq!(normalize_virtual_screen_coord(1919.0, -1920, 3840), 65_535);
        let mid = normalize_virtual_screen_coord(0.0, -1920, 3840);
        assert!(mid > 32_700 && mid < 32_850);
        assert_eq!(normalize_virtual_screen_coord(50.0, 0, 1), 0);
    }

    #[test]
    fn normalizes_windows_exe_paths_to_bundle_id_and_display_name() {
        assert_eq!(
            normalize_exe_to_bundle_id(
                r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe"
            ),
            (Some("msedge.exe".to_string()), "Microsoft Edge".to_string())
        );
        assert_eq!(
            normalize_exe_to_bundle_id(r"C:\Tools\CustomTool.exe"),
            (Some("customtool.exe".to_string()), "CustomTool".to_string())
        );
        assert!(is_windows_browser_exe(Some("msedge.exe")));
        assert!(is_windows_browser_exe(Some("CHROME.EXE")));
        assert!(!is_windows_browser_exe(Some("notepad.exe")));
    }

    #[test]
    fn encodes_base64_accurately() {
        assert_eq!(encode_base64(b""), "");
        assert_eq!(encode_base64(b"f"), "Zg==");
        assert_eq!(encode_base64(b"fo"), "Zm8=");
        assert_eq!(encode_base64(b"foo"), "Zm9v");
        assert_eq!(encode_base64(b"hello!"), "aGVsbG8h");
    }
}
