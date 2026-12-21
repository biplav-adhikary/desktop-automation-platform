use std::ffi::c_void;
use std::path::PathBuf;

use windows::Win32::Foundation::{HWND, RECT};
use windows::Win32::Graphics::Gdi::{
    BitBlt, CreateCompatibleBitmap, CreateCompatibleDC, DeleteDC, DeleteObject, GetDC, GetDIBits,
    ReleaseDC, SelectObject, BITMAPINFO, BITMAPINFOHEADER, BI_RGB, DIB_RGB_COLORS, HBITMAP, HDC,
    SRCCOPY,
};
use windows::Win32::Storage::Xps::{PrintWindow, PRINT_WINDOW_FLAGS};
use windows::Win32::UI::WindowsAndMessaging::{
    GetSystemMetrics, GetWindowRect, PW_RENDERFULLCONTENT, SM_CXSCREEN, SM_CYSCREEN,
};

use crate::contract::{
    CapabilityError, CapabilityErrorCode, ScreenCaptureRequest, ScreenshotArtifact,
};
use crate::lock::generate_random_id;
use crate::platform::common::windows_helpers::encode_base64;
use crate::platform::windows::windows::hwnd_from_window_id;

const MAX_SCREENSHOT_BYTES: usize = 16 * 1024 * 1024;

pub fn capture_screen(
    request: &ScreenCaptureRequest,
) -> Result<ScreenshotArtifact, CapabilityError> {
    let (src_x, src_y, width, height, target_hwnd, scope) = if let Some(wid) = request.window_id {
        let hwnd = hwnd_from_window_id(wid);
        let mut rect = RECT::default();
        if unsafe { GetWindowRect(hwnd, &mut rect) }.is_err() {
            return Err(CapabilityError {
                code: CapabilityErrorCode::WindowNotFound,
                message: format!("Window {wid} could not be queried for screenshot capture."),
                retryable: true,
                recovery_hint: None,
            });
        }
        let w = (rect.right - rect.left).max(1);
        let h = (rect.bottom - rect.top).max(1);
        (
            rect.left,
            rect.top,
            w,
            h,
            Some(hwnd),
            format!("window:{wid}"),
        )
    } else if let Some(bounds) = request.bounds {
        let x = bounds.x.round() as i32;
        let y = bounds.y.round() as i32;
        let w = (bounds.width.round() as i32).max(1);
        let h = (bounds.height.round() as i32).max(1);
        (x, y, w, h, None, format!("region:{x},{y},{w},{h}"))
    } else {
        let w = unsafe { GetSystemMetrics(SM_CXSCREEN) }.max(1);
        let h = unsafe { GetSystemMetrics(SM_CYSCREEN) }.max(1);
        (0, 0, w, h, None, "display:main".to_string())
    };

    let rgba = capture_rgba(src_x, src_y, width, height, target_hwnd)?;
    let png_bytes = encode_rgba_to_png(width as u32, height as u32, &rgba)?;

    if png_bytes.len() > MAX_SCREENSHOT_BYTES {
        return Err(CapabilityError {
            code: CapabilityErrorCode::InvalidRequest,
            message: "Captured screenshot exceeds maximum allowed size (16 MiB).".to_string(),
            retryable: false,
            recovery_hint: None,
        });
    }

    let dir = screenshot_dir()?;
    let id = generate_random_id("shot")?;
    let artifact_path = dir.join(format!("{id}.png"));
    std::fs::write(&artifact_path, &png_bytes).map_err(|err| CapabilityError {
        code: CapabilityErrorCode::InternalError,
        message: format!("Failed to persist captured screenshot: {err}"),
        retryable: false,
        recovery_hint: None,
    })?;

    let base64_png = if request.include_base64 {
        Some(encode_base64(&png_bytes))
    } else {
        None
    };

    Ok(ScreenshotArtifact {
        artifact_path: artifact_path.to_string_lossy().to_string(),
        format: "png".to_string(),
        width: width as u32,
        height: height as u32,
        byte_size: png_bytes.len(),
        scope,
        base64_png,
    })
}

fn capture_rgba(
    src_x: i32,
    src_y: i32,
    width: i32,
    height: i32,
    target_hwnd: Option<HWND>,
) -> Result<Vec<u8>, CapabilityError> {
    // SAFETY: All GDI DCs and bitmaps are strictly paired with ReleaseDC / DeleteDC / DeleteObject.
    unsafe {
        let screen_dc = GetDC(None);
        if screen_dc.is_invalid() {
            return Err(internal_err("Failed to acquire Windows screen DC."));
        }
        let mem_dc = CreateCompatibleDC(Some(screen_dc));
        if mem_dc.is_invalid() {
            let _ = ReleaseDC(None, screen_dc);
            return Err(internal_err("Failed to create compatible memory DC."));
        }
        let bitmap = CreateCompatibleBitmap(screen_dc, width, height);
        if bitmap.is_invalid() {
            let _ = DeleteDC(mem_dc);
            let _ = ReleaseDC(None, screen_dc);
            return Err(internal_err("Failed to allocate compatible bitmap."));
        }

        let old_obj = SelectObject(mem_dc, bitmap.into());
        let captured_ok = if let Some(hwnd) = target_hwnd {
            let printed = PrintWindow(hwnd, mem_dc, PRINT_WINDOW_FLAGS(PW_RENDERFULLCONTENT));
            if printed.as_bool() {
                true
            } else {
                BitBlt(
                    mem_dc,
                    0,
                    0,
                    width,
                    height,
                    Some(screen_dc),
                    src_x,
                    src_y,
                    SRCCOPY,
                )
                .is_ok()
            }
        } else {
            BitBlt(
                mem_dc,
                0,
                0,
                width,
                height,
                Some(screen_dc),
                src_x,
                src_y,
                SRCCOPY,
            )
            .is_ok()
        };

        let result = if captured_ok {
            read_bitmap_rgba(mem_dc, bitmap, width, height)
        } else {
            Err(internal_err("Windows GDI screen capture failed."))
        };

        let _ = SelectObject(mem_dc, old_obj);
        let _ = DeleteObject(bitmap.into());
        let _ = DeleteDC(mem_dc);
        let _ = ReleaseDC(None, screen_dc);
        result
    }
}

unsafe fn read_bitmap_rgba(
    mem_dc: HDC,
    bitmap: HBITMAP,
    width: i32,
    height: i32,
) -> Result<Vec<u8>, CapabilityError> {
    let mut bmi = BITMAPINFO {
        bmiHeader: BITMAPINFOHEADER {
            biSize: std::mem::size_of::<BITMAPINFOHEADER>() as u32,
            biWidth: width,
            biHeight: -height, // negative height requests a top-down DIB
            biPlanes: 1,
            biBitCount: 32,
            biCompression: BI_RGB.0,
            ..Default::default()
        },
        ..Default::default()
    };

    let mut buffer = vec![0u8; (width as usize) * (height as usize) * 4];
    let lines = GetDIBits(
        mem_dc,
        bitmap,
        0,
        height as u32,
        Some(buffer.as_mut_ptr().cast::<c_void>()),
        &mut bmi,
        DIB_RGB_COLORS,
    );
    if lines == 0 {
        return Err(internal_err("GetDIBits failed to read screenshot pixels."));
    }

    // Convert BGRA -> opaque RGBA.
    for px in buffer.as_chunks_mut::<4>().0 {
        px.swap(0, 2);
        px[3] = 255;
    }
    Ok(buffer)
}

fn encode_rgba_to_png(width: u32, height: u32, rgba: &[u8]) -> Result<Vec<u8>, CapabilityError> {
    let mut out = Vec::new();
    {
        let mut encoder = png::Encoder::new(&mut out, width, height);
        encoder.set_color(png::ColorType::Rgba);
        encoder.set_depth(png::BitDepth::Eight);
        let mut writer = encoder
            .write_header()
            .map_err(|err| internal_err(&format!("PNG header encode error: {err}")))?;
        writer
            .write_image_data(rgba)
            .map_err(|err| internal_err(&format!("PNG pixel encode error: {err}")))?;
    }
    Ok(out)
}

fn screenshot_dir() -> Result<PathBuf, CapabilityError> {
    let dir = std::env::temp_dir().join("dap-screenshots");
    std::fs::create_dir_all(&dir).map_err(|err| {
        internal_err(&format!(
            "Failed to prepare screenshot artifact directory: {err}"
        ))
    })?;
    Ok(dir)
}

fn internal_err(message: &str) -> CapabilityError {
    CapabilityError {
        code: CapabilityErrorCode::InternalError,
        message: message.to_string(),
        retryable: false,
        recovery_hint: None,
    }
}
