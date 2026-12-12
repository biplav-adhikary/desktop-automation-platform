use std::sync::{mpsc, Mutex};
use std::time::Duration;

use block2::RcBlock;
use objc2::rc::Retained;
use objc2::runtime::{AnyObject, Bool};
use objc2::{class, msg_send};
use objc2_foundation::{NSError, NSString};

use crate::secrets::{BiometricAuthOutcome, BiometricStatus, BiometryKind};

#[link(name = "LocalAuthentication", kind = "framework")]
extern "C" {}

/// `LAPolicyDeviceOwnerAuthenticationWithBiometrics` (Touch ID / Face ID / Optic ID only).
const LA_POLICY_BIOMETRICS: isize = 1;
/// `LAPolicyDeviceOwnerAuthentication` (Touch ID / Apple Watch with automatic macOS password fallback).
const LA_POLICY_DEVICE_OWNER_AUTH: isize = 2;

/// `LAErrorUserCancel` (-2), `LAErrorSystemCancel` (-4), `LAErrorAppCancel` (-9).
const LA_ERROR_USER_CANCEL: isize = -2;
const LA_ERROR_SYSTEM_CANCEL: isize = -4;
const LA_ERROR_APP_CANCEL: isize = -9;

/// `LABiometryType` values from Apple's `LocalAuthentication.framework`.
const LA_BIOMETRY_TOUCH_ID: isize = 1;
const LA_BIOMETRY_FACE_ID: isize = 2;
const LA_BIOMETRY_OPTIC_ID: isize = 4;

/// Probes macOS `LAContext` capabilities without showing any system prompt.
pub fn probe_biometrics() -> BiometricStatus {
    // SAFETY: `LAContext` is part of Apple's `LocalAuthentication.framework` linked above.
    // All Objective-C objects are retained via `objc2::rc::Retained` and released on drop.
    unsafe {
        let Some(context) = create_la_context() else {
            return BiometricStatus::unavailable();
        };

        let mut bio_err: *mut NSError = std::ptr::null_mut();
        let biometry_available: Bool = msg_send![
            &*context,
            canEvaluatePolicy: LA_POLICY_BIOMETRICS,
            error: &mut bio_err
        ];

        let biometry_raw: isize = msg_send![&*context, biometryType];
        let biometry_type = match biometry_raw {
            LA_BIOMETRY_TOUCH_ID => BiometryKind::TouchId,
            LA_BIOMETRY_FACE_ID => BiometryKind::FaceId,
            LA_BIOMETRY_OPTIC_ID => BiometryKind::OpticId,
            _ => BiometryKind::None,
        };

        let mut owner_err: *mut NSError = std::ptr::null_mut();
        let device_auth_available: Bool = msg_send![
            &*context,
            canEvaluatePolicy: LA_POLICY_DEVICE_OWNER_AUTH,
            error: &mut owner_err
        ];

        BiometricStatus {
            biometry_type,
            biometry_available: biometry_available.as_bool(),
            device_auth_available: device_auth_available.as_bool(),
        }
    }
}

/// Prompts the user with macOS `LocalAuthentication` (`LAContext`) using Touch ID / Apple Watch
/// with automatic macOS password fallback.
pub fn authenticate_device_owner(reason: &str) -> BiometricAuthOutcome {
    let trimmed = reason.trim();
    let effective_reason = if trimmed.is_empty() {
        "Unlock your saved AI API keys for Desktop Automation Platform"
    } else {
        trimmed
    };

    // SAFETY: `LAContext` evaluates policy out-of-process via `coreauthd` and invokes the reply
    // block exactly once on an internal queue. The `mpsc::Sender` is wrapped in a `Mutex<Option<_>>`
    // so the `Fn` block safely sends at most once.
    unsafe {
        let Some(context) = create_la_context() else {
            return BiometricAuthOutcome::Unavailable(
                "macOS LocalAuthentication framework is unavailable.".to_string(),
            );
        };

        let mut can_err: *mut NSError = std::ptr::null_mut();
        let can_evaluate: Bool = msg_send![
            &*context,
            canEvaluatePolicy: LA_POLICY_DEVICE_OWNER_AUTH,
            error: &mut can_err
        ];

        if !can_evaluate.as_bool() {
            let detail = describe_ns_error(can_err)
                .unwrap_or_else(|| "Device owner authentication is unavailable.".to_string());
            return BiometricAuthOutcome::Unavailable(detail);
        }

        let (tx, rx) = mpsc::channel::<BiometricAuthOutcome>();
        let sender = Mutex::new(Some(tx));

        let reply = RcBlock::new(move |success: Bool, error: *mut NSError| {
            let outcome = if success.as_bool() {
                BiometricAuthOutcome::Authenticated
            } else if !error.is_null() {
                let code: isize = msg_send![error, code];
                let detail = describe_ns_error(error)
                    .unwrap_or_else(|| "Biometric authorization did not complete.".to_string());
                if matches!(
                    code,
                    LA_ERROR_USER_CANCEL | LA_ERROR_SYSTEM_CANCEL | LA_ERROR_APP_CANCEL
                ) {
                    BiometricAuthOutcome::Cancelled(detail)
                } else {
                    BiometricAuthOutcome::Failed(detail)
                }
            } else {
                BiometricAuthOutcome::Failed("Biometric authorization failed.".to_string())
            };

            if let Ok(mut guard) = sender.lock() {
                if let Some(tx) = guard.take() {
                    let _ = tx.send(outcome);
                }
            }
        });

        let ns_reason = NSString::from_str(effective_reason);
        let _: () = msg_send![
            &*context,
            evaluatePolicy: LA_POLICY_DEVICE_OWNER_AUTH,
            localizedReason: &*ns_reason,
            reply: &*reply
        ];

        match rx.recv_timeout(Duration::from_secs(120)) {
            Ok(outcome) => outcome,
            Err(_) => {
                let _: () = msg_send![&*context, invalidate];
                BiometricAuthOutcome::Cancelled(
                    "Timed out waiting for Touch ID / password authorization.".to_string(),
                )
            }
        }
    }
}

unsafe fn create_la_context() -> Option<Retained<AnyObject>> {
    let cls = class!(LAContext);
    let alloc: *mut AnyObject = msg_send![cls, alloc];
    if alloc.is_null() {
        return None;
    }
    let obj: *mut AnyObject = msg_send![alloc, init];
    Retained::from_raw(obj)
}

unsafe fn describe_ns_error(error: *mut NSError) -> Option<String> {
    if error.is_null() {
        return None;
    }
    let desc: Retained<NSString> = msg_send![error, localizedDescription];
    let text = desc.to_string();
    if text.trim().is_empty() {
        None
    } else {
        Some(text)
    }
}
