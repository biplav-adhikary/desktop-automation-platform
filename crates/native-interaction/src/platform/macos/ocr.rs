use std::path::Path;

use objc2::rc::Retained;
use objc2::AnyThread;
use objc2_foundation::{NSArray, NSDictionary, NSString, NSURL};
use objc2_vision::{
    VNImageRequestHandler, VNRecognizeTextRequest, VNRequest, VNRequestTextRecognitionLevel,
};

/// Performs on-device macOS Apple Vision OCR (`VNRecognizeTextRequest`) on an image file.
///
/// Runs 100% locally without transmitting raw image bytes to external services.
pub fn recognize_text_in_image(path: &Path) -> Result<String, String> {
    let path_str = path
        .to_str()
        .ok_or_else(|| "Image path is not valid UTF-8.".to_string())?;

    // SAFETY: All Objective-C objects are created via `objc2`'s type-safe bindings with retained
    // ownership and scoped strictly to this synchronous call.
    unsafe {
        let ns_path = NSString::from_str(path_str);
        let url = NSURL::fileURLWithPath(&ns_path);
        let options = NSDictionary::new();

        let handler = VNImageRequestHandler::initWithURL_options(
            VNImageRequestHandler::alloc(),
            &url,
            &options,
        );
        let request = VNRecognizeTextRequest::init(VNRecognizeTextRequest::alloc());
        request.setRecognitionLevel(VNRequestTextRecognitionLevel::Accurate);
        request.setUsesLanguageCorrection(true);

        let base_request: Retained<VNRequest> =
            Retained::into_super(Retained::into_super(request.clone()));
        let requests = NSArray::from_retained_slice(&[base_request]);

        handler
            .performRequests_error(&requests)
            .map_err(|err| format!("Apple Vision OCR failed: {err}"))?;

        let Some(observations) = request.results() else {
            return Ok(String::new());
        };

        let mut lines = Vec::new();
        for observation in observations.iter() {
            let candidates = observation.topCandidates(1);
            if let Some(best) = candidates.firstObject() {
                let text = best.string().to_string();
                let trimmed = text.trim();
                if !trimmed.is_empty() {
                    lines.push(trimmed.to_string());
                }
            }
        }
        Ok(lines.join("\n"))
    }
}
