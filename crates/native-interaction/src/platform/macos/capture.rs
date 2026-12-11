use std::path::PathBuf;
use std::process::Command;

use crate::contract::{
    CapabilityError, CapabilityErrorCode, ScreenCaptureRequest, ScreenshotArtifact,
};
use crate::lock::generate_random_id;
use crate::platform::macos::permissions::ensure_screen_recording_granted;

const SCREENCAPTURE_BIN: &str = "/usr/sbin/screencapture";
const MAX_SCREENSHOT_BYTES: usize = 16 * 1024 * 1024;

pub fn capture_screen(
    request: &ScreenCaptureRequest,
) -> Result<ScreenshotArtifact, CapabilityError> {
    ensure_screen_recording_granted()?;

    let dir = screenshot_dir()?;
    let id = generate_random_id("shot")?;
    let artifact_path = dir.join(format!("{id}.png"));

    let mut cmd = Command::new(SCREENCAPTURE_BIN);
    cmd.arg("-x").arg("-t").arg("png");

    let scope = if let Some(window_id) = request.window_id {
        cmd.arg("-l").arg(window_id.to_string());
        format!("window:{window_id}")
    } else if let Some(bounds) = request.bounds {
        let x = bounds.x.round() as i64;
        let y = bounds.y.round() as i64;
        let w = (bounds.width.round() as i64).max(1);
        let h = (bounds.height.round() as i64).max(1);
        cmd.arg("-R").arg(format!("{x},{y},{w},{h}"));
        format!("region:{x},{y},{w},{h}")
    } else {
        "display:main".to_string()
    };

    cmd.arg(&artifact_path);

    let output = cmd.output().map_err(|err| CapabilityError {
        code: CapabilityErrorCode::InternalError,
        message: format!("Failed to invoke macOS screencapture: {err}"),
        retryable: false,
        recovery_hint: None,
    })?;

    if !output.status.success() || !artifact_path.is_file() {
        let stderr = String::from_utf8_lossy(&output.stderr);
        return Err(CapabilityError {
            code: CapabilityErrorCode::InternalError,
            message: format!(
                "Screen capture failed ({}): {}",
                output.status,
                stderr.trim()
            ),
            retryable: true,
            recovery_hint: None,
        });
    }

    let bytes = std::fs::read(&artifact_path).map_err(|err| CapabilityError {
        code: CapabilityErrorCode::InternalError,
        message: format!("Failed to read captured screenshot: {err}"),
        retryable: false,
        recovery_hint: None,
    })?;

    if bytes.len() > MAX_SCREENSHOT_BYTES {
        let _ = std::fs::remove_file(&artifact_path);
        return Err(CapabilityError {
            code: CapabilityErrorCode::InvalidRequest,
            message: "Captured screenshot exceeds maximum allowed size (16 MiB).".to_string(),
            retryable: false,
            recovery_hint: None,
        });
    }

    let (width, height) = parse_png_dimensions(&bytes).unwrap_or((0, 0));
    let base64_png = if request.include_base64 {
        Some(encode_base64(&bytes))
    } else {
        None
    };

    Ok(ScreenshotArtifact {
        artifact_path: artifact_path.to_string_lossy().to_string(),
        format: "png".to_string(),
        width,
        height,
        byte_size: bytes.len(),
        scope,
        base64_png,
    })
}

fn screenshot_dir() -> Result<PathBuf, CapabilityError> {
    let dir = std::env::temp_dir().join("dap-screenshots");
    std::fs::create_dir_all(&dir).map_err(|err| CapabilityError {
        code: CapabilityErrorCode::InternalError,
        message: format!("Failed to prepare screenshot artifact directory: {err}"),
        retryable: false,
        recovery_hint: None,
    })?;
    Ok(dir)
}

fn parse_png_dimensions(bytes: &[u8]) -> Option<(u32, u32)> {
    const PNG_MAGIC: &[u8; 8] = b"\x89PNG\r\n\x1a\n";
    if bytes.len() < 24 || &bytes[..8] != PNG_MAGIC || &bytes[12..16] != b"IHDR" {
        return None;
    }
    let width = u32::from_be_bytes([bytes[16], bytes[17], bytes[18], bytes[19]]);
    let height = u32::from_be_bytes([bytes[20], bytes[21], bytes[22], bytes[23]]);
    Some((width, height))
}

fn encode_base64(input: &[u8]) -> String {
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
