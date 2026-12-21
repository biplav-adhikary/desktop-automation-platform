use std::ffi::c_void;
use std::mem::size_of;
use std::ptr::from_ref;

use windows::core::BOOL;
use windows::Win32::Foundation::HWND;
use windows::Win32::Graphics::Dwm::{
    DwmSetWindowAttribute, DWMWA_BORDER_COLOR, DWMWA_CAPTION_COLOR, DWMWA_TEXT_COLOR,
    DWMWA_USE_IMMERSIVE_DARK_MODE,
};

use crate::platform::rgb_to_colorref;

// Keep in sync with `apps/desktop/src/styles/tokens.css`.
const DARK_CAPTION_COLORREF: u32 = rgb_to_colorref(0x0b, 0x0c, 0x0f); // --bg-app (#0b0c0f)
const DARK_TEXT_COLORREF: u32 = rgb_to_colorref(0xf8, 0xfa, 0xfc); // --text-primary (#f8fafc)
const DARK_BORDER_COLORREF: u32 = rgb_to_colorref(0x23, 0x26, 0x30); // subtle dark frame border

const LIGHT_CAPTION_COLORREF: u32 = rgb_to_colorref(0xec, 0xef, 0xf5); // --bg-app (#eceff5)
const LIGHT_TEXT_COLORREF: u32 = rgb_to_colorref(0x09, 0x0d, 0x16); // --text-primary (#090d16)
const LIGHT_BORDER_COLORREF: u32 = rgb_to_colorref(0xcb, 0xd5, 0xe1); // subtle light frame border

/// Styles the native Windows 10/11 title bar via Desktop Window Manager (`DwmSetWindowAttribute`)
/// while preserving 100% native caption buttons (minimize, maximize, close) and Windows 11 Snap Layouts.
///
/// On Windows 10 (where `DWMWA_CAPTION_COLOR`, `DWMWA_TEXT_COLOR`, and `DWMWA_BORDER_COLOR` are not
/// supported), those attribute calls return an error that is intentionally ignored while
/// `DWMWA_USE_IMMERSIVE_DARK_MODE` still styles the native frame.
pub fn apply_titlebar_theme(raw_hwnd: isize, dark: bool) {
    if raw_hwnd == 0 {
        return;
    }

    let hwnd = HWND(raw_hwnd as *mut c_void);
    let immersive_dark = BOOL(i32::from(dark));
    let (caption, text, border) = if dark {
        (
            DARK_CAPTION_COLORREF,
            DARK_TEXT_COLORREF,
            DARK_BORDER_COLORREF,
        )
    } else {
        (
            LIGHT_CAPTION_COLORREF,
            LIGHT_TEXT_COLORREF,
            LIGHT_BORDER_COLORREF,
        )
    };

    // SAFETY: `hwnd` is the host window's live Win32 HWND passed from Tauri on the main/UI thread,
    // and each attribute pointer references a stack value with matching byte size for the duration
    // of the synchronous `DwmSetWindowAttribute` call.
    unsafe {
        let _ = DwmSetWindowAttribute(
            hwnd,
            DWMWA_USE_IMMERSIVE_DARK_MODE,
            from_ref(&immersive_dark).cast::<c_void>(),
            size_of::<BOOL>() as u32,
        );
        let _ = DwmSetWindowAttribute(
            hwnd,
            DWMWA_CAPTION_COLOR,
            from_ref(&caption).cast::<c_void>(),
            size_of::<u32>() as u32,
        );
        let _ = DwmSetWindowAttribute(
            hwnd,
            DWMWA_TEXT_COLOR,
            from_ref(&text).cast::<c_void>(),
            size_of::<u32>() as u32,
        );
        let _ = DwmSetWindowAttribute(
            hwnd,
            DWMWA_BORDER_COLOR,
            from_ref(&border).cast::<c_void>(),
            size_of::<u32>() as u32,
        );
    }
}
