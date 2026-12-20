use std::collections::BTreeMap;
use std::ffi::c_void;

use windows::core::{BOOL, PWSTR};
use windows::Win32::Foundation::{CloseHandle, HWND, LPARAM, RECT};
use windows::Win32::Graphics::Dwm::{DwmGetWindowAttribute, DWMWA_CLOAKED};
use windows::Win32::System::Threading::{
    OpenProcess, QueryFullProcessImageNameW, PROCESS_NAME_WIN32, PROCESS_QUERY_LIMITED_INFORMATION,
};
use windows::Win32::UI::WindowsAndMessaging::{
    EnumWindows, GetForegroundWindow, GetWindowLongPtrW, GetWindowRect, GetWindowTextLengthW,
    GetWindowTextW, GetWindowThreadProcessId, IsIconic, IsWindowVisible, SetForegroundWindow,
    ShowWindow, GWL_EXSTYLE, SW_RESTORE, WS_EX_TOOLWINDOW,
};

use crate::contract::{
    AppDescriptor, CapabilityError, CapabilityErrorCode, WindowBounds, WindowDescriptor,
};
use crate::platform::common::windows_helpers::normalize_exe_to_bundle_id;

struct EnumState {
    foreground: HWND,
    windows: Vec<WindowDescriptor>,
}

pub fn list_applications() -> Result<Vec<AppDescriptor>, CapabilityError> {
    let windows = list_windows()?;
    let mut by_pid: BTreeMap<i32, AppDescriptor> = BTreeMap::new();
    for w in windows {
        let entry = by_pid.entry(w.pid).or_insert_with(|| AppDescriptor {
            pid: w.pid,
            bundle_id: w.bundle_id.clone(),
            name: if w.owner_name.is_empty() {
                format!("pid:{}", w.pid)
            } else {
                w.owner_name.clone()
            },
            is_active: w.is_focused,
            is_hidden: w.is_minimized,
        });
        if w.is_focused {
            entry.is_active = true;
        }
        if !w.is_minimized {
            entry.is_hidden = false;
        }
    }
    Ok(by_pid.into_values().collect())
}

pub fn list_windows() -> Result<Vec<WindowDescriptor>, CapabilityError> {
    // SAFETY: `GetForegroundWindow` returns the current foreground HWND or null.
    let foreground = unsafe { GetForegroundWindow() };
    let mut state = EnumState {
        foreground,
        windows: Vec::new(),
    };

    // SAFETY: `&mut state` outlives the synchronous `EnumWindows` callback invocation.
    let _ = unsafe {
        EnumWindows(
            Some(enum_window_callback),
            LPARAM(&mut state as *mut _ as isize),
        )
    };
    Ok(state.windows)
}

unsafe extern "system" fn enum_window_callback(hwnd: HWND, lparam: LPARAM) -> BOOL {
    let state = &mut *(lparam.0 as *mut EnumState);
    if !IsWindowVisible(hwnd).as_bool() {
        return BOOL(1);
    }

    // Skip cloaked UWP / virtual-desktop shell windows (Settings host, background apps).
    let mut cloaked: u32 = 0;
    let dwm_ok = DwmGetWindowAttribute(
        hwnd,
        DWMWA_CLOAKED,
        (&mut cloaked as *mut u32).cast::<c_void>(),
        std::mem::size_of::<u32>() as u32,
    );
    if dwm_ok.is_ok() && cloaked != 0 {
        return BOOL(1);
    }

    let ex_style = GetWindowLongPtrW(hwnd, GWL_EXSTYLE) as u32;
    if (ex_style & WS_EX_TOOLWINDOW.0) != 0 {
        return BOOL(1);
    }

    let title = read_window_title(hwnd);
    if title.is_empty() {
        return BOOL(1);
    }

    let mut raw_pid: u32 = 0;
    GetWindowThreadProcessId(hwnd, Some(&mut raw_pid));
    let Ok(pid) = i32::try_from(raw_pid) else {
        return BOOL(1);
    };
    if pid <= 0 {
        return BOOL(1);
    }

    let mut rect = RECT::default();
    let bounds = if GetWindowRect(hwnd, &mut rect).is_ok() {
        WindowBounds {
            x: rect.left as f64,
            y: rect.top as f64,
            width: (rect.right - rect.left).max(0) as f64,
            height: (rect.bottom - rect.top).max(0) as f64,
        }
    } else {
        WindowBounds {
            x: 0.0,
            y: 0.0,
            width: 0.0,
            height: 0.0,
        }
    };

    let is_minimized = IsIconic(hwnd).as_bool();
    if !is_minimized && (bounds.width < 1.0 || bounds.height < 1.0) {
        return BOOL(1);
    }

    let exe_path = query_process_exe_path(raw_pid).unwrap_or_default();
    let (bundle_id, owner_name) = normalize_exe_to_bundle_id(&exe_path);

    let window_id = hwnd.0 as usize as u32;
    let is_focused = hwnd == state.foreground && !is_minimized;

    state.windows.push(WindowDescriptor {
        window_id,
        pid,
        bundle_id,
        owner_name,
        title,
        bounds,
        is_focused,
        is_minimized,
        is_on_screen: !is_minimized,
    });
    BOOL(1)
}

fn read_window_title(hwnd: HWND) -> String {
    // SAFETY: `hwnd` is a live window handle supplied by `EnumWindows`.
    let len = unsafe { GetWindowTextLengthW(hwnd) };
    if len <= 0 {
        return String::new();
    }
    let mut buf = vec![0u16; (len as usize) + 1];
    let copied = unsafe { GetWindowTextW(hwnd, &mut buf) };
    if copied <= 0 {
        return String::new();
    }
    String::from_utf16_lossy(&buf[..copied as usize])
        .trim()
        .to_string()
}

fn query_process_exe_path(pid: u32) -> Option<String> {
    // SAFETY: `OpenProcess` handle is always closed with `CloseHandle` before returning.
    let handle = unsafe { OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, false, pid).ok()? };
    let mut buf = vec![0u16; 1024];
    let mut size = buf.len() as u32;
    let ok = unsafe {
        QueryFullProcessImageNameW(
            handle,
            PROCESS_NAME_WIN32,
            PWSTR(buf.as_mut_ptr()),
            &mut size,
        )
    };
    unsafe {
        let _ = CloseHandle(handle);
    }
    ok.ok()?;
    Some(String::from_utf16_lossy(&buf[..size as usize]))
}

pub fn focused_window() -> Result<WindowDescriptor, CapabilityError> {
    let windows = list_windows()?;
    windows
        .into_iter()
        .find(|w| w.is_focused)
        .ok_or_else(|| CapabilityError {
            code: CapabilityErrorCode::WindowNotFound,
            message: "No focused on-screen application window found.".to_string(),
            retryable: true,
            recovery_hint: None,
        })
}

pub fn focus_window(
    pid: Option<i32>,
    window_id: Option<u32>,
) -> Result<WindowDescriptor, CapabilityError> {
    let target = resolve_target_window(pid, window_id)?;
    let hwnd = hwnd_from_window_id(target.window_id);

    // SAFETY: `hwnd` was freshly resolved from `list_windows()`.
    unsafe {
        if IsIconic(hwnd).as_bool() {
            let _ = ShowWindow(hwnd, SW_RESTORE);
        }
        let _ = SetForegroundWindow(hwnd);
    }

    std::thread::sleep(std::time::Duration::from_millis(80));
    resolve_target_window(Some(target.pid), Some(target.window_id))
}

pub fn resolve_target_window(
    pid: Option<i32>,
    window_id: Option<u32>,
) -> Result<WindowDescriptor, CapabilityError> {
    let windows = list_windows()?;
    if let Some(wid) = window_id {
        return windows
            .into_iter()
            .find(|w| w.window_id == wid && pid.is_none_or(|p| w.pid == p))
            .ok_or_else(|| CapabilityError {
                code: CapabilityErrorCode::WindowNotFound,
                message: format!("Window {wid} was not found on screen."),
                retryable: true,
                recovery_hint: None,
            });
    }
    if let Some(target_pid) = pid {
        return windows
            .into_iter()
            .find(|w| w.pid == target_pid)
            .ok_or_else(|| CapabilityError {
                code: CapabilityErrorCode::WindowNotFound,
                message: format!("No on-screen window found for PID {target_pid}."),
                retryable: true,
                recovery_hint: None,
            });
    }
    windows
        .into_iter()
        .find(|w| w.is_focused)
        .ok_or_else(|| CapabilityError {
            code: CapabilityErrorCode::WindowNotFound,
            message: "No focused window available.".to_string(),
            retryable: true,
            recovery_hint: None,
        })
}

pub fn hwnd_from_window_id(window_id: u32) -> HWND {
    // Win32 WOW64 ABI guarantees window handles are sign/zero-extended 32-bit values.
    HWND(window_id as usize as *mut c_void)
}
