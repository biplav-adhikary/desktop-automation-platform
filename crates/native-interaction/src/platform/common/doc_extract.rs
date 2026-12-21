use std::fs::File;
use std::io::Read;
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::path::{Path, PathBuf};
use std::sync::mpsc;
use std::time::{Duration, Instant};

use crate::contract::{FsExtractTextResult, FsExtractedDocument};

const DEFAULT_MAX_CHARS_PER_FILE: usize = 4_000;
const HARD_MAX_CHARS_PER_FILE: usize = 12_000;
const DEFAULT_MAX_TOTAL_CHARS: usize = 80_000;
const HARD_MAX_TOTAL_CHARS: usize = 200_000;
const DEFAULT_MAX_FILE_BYTES: u64 = 15 * 1024 * 1024; // 15 MiB safety cap
const MAX_TEXT_READ_BYTES: usize = 512 * 1024; // 512 KiB for raw text files
const MAX_XML_ENTRY_BYTES: usize = 2 * 1024 * 1024; // 2 MiB per OOXML XML entry
const PDF_WORKER_STACK_BYTES: usize = 8 * 1024 * 1024; // Avoid Windows 1 MiB default thread stack overflow on deep PDFs
const PER_PDF_EXTRACT_TIMEOUT: Duration = Duration::from_secs(5);
const BATCH_EXTRACT_SOFT_BUDGET: Duration = Duration::from_secs(20);

/// Function signature for platform-specific local image OCR (e.g. macOS Apple Vision).
pub type ImageOcrFn<'a> = &'a dyn Fn(&Path) -> Result<String, String>;

/// Extracts bounded plain text from a batch of pre-validated, canonical file paths.
///
/// Supported formats:
/// - Plain & structured text: `.txt`, `.md`, `.markdown`, `.csv`, `.tsv`, `.json`, `.yaml`,
///   `.yml`, `.xml`, `.html`, `.htm`, `.log`, `.rtf`, `.ini`, `.toml`
/// - PDF documents (`.pdf`) via pure-Rust `pdf-extract`
/// - Office Open XML (`.docx`, `.xlsx`, `.pptx`) via pure-Rust `zip` + XML text stripping
/// - Images / screenshots (`.png`, `.jpg`, `.jpeg`, `.webp`, `.heic`, `.tiff`) via optional
///   on-device OCR callback when `enable_ocr` is true
pub fn extract_text_batch(
    paths: &[PathBuf],
    max_chars_per_file: Option<usize>,
    max_total_chars: Option<usize>,
    max_file_bytes: Option<u64>,
    enable_ocr: bool,
    image_ocr: Option<ImageOcrFn<'_>>,
) -> FsExtractTextResult {
    let per_file_cap = max_chars_per_file
        .unwrap_or(DEFAULT_MAX_CHARS_PER_FILE)
        .clamp(256, HARD_MAX_CHARS_PER_FILE);
    let total_cap = max_total_chars
        .unwrap_or(DEFAULT_MAX_TOTAL_CHARS)
        .clamp(1_024, HARD_MAX_TOTAL_CHARS);
    let file_bytes_cap = max_file_bytes.unwrap_or(DEFAULT_MAX_FILE_BYTES);

    let mut documents = Vec::with_capacity(paths.len());
    let mut total_chars_extracted = 0usize;
    let mut budget_exhausted = false;
    let batch_started = Instant::now();

    for path in paths {
        if total_chars_extracted >= total_cap {
            budget_exhausted = true;
            break;
        }
        if paths.len() > 1 && batch_started.elapsed() >= BATCH_EXTRACT_SOFT_BUDGET {
            budget_exhausted = true;
            documents.push(error_doc(
                path.to_string_lossy().to_string(),
                "skipped",
                "Skipped deep text extraction: batch time budget reached.".to_string(),
            ));
            continue;
        }
        let remaining_budget = total_cap - total_chars_extracted;
        let effective_char_limit = per_file_cap.min(remaining_budget);

        let path_str_fallback = path.to_string_lossy().to_string();
        let doc = match catch_unwind(AssertUnwindSafe(|| {
            extract_single_document(
                path,
                effective_char_limit,
                file_bytes_cap,
                enable_ocr,
                image_ocr,
            )
        })) {
            Ok(doc) => doc,
            Err(_) => error_doc(
                path_str_fallback,
                "skipped",
                "Skipped file because its parser encountered malformed or unsupported content."
                    .to_string(),
            ),
        };
        total_chars_extracted += doc.char_count;
        documents.push(doc);
    }

    FsExtractTextResult {
        documents,
        total_chars_extracted,
        budget_exhausted,
    }
}

fn extract_single_document(
    path: &Path,
    max_chars: usize,
    max_file_bytes: u64,
    enable_ocr: bool,
    image_ocr: Option<ImageOcrFn<'_>>,
) -> FsExtractedDocument {
    let path_str = path.to_string_lossy().to_string();
    let meta = match std::fs::metadata(path) {
        Ok(m) => m,
        Err(err) => {
            return error_doc(
                path_str,
                "metadata",
                format!("Unable to read metadata: {err}"),
            );
        }
    };

    if !meta.is_file() {
        return error_doc(
            path_str,
            "skipped",
            "Target is not a regular file.".to_string(),
        );
    }

    if meta.len() == 0 {
        return FsExtractedDocument {
            path: path_str,
            mime_type: None,
            extraction_method: "empty".to_string(),
            text: None,
            char_count: 0,
            truncated: false,
            error: None,
        };
    }

    if meta.len() > max_file_bytes {
        return error_doc(
            path_str,
            "skipped",
            format!(
                "File size ({} bytes) exceeds extraction limit ({max_file_bytes} bytes).",
                meta.len()
            ),
        );
    }

    let ext = path
        .extension()
        .and_then(|e| e.to_str())
        .map(|e| e.to_ascii_lowercase());

    match ext.as_deref() {
        Some("pdf") => extract_pdf(path, &path_str, max_chars),
        Some("docx") => extract_ooxml(
            path,
            &path_str,
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            &["word/document.xml"],
            max_chars,
        ),
        Some("xlsx") => extract_ooxml(
            path,
            &path_str,
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            &["xl/sharedStrings.xml"],
            max_chars,
        ),
        Some("pptx") => extract_pptx(path, &path_str, max_chars),
        Some("png" | "jpg" | "jpeg" | "webp" | "heic" | "tif" | "tiff") => extract_image(
            path,
            &path_str,
            ext.as_deref(),
            max_chars,
            enable_ocr,
            image_ocr,
        ),
        Some("html" | "htm") => extract_html(path, &path_str, max_chars),
        Some("rtf") => extract_rtf(path, &path_str, max_chars),
        Some(
            "txt" | "md" | "markdown" | "csv" | "tsv" | "json" | "yaml" | "yml" | "xml" | "log"
            | "ini" | "toml" | "rs" | "java" | "ts" | "tsx" | "js" | "py" | "sql",
        ) => extract_plain_text(path, &path_str, ext.as_deref(), max_chars),
        _ => extract_plain_text_if_utf8(path, &path_str, max_chars),
    }
}

fn extract_plain_text(
    path: &Path,
    path_str: &str,
    ext: Option<&str>,
    max_chars: usize,
) -> FsExtractedDocument {
    let bytes = match read_bounded_bytes(path, MAX_TEXT_READ_BYTES) {
        Ok(b) => b,
        Err(err) => return error_doc(path_str.to_string(), "text", err),
    };
    if bytes.contains(&0) {
        return error_doc(
            path_str.to_string(),
            "binary",
            "File contains binary NUL bytes and cannot be extracted as text.".to_string(),
        );
    }
    let raw = String::from_utf8_lossy(&bytes);
    let (cleaned, truncated) = normalize_and_cap(&raw, max_chars);
    let mime = match ext {
        Some("md" | "markdown") => Some("text/markdown".to_string()),
        Some("csv") => Some("text/csv".to_string()),
        Some("json") => Some("application/json".to_string()),
        Some("xml") => Some("application/xml".to_string()),
        _ => Some("text/plain".to_string()),
    };
    ok_doc(path_str.to_string(), mime, "text", cleaned, truncated)
}

fn extract_plain_text_if_utf8(
    path: &Path,
    path_str: &str,
    max_chars: usize,
) -> FsExtractedDocument {
    let bytes = match read_bounded_bytes(path, 65_536) {
        Ok(b) => b,
        Err(err) => return error_doc(path_str.to_string(), "skipped", err),
    };
    if bytes.contains(&0) {
        return FsExtractedDocument {
            path: path_str.to_string(),
            mime_type: None,
            extraction_method: "unsupported".to_string(),
            text: None,
            char_count: 0,
            truncated: false,
            error: None,
        };
    }
    match std::str::from_utf8(&bytes) {
        Ok(text) => {
            let (cleaned, truncated) = normalize_and_cap(text, max_chars);
            ok_doc(
                path_str.to_string(),
                Some("text/plain".to_string()),
                "text",
                cleaned,
                truncated,
            )
        }
        Err(_) => FsExtractedDocument {
            path: path_str.to_string(),
            mime_type: None,
            extraction_method: "unsupported".to_string(),
            text: None,
            char_count: 0,
            truncated: false,
            error: None,
        },
    }
}

fn extract_html(path: &Path, path_str: &str, max_chars: usize) -> FsExtractedDocument {
    let bytes = match read_bounded_bytes(path, MAX_TEXT_READ_BYTES) {
        Ok(b) => b,
        Err(err) => return error_doc(path_str.to_string(), "html", err),
    };
    let raw = String::from_utf8_lossy(&bytes);
    let stripped = strip_markup_tags(&raw);
    let (cleaned, truncated) = normalize_and_cap(&stripped, max_chars);
    ok_doc(
        path_str.to_string(),
        Some("text/html".to_string()),
        "html",
        cleaned,
        truncated,
    )
}

fn extract_rtf(path: &Path, path_str: &str, max_chars: usize) -> FsExtractedDocument {
    let bytes = match read_bounded_bytes(path, MAX_TEXT_READ_BYTES) {
        Ok(b) => b,
        Err(err) => return error_doc(path_str.to_string(), "rtf", err),
    };
    let raw = String::from_utf8_lossy(&bytes);
    let stripped = strip_rtf_controls(&raw);
    let (cleaned, truncated) = normalize_and_cap(&stripped, max_chars);
    ok_doc(
        path_str.to_string(),
        Some("application/rtf".to_string()),
        "rtf",
        cleaned,
        truncated,
    )
}

fn extract_pdf(path: &Path, path_str: &str, max_chars: usize) -> FsExtractedDocument {
    // Quick magic-header sanity check so misnamed/corrupt files never enter the PDF parser.
    match read_bounded_bytes(path, 1024) {
        Ok(header) => {
            if !header.windows(5).any(|w| w == b"%PDF-") {
                return error_doc(
                    path_str.to_string(),
                    "pdf",
                    "File does not have a valid PDF header (corrupted or misnamed file)."
                        .to_string(),
                );
            }
        }
        Err(err) => return error_doc(path_str.to_string(), "pdf", err),
    }

    // Run third-party `pdf-extract` on an isolated 8 MiB stack worker with a per-file timeout.
    // On Windows, default OS threads have a 1 MiB stack and deeply nested PDFs can overflow or
    // hang; isolating each PDF protects both stack depth and responsiveness.
    let path_owned = path.to_path_buf();
    let (tx, rx) = mpsc::channel();
    let spawn_res = std::thread::Builder::new()
        .name("pdf-extract".to_string())
        .stack_size(PDF_WORKER_STACK_BYTES)
        .spawn(move || {
            let outcome = catch_unwind(AssertUnwindSafe(move || {
                pdf_extract::extract_text(&path_owned)
            }));
            let _ = tx.send(outcome);
        });

    let extracted = match spawn_res {
        Ok(_) => match rx.recv_timeout(PER_PDF_EXTRACT_TIMEOUT) {
            Ok(outcome) => outcome,
            Err(mpsc::RecvTimeoutError::Timeout) => {
                return pdf_fallback_or_error(
                    path,
                    path_str,
                    max_chars,
                    "PDF text extraction timed out after 5s (complex or malformed PDF)."
                        .to_string(),
                );
            }
            Err(mpsc::RecvTimeoutError::Disconnected) => {
                return pdf_fallback_or_error(
                    path,
                    path_str,
                    max_chars,
                    "PDF parser aborted while reading malformed or unsupported content."
                        .to_string(),
                );
            }
        },
        Err(_) => catch_unwind(AssertUnwindSafe(|| pdf_extract::extract_text(path))),
    };

    match extracted {
        Ok(Ok(raw)) => {
            let (cleaned, truncated) = normalize_and_cap(&raw, max_chars);
            ok_doc(
                path_str.to_string(),
                Some("application/pdf".to_string()),
                "pdf",
                cleaned,
                truncated,
            )
        }
        Ok(Err(err)) => pdf_fallback_or_error(
            path,
            path_str,
            max_chars,
            format!("PDF text extraction failed: {err}"),
        ),
        Err(_) => pdf_fallback_or_error(
            path,
            path_str,
            max_chars,
            "PDF parser encountered malformed or unsupported content.".to_string(),
        ),
    }
}

fn pdf_fallback_or_error(
    path: &Path,
    path_str: &str,
    max_chars: usize,
    error_message: String,
) -> FsExtractedDocument {
    // Fall back to lightweight header literal peek for minimal/non-standard PDFs.
    if let Ok(bytes) = read_bounded_bytes(path, 65_536) {
        if let Some(fallback) = extract_pdf_literal_fallback(&bytes, max_chars) {
            return ok_doc(
                path_str.to_string(),
                Some("application/pdf".to_string()),
                "pdf_fallback",
                fallback,
                false,
            );
        }
    }
    error_doc(path_str.to_string(), "pdf", error_message)
}

fn extract_ooxml(
    path: &Path,
    path_str: &str,
    mime: &str,
    xml_entries: &[&str],
    max_chars: usize,
) -> FsExtractedDocument {
    let file = match File::open(path) {
        Ok(f) => f,
        Err(err) => return error_doc(path_str.to_string(), "ooxml", format!("Open failed: {err}")),
    };
    let mut archive = match zip::ZipArchive::new(file) {
        Ok(a) => a,
        Err(err) => {
            return error_doc(
                path_str.to_string(),
                "ooxml",
                format!("Invalid Office archive: {err}"),
            );
        }
    };

    let mut combined = String::new();
    for entry_name in xml_entries {
        if let Ok(entry) = archive.by_name(entry_name) {
            let mut limited = entry.take(MAX_XML_ENTRY_BYTES as u64);
            let mut xml = String::new();
            if limited.read_to_string(&mut xml).is_ok() {
                if !combined.is_empty() {
                    combined.push('\n');
                }
                combined.push_str(&strip_markup_tags(&xml));
            }
        }
    }

    let (cleaned, truncated) = normalize_and_cap(&combined, max_chars);
    ok_doc(
        path_str.to_string(),
        Some(mime.to_string()),
        "ooxml",
        cleaned,
        truncated,
    )
}

fn extract_pptx(path: &Path, path_str: &str, max_chars: usize) -> FsExtractedDocument {
    let file = match File::open(path) {
        Ok(f) => f,
        Err(err) => return error_doc(path_str.to_string(), "ooxml", format!("Open failed: {err}")),
    };
    let mut archive = match zip::ZipArchive::new(file) {
        Ok(a) => a,
        Err(err) => {
            return error_doc(
                path_str.to_string(),
                "ooxml",
                format!("Invalid PPTX archive: {err}"),
            );
        }
    };

    let mut slide_names: Vec<String> = (0..archive.len())
        .filter_map(|i| archive.by_index(i).ok().map(|f| f.name().to_string()))
        .filter(|name| name.starts_with("ppt/slides/slide") && name.ends_with(".xml"))
        .collect();
    slide_names.sort();

    let mut combined = String::new();
    for slide_name in slide_names.iter().take(40) {
        if let Ok(entry) = archive.by_name(slide_name) {
            let mut limited = entry.take(MAX_XML_ENTRY_BYTES as u64);
            let mut xml = String::new();
            if limited.read_to_string(&mut xml).is_ok() {
                if !combined.is_empty() {
                    combined.push('\n');
                }
                combined.push_str(&strip_markup_tags(&xml));
            }
        }
    }

    let (cleaned, truncated) = normalize_and_cap(&combined, max_chars);
    ok_doc(
        path_str.to_string(),
        Some(
            "application/vnd.openxmlformats-officedocument.presentationml.presentation".to_string(),
        ),
        "ooxml",
        cleaned,
        truncated,
    )
}

fn extract_image(
    path: &Path,
    path_str: &str,
    ext: Option<&str>,
    max_chars: usize,
    enable_ocr: bool,
    image_ocr: Option<ImageOcrFn<'_>>,
) -> FsExtractedDocument {
    let mime = match ext {
        Some("png") => Some("image/png".to_string()),
        Some("jpg" | "jpeg") => Some("image/jpeg".to_string()),
        Some("webp") => Some("image/webp".to_string()),
        Some("heic") => Some("image/heic".to_string()),
        Some("tif" | "tiff") => Some("image/tiff".to_string()),
        _ => Some("image/unknown".to_string()),
    };

    if !enable_ocr {
        return FsExtractedDocument {
            path: path_str.to_string(),
            mime_type: mime,
            extraction_method: "image_ocr_disabled".to_string(),
            text: None,
            char_count: 0,
            truncated: false,
            error: None,
        };
    }

    let Some(ocr_fn) = image_ocr else {
        return FsExtractedDocument {
            path: path_str.to_string(),
            mime_type: mime,
            extraction_method: "image_ocr_unavailable".to_string(),
            text: None,
            char_count: 0,
            truncated: false,
            error: None,
        };
    };

    match ocr_fn(path) {
        Ok(raw) => {
            let (cleaned, truncated) = normalize_and_cap(&raw, max_chars);
            ok_doc(path_str.to_string(), mime, "vision_ocr", cleaned, truncated)
        }
        Err(err) => error_doc(path_str.to_string(), "vision_ocr", err),
    }
}

fn read_bounded_bytes(path: &Path, max_bytes: usize) -> Result<Vec<u8>, String> {
    let file = File::open(path).map_err(|err| format!("Failed to open file: {err}"))?;
    let mut buf = Vec::new();
    file.take(max_bytes as u64)
        .read_to_end(&mut buf)
        .map_err(|err| format!("Failed to read file: {err}"))?;
    Ok(buf)
}

fn strip_markup_tags(input: &str) -> String {
    let mut out = String::with_capacity(input.len() / 2);
    let mut in_tag = false;
    let mut in_script_or_style = false;
    let mut tag_buf = String::new();

    for ch in input.chars() {
        if in_tag {
            if ch == '>' {
                in_tag = false;
                let tag_lower = tag_buf.trim().to_ascii_lowercase();
                if tag_lower.starts_with("script") || tag_lower.starts_with("style") {
                    in_script_or_style = true;
                } else if tag_lower.starts_with("/script") || tag_lower.starts_with("/style") {
                    in_script_or_style = false;
                }
                tag_buf.clear();
                out.push(' ');
            } else if tag_buf.len() < 32 {
                tag_buf.push(ch);
            }
        } else if ch == '<' {
            in_tag = true;
            tag_buf.clear();
        } else if !in_script_or_style {
            out.push(ch);
        }
    }

    out.replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&nbsp;", " ")
}

fn strip_rtf_controls(input: &str) -> String {
    let mut out = String::new();
    let mut chars = input.chars().peekable();
    while let Some(ch) = chars.next() {
        match ch {
            '{' | '}' => out.push(' '),
            '\\' => {
                while let Some(&next) = chars.peek() {
                    if next.is_ascii_alphanumeric() || next == '-' {
                        chars.next();
                    } else {
                        if next == ' ' {
                            chars.next();
                        }
                        break;
                    }
                }
                out.push(' ');
            }
            _ => out.push(ch),
        }
    }
    out
}

fn extract_pdf_literal_fallback(bytes: &[u8], max_chars: usize) -> Option<String> {
    let lossy = String::from_utf8_lossy(bytes);
    let mut collected = String::new();
    let mut inside = false;
    let mut escaped = false;
    let mut current = String::new();

    for ch in lossy.chars() {
        if inside {
            if escaped {
                escaped = false;
                continue;
            }
            if ch == '\\' {
                escaped = true;
                continue;
            }
            if ch == ')' {
                inside = false;
                let cleaned = current.trim();
                if cleaned.len() >= 3 && cleaned.chars().all(|c| !c.is_control() && c != '\u{FFFD}')
                {
                    if !collected.is_empty() {
                        collected.push(' ');
                    }
                    collected.push_str(cleaned);
                    if collected.len() >= max_chars {
                        break;
                    }
                }
                current.clear();
            } else if current.len() < 300 {
                current.push(ch);
            }
        } else if ch == '(' {
            inside = true;
            current.clear();
        }
    }

    let (normalized, _) = normalize_and_cap(&collected, max_chars);
    if normalized.is_empty() {
        None
    } else {
        Some(normalized)
    }
}

fn normalize_and_cap(raw: &str, max_chars: usize) -> (String, bool) {
    let collapsed = raw.split_whitespace().collect::<Vec<_>>().join(" ");
    let mut out = String::new();
    let mut truncated = false;
    for (count, ch) in collapsed.chars().enumerate() {
        if count >= max_chars {
            truncated = true;
            break;
        }
        out.push(ch);
    }
    (out, truncated)
}

fn ok_doc(
    path: String,
    mime_type: Option<String>,
    method: &str,
    text: String,
    truncated: bool,
) -> FsExtractedDocument {
    let char_count = text.chars().count();
    let text_opt = if char_count == 0 { None } else { Some(text) };
    FsExtractedDocument {
        path,
        mime_type,
        extraction_method: method.to_string(),
        text: text_opt,
        char_count,
        truncated,
        error: None,
    }
}

fn error_doc(path: String, method: &str, error: String) -> FsExtractedDocument {
    FsExtractedDocument {
        path,
        mime_type: None,
        extraction_method: method.to_string(),
        text: None,
        char_count: 0,
        truncated: false,
        error: Some(error),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write;

    #[test]
    fn extracts_plain_text_html_docx_and_enforces_budget() {
        let base = std::env::temp_dir().join("dap-doc-extract-test");
        let _ = std::fs::remove_dir_all(&base);
        std::fs::create_dir_all(&base).unwrap();

        // 1. Plain markdown
        let md_path = base.join("policy.md");
        std::fs::write(
            &md_path,
            "# Auto Insurance Renewal 2026\nPolicy Number: POL-88421\n",
        )
        .unwrap();

        // 2. HTML with script tag stripped
        let html_path = base.join("receipt.html");
        std::fs::write(
            &html_path,
            "<html><head><style>body{color:red}</style></head><body><h1>Flight Receipt</h1><p>Booking XYZ123</p></body></html>",
        )
        .unwrap();

        // 3. Minimal real DOCX (ZIP with word/document.xml)
        let docx_path = base.join("contract.docx");
        {
            let file = File::create(&docx_path).unwrap();
            let mut zip = zip::ZipWriter::new(file);
            let opts = zip::write::SimpleFileOptions::default();
            zip.start_file("word/document.xml", opts).unwrap();
            zip.write_all(
                b"<w:document><w:body><w:p><w:r><w:t>Lease Agreement for 42 Maple Street</w:t></w:r></w:p></w:body></w:document>",
            )
            .unwrap();
            zip.finish().unwrap();
        }

        // 4. Image using mock OCR callback
        let img_path = base.join("screenshot.png");
        std::fs::write(&img_path, [0x89, b'P', b'N', b'G', 0x0D, 0x0A, 0x1A, 0x0A]).unwrap();

        let mock_ocr = |_p: &Path| Ok("Wi-Fi Router Admin Code 99441".to_string());
        let res = extract_text_batch(
            &[md_path, html_path, docx_path, img_path],
            Some(4_000),
            Some(20_000),
            None,
            true,
            Some(&mock_ocr),
        );

        assert_eq!(res.documents.len(), 4);
        assert!(res.documents[0]
            .text
            .as_deref()
            .unwrap()
            .contains("POL-88421"));
        let html_text = res.documents[1].text.as_deref().unwrap();
        assert!(html_text.contains("Booking XYZ123"));
        assert!(!html_text.contains("color:red"));
        assert!(res.documents[2]
            .text
            .as_deref()
            .unwrap()
            .contains("Lease Agreement for 42 Maple Street"));
        assert_eq!(res.documents[3].extraction_method, "vision_ocr");
        assert!(res.documents[3].text.as_deref().unwrap().contains("99441"));

        let _ = std::fs::remove_dir_all(&base);
    }

    #[test]
    fn skips_malformed_pdf_and_corrupt_docx_without_failing_batch() {
        let base = std::env::temp_dir().join("dap-doc-extract-corrupt-test");
        let _ = std::fs::remove_dir_all(&base);
        std::fs::create_dir_all(&base).unwrap();

        let corrupt_pdf = base.join("broken.pdf");
        std::fs::write(&corrupt_pdf, b"NOT_A_REAL_PDF_\x00\xFF\xFE").unwrap();

        let broken_pdf_header = base.join("malformed_body.pdf");
        std::fs::write(&broken_pdf_header, b"%PDF-1.7\n\x00\xFFgarbage_xref_table").unwrap();

        let corrupt_docx = base.join("corrupt.docx");
        std::fs::write(&corrupt_docx, b"not a zip archive at all").unwrap();

        let good_txt = base.join("healthy.txt");
        std::fs::write(&good_txt, "Quarterly Budget Summary Q4 2026").unwrap();

        let res = extract_text_batch(
            &[corrupt_pdf, broken_pdf_header, corrupt_docx, good_txt],
            Some(4_000),
            Some(20_000),
            None,
            false,
            None,
        );

        assert_eq!(res.documents.len(), 4);
        assert!(res.documents[0].error.is_some());
        assert!(res.documents[1].error.is_some());
        assert!(res.documents[2].error.is_some());
        assert!(res.documents[3].error.is_none());
        assert!(res.documents[3]
            .text
            .as_deref()
            .unwrap()
            .contains("Quarterly Budget Summary"));

        let _ = std::fs::remove_dir_all(&base);
    }
}
