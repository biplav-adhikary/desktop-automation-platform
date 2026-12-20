use std::cell::RefCell;
use std::path::Path;
use std::sync::Once;

use windows::core::{w, PCWSTR};
use windows::Win32::Foundation::{COLORREF, HWND, LPARAM, LRESULT, POINT, WPARAM};
use windows::Win32::Graphics::Gdi::{
    CreateSolidBrush, GetMonitorInfoW, MonitorFromPoint, MONITORINFO, MONITOR_DEFAULTTOPRIMARY,
};
use windows::Win32::Media::Audio::{PlaySoundW, SND_ALIAS, SND_ASYNC, SND_FILENAME, SND_NODEFAULT};
use windows::Win32::System::LibraryLoader::GetModuleHandleW;
use windows::Win32::UI::WindowsAndMessaging::{
    CreateWindowExW, DefWindowProcW, DestroyWindow, GetCursorPos, RegisterClassW,
    SetLayeredWindowAttributes, ShowWindow, LWA_ALPHA, SW_SHOWNOACTIVATE, WNDCLASSW, WS_EX_LAYERED,
    WS_EX_NOACTIVATE, WS_EX_TOOLWINDOW, WS_EX_TOPMOST, WS_EX_TRANSPARENT, WS_POPUP,
};

use crate::platform::windows::shell::to_wide_null;

const FLASH_BORDER_THICKNESS: i32 = 8;
const FLASH_CLASS_NAME: PCWSTR = w!("DapCaptureFlashEdge");
const SOUND_ALLOWLIST: &[&str] = &[
    r"C:\Windows\Media\Windows Notify System Generic.wav",
    r"C:\Windows\Media\chimes.wav",
];

static REGISTER_CLASS: Once = Once::new();

thread_local! {
    static FLASH_STATE: RefCell<(u64, Vec<HWND>)> = const { RefCell::new((0, Vec::new())) };
}

/// Plays a short native Windows capture chime without spawning any external process.
pub fn play_capture_sound() {
    let candidate = SOUND_ALLOWLIST
        .iter()
        .copied()
        .find(|p| Path::new(p).exists());

    let _ = std::thread::Builder::new()
        .name("capture-sound".to_string())
        .spawn(move || {
            if let Some(sound_path) = candidate {
                let wide = to_wide_null(sound_path);
                // SAFETY: `wide` is null-terminated UTF-16. `SND_ASYNC` returns immediately.
                let ok = unsafe {
                    PlaySoundW(
                        PCWSTR(wide.as_ptr()),
                        None,
                        SND_FILENAME | SND_ASYNC | SND_NODEFAULT,
                    )
                };
                if ok.as_bool() {
                    return;
                }
            }
            // Fallback to built-in Windows notification sound alias.
            unsafe {
                let _ = PlaySoundW(
                    w!("SystemNotification"),
                    None,
                    SND_ALIAS | SND_ASYNC | SND_NODEFAULT,
                );
            }
        });
}

/// Displays 4 non-activating, click-through translucent borderless overlay windows framing
/// the monitor under the cursor. Must be called from the UI main thread.
pub fn show_screen_edge_flash_on_main_thread(generation: u64) {
    close_existing_flash_windows(generation);
    ensure_flash_window_class();

    let mut cursor = POINT::default();
    unsafe {
        let _ = GetCursorPos(&mut cursor);
    }
    let monitor = unsafe { MonitorFromPoint(cursor, MONITOR_DEFAULTTOPRIMARY) };
    let mut info = MONITORINFO {
        cbSize: std::mem::size_of::<MONITORINFO>() as u32,
        ..Default::default()
    };
    if !unsafe { GetMonitorInfoW(monitor, &mut info) }.as_bool() {
        return;
    }

    let r = info.rcMonitor;
    let width = r.right - r.left;
    let height = r.bottom - r.top;
    let t = FLASH_BORDER_THICKNESS;
    if width <= t * 2 || height <= t * 2 {
        return;
    }

    let edge_rects = [
        (r.left, r.top, width, t),                   // Top
        (r.left, r.bottom - t, width, t),            // Bottom
        (r.left, r.top + t, t, height - t * 2),      // Left
        (r.right - t, r.top + t, t, height - t * 2), // Right
    ];

    let hinstance = unsafe { GetModuleHandleW(None) }.ok();
    let ex_style =
        WS_EX_TOPMOST | WS_EX_TOOLWINDOW | WS_EX_LAYERED | WS_EX_TRANSPARENT | WS_EX_NOACTIVATE;

    let mut windows = Vec::with_capacity(4);
    for (x, y, w, h) in edge_rects {
        // SAFETY: Called strictly on main thread with registered `FLASH_CLASS_NAME`.
        let Ok(hwnd) = (unsafe {
            CreateWindowExW(
                ex_style,
                FLASH_CLASS_NAME,
                w!(""),
                WS_POPUP,
                x,
                y,
                w,
                h,
                None,
                None,
                hinstance.map(Into::into),
                None,
            )
        }) else {
            continue;
        };
        unsafe {
            let _ = SetLayeredWindowAttributes(hwnd, COLORREF(0), 235, LWA_ALPHA);
            let _ = ShowWindow(hwnd, SW_SHOWNOACTIVATE);
        }
        windows.push(hwnd);
    }

    FLASH_STATE.with(|state| {
        *state.borrow_mut() = (generation, windows);
    });
}

/// Fades active screen-edge flash windows if `generation` is still current.
pub fn update_screen_edge_flash_alpha_on_main_thread(generation: u64, alpha: f64) {
    let alpha_byte = (alpha.clamp(0.0, 1.0) * 255.0).round() as u8;
    FLASH_STATE.with(|state| {
        let borrow = state.borrow();
        if borrow.0 != generation {
            return;
        }
        for &hwnd in &borrow.1 {
            unsafe {
                let _ = SetLayeredWindowAttributes(hwnd, COLORREF(0), alpha_byte, LWA_ALPHA);
            }
        }
    });
}

/// Destroys active screen-edge flash windows if `generation` is still current.
pub fn clear_screen_edge_flash_on_main_thread(generation: u64) {
    FLASH_STATE.with(|state| {
        let mut borrow = state.borrow_mut();
        if borrow.0 != generation {
            return;
        }
        for hwnd in borrow.1.drain(..) {
            unsafe {
                let _ = DestroyWindow(hwnd);
            }
        }
    });
}

fn close_existing_flash_windows(next_generation: u64) {
    FLASH_STATE.with(|state| {
        let mut borrow = state.borrow_mut();
        for hwnd in borrow.1.drain(..) {
            unsafe {
                let _ = DestroyWindow(hwnd);
            }
        }
        borrow.0 = next_generation;
    });
}

fn ensure_flash_window_class() {
    REGISTER_CLASS.call_once(|| unsafe {
        let hinstance = GetModuleHandleW(None).ok();
        // BGR layout for #6375FA (matching macOS indigo flash accent).
        let brush = CreateSolidBrush(COLORREF(0x00FA_7563));
        let wc = WNDCLASSW {
            lpfnWndProc: Some(flash_wnd_proc),
            hInstance: hinstance.map(Into::into).unwrap_or_default(),
            hbrBackground: brush,
            lpszClassName: FLASH_CLASS_NAME,
            ..Default::default()
        };
        let _ = RegisterClassW(&wc);
    });
}

unsafe extern "system" fn flash_wnd_proc(
    hwnd: HWND,
    msg: u32,
    wparam: WPARAM,
    lparam: LPARAM,
) -> LRESULT {
    DefWindowProcW(hwnd, msg, wparam, lparam)
}
