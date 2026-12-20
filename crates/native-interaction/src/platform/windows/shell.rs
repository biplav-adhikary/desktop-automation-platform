use std::ffi::OsStr;
use std::os::windows::ffi::OsStrExt;
use std::path::{Path, PathBuf};

use windows::core::{w, PCWSTR};
use windows::Win32::System::Com::{
    CoInitializeEx, CoTaskMemFree, CoUninitialize, COINIT_APARTMENTTHREADED,
};
use windows::Win32::UI::Shell::{
    FOLDERID_Desktop, FOLDERID_Documents, FOLDERID_Downloads, ILCreateFromPathW, ILFree,
    SHGetKnownFolderPath, SHOpenFolderAndSelectItems, ShellExecuteW, KF_FLAG_DEFAULT,
};
use windows::Win32::UI::WindowsAndMessaging::SW_SHOWNORMAL;

use crate::contract::{CapabilityError, CapabilityErrorCode};
use crate::scope::strip_windows_verbatim_prefix;

/// Encodes a Rust string slice into a null-terminated UTF-16 vector for Win32 `*W` APIs.
pub fn to_wide_null(input: &str) -> Vec<u16> {
    OsStr::new(input)
        .encode_wide()
        .chain(std::iter::once(0))
        .collect()
}

/// RAII guard for COM initialization on the current thread (only uninitializes on S_OK/S_FALSE).
pub struct ComAptGuard {
    should_uninit: bool,
}

impl ComAptGuard {
    pub fn new_sta() -> Self {
        // SAFETY: Initializes COM apartment for Shell PIDL operations on the current thread.
        let hr = unsafe { CoInitializeEx(None, COINIT_APARTMENTTHREADED) };
        Self {
            should_uninit: hr.is_ok(),
        }
    }
}

impl Drop for ComAptGuard {
    fn drop(&mut self) {
        if self.should_uninit {
            // SAFETY: Paired strictly with a successful `CoInitializeEx` on this thread.
            unsafe { CoUninitialize() };
        }
    }
}

/// Safely opens an allowlisted URI (`ms-settings:*`) or verified non-executable file/folder
/// directly via Win32 `ShellExecuteW` without spawning `cmd.exe` (prevents console flashes and
/// shell metacharacter injection on filenames like `AT&T_Bill.pdf`).
pub fn open_uri_or_path(target: &str) -> Result<(), CapabilityError> {
    let clean = strip_windows_verbatim_prefix(target);
    let wide = to_wide_null(&clean);
    // SAFETY: `wide` is null-terminated UTF-16 and lives across the synchronous `ShellExecuteW` call.
    let result = unsafe {
        ShellExecuteW(
            None,
            w!("open"),
            PCWSTR(wide.as_ptr()),
            PCWSTR::null(),
            PCWSTR::null(),
            SW_SHOWNORMAL,
        )
    };
    let code = result.0 as isize;
    if code <= 32 {
        return Err(CapabilityError {
            code: CapabilityErrorCode::InternalError,
            message: format!("Windows ShellExecuteW failed (code {code}) for '{clean}'."),
            retryable: true,
            recovery_hint: None,
        });
    }
    Ok(())
}

/// Opens a verified non-executable file or folder using its default Windows handler.
pub fn open_path_in_default_app(path: &Path) -> Result<(), String> {
    open_uri_or_path(&path.to_string_lossy()).map_err(|err| err.message)
}

/// Reveals and selects an exact file inside Windows File Explorer via `SHOpenFolderAndSelectItems`.
///
/// Unlike spawning `explorer.exe /select,...`, this handles `\\?\` normalization cleanly and does
/// not misinterpret Explorer's routine exit code `1` as a failure.
pub fn reveal_in_explorer(path: &Path) -> Result<(), String> {
    let clean = strip_windows_verbatim_prefix(&path.to_string_lossy());
    let _com = ComAptGuard::new_sta();
    let wide = to_wide_null(&clean);

    // SAFETY: `wide` is null-terminated UTF-16; returned PIDL is freed with `ILFree`.
    let pidl = unsafe { ILCreateFromPathW(PCWSTR(wide.as_ptr())) };
    if pidl.is_null() {
        let parent = path.parent().unwrap_or(path);
        return open_path_in_default_app(parent);
    }

    // SAFETY: `pidl` is non-null and valid for the duration of the call; freed right after.
    let hr = unsafe { SHOpenFolderAndSelectItems(pidl, None, 0) };
    unsafe { ILFree(Some(pidl)) };

    if hr.is_err() {
        let parent = path.parent().unwrap_or(path);
        return open_path_in_default_app(parent);
    }
    Ok(())
}

/// Resolves Windows Known Folders (`Downloads`, `Desktop`, `Documents`) accurately including
/// OneDrive-redirected locations.
pub fn known_user_folders() -> Vec<(String, PathBuf)> {
    let targets = [
        ("Downloads", &FOLDERID_Downloads),
        ("Desktop", &FOLDERID_Desktop),
        ("Documents", &FOLDERID_Documents),
    ];

    let mut out = Vec::new();
    for (label, folder_id) in targets {
        // SAFETY: `folder_id` points to a static Windows GUID; returned PWSTR is freed via `CoTaskMemFree`.
        let Ok(pwstr) = (unsafe { SHGetKnownFolderPath(folder_id, KF_FLAG_DEFAULT, None) }) else {
            continue;
        };
        if pwstr.is_null() {
            continue;
        }
        let path_str = unsafe { pwstr.to_string() }.ok();
        unsafe { CoTaskMemFree(Some(pwstr.as_ptr().cast())) };
        if let Some(raw) = path_str {
            let clean = strip_windows_verbatim_prefix(&raw);
            let pb = PathBuf::from(clean);
            if pb.is_dir() {
                out.push((label.to_string(), pb));
            }
        }
    }
    out
}
