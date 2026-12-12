use std::collections::HashMap;
use std::sync::{Arc, Mutex};

use crate::contract::{CapabilityError, CapabilityErrorCode};

/// OS keychain service identifier used exclusively by this platform.
pub const KEYCHAIN_SERVICE_NAME: &str = "com.desktopautomation.platform";

/// Platform-neutral contract for storing and resolving sensitive provider credentials.
///
/// Security invariant: keys are restricted by [`validate_secret_ref`] to the `llm.provider.*`
/// namespace and secret values must never be logged or exposed through `/native/v1/capabilities`.
pub trait SecretStore: Send + Sync {
    fn set_secret(&self, secret_ref: &str, value: &str) -> Result<(), CapabilityError>;
    fn get_secret(&self, secret_ref: &str) -> Result<Option<String>, CapabilityError>;
    fn delete_secret(&self, secret_ref: &str) -> Result<bool, CapabilityError>;
    fn has_secret(&self, secret_ref: &str) -> Result<bool, CapabilityError>;
}

/// Validates that a secret reference strictly conforms to `llm.provider.<profile>.<provider>`.
///
/// Prevents arbitrary keychain keys from being read, written, or deleted.
pub fn validate_secret_ref(secret_ref: &str) -> Result<(), CapabilityError> {
    let parts: Vec<&str> = secret_ref.split('.').collect();
    if parts.len() != 4 || parts[0] != "llm" || parts[1] != "provider" {
        return Err(invalid_secret_ref(
            "Secret reference must match 'llm.provider.<profileId>.<providerId>'.",
        ));
    }

    for segment in [parts[2], parts[3]] {
        if segment.is_empty()
            || segment.len() > 32
            || !segment
                .bytes()
                .all(|b| b.is_ascii_lowercase() || b.is_ascii_digit() || b == b'-' || b == b'_')
        {
            return Err(invalid_secret_ref(
                "Secret reference segments must contain 1-32 lowercase ASCII letters, digits, '-' or '_'.",
            ));
        }
    }

    Ok(())
}

/// Builds a canonical, validated secret reference for a profile's LLM provider.
pub fn provider_secret_ref(profile_id: &str, provider_id: &str) -> Result<String, CapabilityError> {
    let reference = format!("llm.provider.{profile_id}.{provider_id}");
    validate_secret_ref(&reference)?;
    Ok(reference)
}

/// OS-native keychain implementation backed by `keyring` (macOS Keychain, Windows Credential
/// Manager, Linux Secret Service).
pub struct OsKeyringSecretStore;

impl Default for OsKeyringSecretStore {
    fn default() -> Self {
        Self
    }
}

impl OsKeyringSecretStore {
    pub fn new() -> Self {
        Self
    }
}

impl SecretStore for OsKeyringSecretStore {
    fn set_secret(&self, secret_ref: &str, value: &str) -> Result<(), CapabilityError> {
        validate_secret_ref(secret_ref)?;
        if value.trim().is_empty() {
            return Err(CapabilityError {
                code: CapabilityErrorCode::InvalidRequest,
                message: "Secret value must not be empty.".to_string(),
                retryable: false,
                recovery_hint: None,
            });
        }
        let entry = keyring::Entry::new(KEYCHAIN_SERVICE_NAME, secret_ref)
            .map_err(|err| keychain_error("initialize keychain entry", err))?;
        entry
            .set_password(value)
            .map_err(|err| keychain_error("save credential in OS keychain", err))
    }

    fn get_secret(&self, secret_ref: &str) -> Result<Option<String>, CapabilityError> {
        validate_secret_ref(secret_ref)?;
        let entry = keyring::Entry::new(KEYCHAIN_SERVICE_NAME, secret_ref)
            .map_err(|err| keychain_error("initialize keychain entry", err))?;
        match entry.get_password() {
            Ok(secret) => Ok(Some(secret)),
            Err(keyring::Error::NoEntry) => Ok(None),
            Err(err) => Err(keychain_error("read credential from OS keychain", err)),
        }
    }

    fn delete_secret(&self, secret_ref: &str) -> Result<bool, CapabilityError> {
        validate_secret_ref(secret_ref)?;
        let entry = keyring::Entry::new(KEYCHAIN_SERVICE_NAME, secret_ref)
            .map_err(|err| keychain_error("initialize keychain entry", err))?;
        match entry.delete_credential() {
            Ok(()) => Ok(true),
            Err(keyring::Error::NoEntry) => Ok(false),
            Err(err) => Err(keychain_error("delete credential from OS keychain", err)),
        }
    }

    fn has_secret(&self, secret_ref: &str) -> Result<bool, CapabilityError> {
        Ok(self.get_secret(secret_ref)?.is_some())
    }
}

/// Thread-safe in-memory secret store for deterministic unit and integration tests.
#[derive(Default)]
pub struct InMemorySecretStore {
    entries: Mutex<HashMap<String, String>>,
}

impl InMemorySecretStore {
    pub fn new() -> Self {
        Self::default()
    }
}

impl SecretStore for InMemorySecretStore {
    fn set_secret(&self, secret_ref: &str, value: &str) -> Result<(), CapabilityError> {
        validate_secret_ref(secret_ref)?;
        if value.trim().is_empty() {
            return Err(CapabilityError {
                code: CapabilityErrorCode::InvalidRequest,
                message: "Secret value must not be empty.".to_string(),
                retryable: false,
                recovery_hint: None,
            });
        }
        self.entries
            .lock()
            .unwrap()
            .insert(secret_ref.to_string(), value.to_string());
        Ok(())
    }

    fn get_secret(&self, secret_ref: &str) -> Result<Option<String>, CapabilityError> {
        validate_secret_ref(secret_ref)?;
        Ok(self.entries.lock().unwrap().get(secret_ref).cloned())
    }

    fn delete_secret(&self, secret_ref: &str) -> Result<bool, CapabilityError> {
        validate_secret_ref(secret_ref)?;
        Ok(self.entries.lock().unwrap().remove(secret_ref).is_some())
    }

    fn has_secret(&self, secret_ref: &str) -> Result<bool, CapabilityError> {
        validate_secret_ref(secret_ref)?;
        Ok(self.entries.lock().unwrap().contains_key(secret_ref))
    }
}

pub fn default_secret_store() -> Arc<dyn SecretStore> {
    Arc::new(OsKeyringSecretStore::new())
}

fn invalid_secret_ref(message: &str) -> CapabilityError {
    CapabilityError {
        code: CapabilityErrorCode::UnsafeTargetRejected,
        message: message.to_string(),
        retryable: false,
        recovery_hint: None,
    }
}

fn keychain_error(action: &str, err: keyring::Error) -> CapabilityError {
    CapabilityError {
        code: CapabilityErrorCode::InternalError,
        message: format!("Failed to {action}: {err}"),
        retryable: false,
        recovery_hint: Some(
            "Verify the OS keychain is unlocked and allows this application to store credentials."
                .to_string(),
        ),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn validates_strict_secret_ref_namespace() {
        assert!(validate_secret_ref("llm.provider.default.gemini").is_ok());
        assert!(validate_secret_ref("llm.provider.work_1.open-ai").is_ok());
        assert!(validate_secret_ref("system.wifi.password").is_err());
        assert!(validate_secret_ref("llm.provider.default.gemini.extra").is_err());
        assert!(validate_secret_ref("llm.provider.Default.gemini").is_err());
        assert!(validate_secret_ref("llm.provider..gemini").is_err());
        assert!(validate_secret_ref("llm.provider.default.gem/ini").is_err());
    }

    #[test]
    fn in_memory_secret_store_lifecycle_works() {
        let store = InMemorySecretStore::new();
        let key = provider_secret_ref("default", "gemini").unwrap();

        assert!(!store.has_secret(&key).unwrap());
        assert_eq!(store.get_secret(&key).unwrap(), None);

        store.set_secret(&key, "test-api-key-123").unwrap();
        assert!(store.has_secret(&key).unwrap());
        assert_eq!(
            store.get_secret(&key).unwrap().as_deref(),
            Some("test-api-key-123")
        );

        assert!(store.delete_secret(&key).unwrap());
        assert!(!store.delete_secret(&key).unwrap());
        assert!(!store.has_secret(&key).unwrap());
    }
}
