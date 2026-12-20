use windows::core::HSTRING;
use windows::Security::Credentials::UI::{
    UserConsentVerificationResult, UserConsentVerifier, UserConsentVerifierAvailability,
};

use crate::secrets::{BiometricAuthOutcome, BiometricStatus, BiometryKind};

/// Probes Windows Hello availability without showing any system prompt.
pub fn probe_biometrics() -> BiometricStatus {
    let Ok(op) = UserConsentVerifier::CheckAvailabilityAsync() else {
        return BiometricStatus::unavailable();
    };
    let Ok(availability) = op.join() else {
        return BiometricStatus::unavailable();
    };

    if availability == UserConsentVerifierAvailability::Available {
        BiometricStatus {
            biometry_type: BiometryKind::WindowsHello,
            biometry_available: true,
            device_auth_available: true,
        }
    } else {
        BiometricStatus::unavailable()
    }
}

/// Prompts the user with Windows Hello (fingerprint, face, or PIN) to unlock the in-memory
/// session credential cache. Gracefully reports `Unavailable` on PCs without Windows Hello.
pub fn authenticate_device_owner(reason: &str) -> BiometricAuthOutcome {
    let availability = match UserConsentVerifier::CheckAvailabilityAsync().and_then(|op| op.join())
    {
        Ok(val) => val,
        Err(err) => {
            return BiometricAuthOutcome::Unavailable(format!(
                "Windows Hello availability check failed: {err}"
            ));
        }
    };

    if availability != UserConsentVerifierAvailability::Available {
        return BiometricAuthOutcome::Unavailable(format!(
            "Windows Hello is unavailable ({availability:?})."
        ));
    }

    let trimmed = reason.trim();
    let effective_reason = if trimmed.is_empty() {
        "Unlock your saved AI API keys for Desktop Automation Platform"
    } else {
        trimmed
    };

    let op = match UserConsentVerifier::RequestVerificationAsync(&HSTRING::from(effective_reason)) {
        Ok(op) => op,
        Err(err) => {
            return BiometricAuthOutcome::Failed(format!(
                "Unable to display Windows Hello prompt: {err}"
            ));
        }
    };

    match op.join() {
        Ok(UserConsentVerificationResult::Verified) => BiometricAuthOutcome::Authenticated,
        Ok(UserConsentVerificationResult::Canceled) => {
            BiometricAuthOutcome::Cancelled("User canceled Windows Hello.".to_string())
        }
        Ok(
            UserConsentVerificationResult::DeviceNotPresent
            | UserConsentVerificationResult::NotConfiguredForUser
            | UserConsentVerificationResult::DisabledByPolicy,
        ) => BiometricAuthOutcome::Unavailable(
            "Windows Hello is not configured on this PC.".to_string(),
        ),
        Ok(other) => {
            BiometricAuthOutcome::Failed(format!("Windows Hello verification failed ({other:?})."))
        }
        Err(err) => BiometricAuthOutcome::Failed(format!("Windows Hello error: {err}")),
    }
}
