use std::path::Path;

use windows::core::HSTRING;
use windows::Graphics::Imaging::BitmapDecoder;
use windows::Media::Ocr::OcrEngine;
use windows::Storage::{FileAccessMode, StorageFile};

use crate::scope::strip_windows_verbatim_prefix;

/// Performs 100% offline, on-device OCR using `Windows.Media.Ocr`.
///
/// Returns a clear non-fatal error when no Windows OCR language pack is installed.
pub fn recognize_text_in_image(path: &Path) -> Result<String, String> {
    let clean = strip_windows_verbatim_prefix(&path.to_string_lossy());
    let engine = OcrEngine::TryCreateFromUserProfileLanguages().map_err(|err| {
        format!(
            "Windows OCR engine is unavailable (ensure a Windows language pack with OCR is installed): {err}"
        )
    })?;

    let file = StorageFile::GetFileFromPathAsync(&HSTRING::from(clean.as_str()))
        .map_err(|err| format!("Failed to open image for Windows OCR: {err}"))?
        .join()
        .map_err(|err| format!("Failed to resolve image file for Windows OCR: {err}"))?;

    let stream = file
        .OpenAsync(FileAccessMode::Read)
        .map_err(|err| format!("Failed to open image stream for Windows OCR: {err}"))?
        .join()
        .map_err(|err| format!("Failed to read image stream for Windows OCR: {err}"))?;

    let decoder = BitmapDecoder::CreateAsync(&stream)
        .map_err(|err| format!("Failed to initialize image decoder for Windows OCR: {err}"))?
        .join()
        .map_err(|err| format!("Failed to decode image for Windows OCR: {err}"))?;

    let bitmap = decoder
        .GetSoftwareBitmapAsync()
        .map_err(|err| format!("Failed to extract bitmap for Windows OCR: {err}"))?
        .join()
        .map_err(|err| format!("Failed to load bitmap for Windows OCR: {err}"))?;

    let result = engine
        .RecognizeAsync(&bitmap)
        .map_err(|err| format!("Windows OCR recognition failed: {err}"))?
        .join()
        .map_err(|err| format!("Windows OCR recognition error: {err}"))?;

    let text = result
        .Text()
        .map_err(|err| format!("Failed to read Windows OCR text: {err}"))?;
    Ok(text.to_string().trim().to_string())
}
