use std::collections::HashMap;
use std::sync::{Arc, Mutex};

use serde::Serialize;
use zeroize::Zeroizing;

use crate::contract::{CapabilityError, CapabilityErrorCode};

/// Primary OS keychain service identifier aligned with the Tauri bundle identifier.
pub const KEYCHAIN_SERVICE_NAME: &str = "com.desktopautomation.desktop";

/// Legacy service identifier used before Spec 0008 (read/delete fallback only for seamless upgrade).
pub const LEGACY_KEYCHAIN_SERVICE_NAME: &str = "com.desktopautomation.platform";

/// Platform-neutral contract for storing and resolving sensitive provider credentials.
///
/// Security invariant: keys are restricted by [`validate_secret_ref`] to the `llm.key.*` and
/// legacy `llm.provider.*` namespaces, and secret values must never be logged or exposed through
/// `/native/v1/capabilities`.
pub trait SecretStore: Send + Sync {
    fn set_secret(&self, secret_ref: &str, value: &str) -> Result<(), CapabilityError>;
    fn get_secret(&self, secret_ref: &str) -> Result<Option<String>, CapabilityError>;
    fn delete_secret(&self, secret_ref: &str) -> Result<bool, CapabilityError>;
    fn has_secret(&self, secret_ref: &str) -> Result<bool, CapabilityError>;
}

/// Biometric hardware kind reported by the host OS.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize)]
#[serde(rename_all = "snake_case")]
pub enum BiometryKind {
    TouchId,
    FaceId,
    OpticId,
    WindowsHello,
    None,
}

/// Non-interactive biometric availability snapshot (safe to probe on startup; never prompts).
#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct BiometricStatus {
    pub biometry_type: BiometryKind,
    pub biometry_available: bool,
    pub device_auth_available: bool,
}

impl BiometricStatus {
    pub fn unavailable() -> Self {
        Self {
            biometry_type: BiometryKind::None,
            biometry_available: false,
            device_auth_available: false,
        }
    }
}

/// Outcome of an OS biometric / device-owner authorization prompt.
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum BiometricAuthOutcome {
    Authenticated,
    Cancelled(String),
    Unavailable(String),
    Failed(String),
}

/// Platform-neutral contract for interactive device-owner / biometric authentication
/// (macOS `LocalAuthentication` Touch ID / Apple Watch / password fallback; future Windows Hello).
pub trait BiometricAuthenticator: Send + Sync {
    fn probe(&self) -> BiometricStatus;
    fn authenticate(&self, reason: &str) -> BiometricAuthOutcome;
}

/// Non-secret status snapshot for the in-memory credential session cache.
#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct CredentialSessionStatus {
    pub unlocked: bool,
    pub biometry_type: BiometryKind,
    pub biometry_available: bool,
    pub device_auth_available: bool,
    pub cached_key_count: usize,
    pub storage_mode: String,
}

/// Validates that a secret reference strictly conforms to either:
/// - Modern named key: `llm.key.<profileId>.<keyId>` (keyId up to 48 lowercase alphanumeric/`-`/`_`)
/// - Legacy provider key: `llm.provider.<profileId>.<providerId>` (up to 32 chars)
///
/// Prevents arbitrary keychain keys from being read, written, or deleted.
pub fn validate_secret_ref(secret_ref: &str) -> Result<(), CapabilityError> {
    let parts: Vec<&str> = secret_ref.split('.').collect();
    if parts.len() != 4 || parts[0] != "llm" {
        return Err(invalid_secret_ref(
            "Secret reference must match 'llm.key.<profileId>.<keyId>' or 'llm.provider.<profileId>.<providerId>'.",
        ));
    }

    let max_last_len = match parts[1] {
        "key" => 48,
        "provider" => 32,
        _ => {
            return Err(invalid_secret_ref(
                "Secret reference namespace must be 'llm.key' or 'llm.provider'.",
            ));
        }
    };

    if !is_valid_segment(parts[2], 32) || !is_valid_segment(parts[3], max_last_len) {
        return Err(invalid_secret_ref(
            "Secret reference segments must contain lowercase ASCII letters, digits, '-' or '_'.",
        ));
    }

    Ok(())
}

fn is_valid_segment(segment: &str, max_len: usize) -> bool {
    !segment.is_empty()
        && segment.len() <= max_len
        && segment
            .bytes()
            .all(|b| b.is_ascii_lowercase() || b.is_ascii_digit() || b == b'-' || b == b'_')
}

/// Builds a canonical, validated secret reference for a named API key.
pub fn named_key_secret_ref(profile_id: &str, key_id: &str) -> Result<String, CapabilityError> {
    let reference = format!("llm.key.{profile_id}.{key_id}");
    validate_secret_ref(&reference)?;
    Ok(reference)
}

/// Builds a legacy, validated secret reference for a profile's LLM provider.
pub fn provider_secret_ref(profile_id: &str, provider_id: &str) -> Result<String, CapabilityError> {
    let reference = format!("llm.provider.{profile_id}.{provider_id}");
    validate_secret_ref(&reference)?;
    Ok(reference)
}

/// Generates a non-sensitive masked display hint for an API key (never exposes the raw key).
pub fn compute_key_hint(raw_key: &str) -> String {
    let trimmed = raw_key.trim();
    let chars: Vec<char> = trimmed.chars().collect();
    if chars.len() >= 12 {
        let prefix: String = chars[..4].iter().collect();
        let suffix: String = chars[chars.len() - 4..].iter().collect();
        format!("{prefix}••••{suffix}")
    } else if chars.len() >= 6 {
        let suffix: String = chars[chars.len() - 3..].iter().collect();
        format!("••••{suffix}")
    } else {
        "••••••".to_string()
    }
}

/// Generates a random, URL-safe key identifier (`key_<12 lowercase hex chars>`).
pub fn generate_key_id() -> Result<String, CapabilityError> {
    let mut bytes = [0u8; 6];
    getrandom::fill(&mut bytes).map_err(|err| CapabilityError {
        code: CapabilityErrorCode::InternalError,
        message: format!("Failed to generate random key identifier: {err}"),
        retryable: false,
        recovery_hint: None,
    })?;
    let mut hex = String::with_capacity(16);
    hex.push_str("key_");
    for byte in bytes {
        use std::fmt::Write;
        let _ = write!(&mut hex, "{byte:02x}");
    }
    Ok(hex)
}

/// macOS Touch ID / Apple Watch / Password authenticator backed by `LocalAuthentication.framework`.
#[cfg(target_os = "macos")]
pub struct MacOsBiometricAuthenticator;

#[cfg(target_os = "macos")]
impl BiometricAuthenticator for MacOsBiometricAuthenticator {
    fn probe(&self) -> BiometricStatus {
        crate::platform::macos::biometrics::probe_biometrics()
    }

    fn authenticate(&self, reason: &str) -> BiometricAuthOutcome {
        crate::platform::macos::biometrics::authenticate_device_owner(reason)
    }
}

/// Windows Hello authenticator (fingerprint, face, or PIN) backed by `UserConsentVerifier`.
#[cfg(target_os = "windows")]
pub struct WindowsHelloBiometricAuthenticator;

#[cfg(target_os = "windows")]
impl BiometricAuthenticator for WindowsHelloBiometricAuthenticator {
    fn probe(&self) -> BiometricStatus {
        crate::platform::windows::biometrics::probe_biometrics()
    }

    fn authenticate(&self, reason: &str) -> BiometricAuthOutcome {
        crate::platform::windows::biometrics::authenticate_device_owner(reason)
    }
}

/// Pass-through authenticator used on platforms without an integrated biometric adapter yet,
/// or in deterministic unit tests.
pub struct PassThroughAuthenticator;

impl BiometricAuthenticator for PassThroughAuthenticator {
    fn probe(&self) -> BiometricStatus {
        BiometricStatus::unavailable()
    }

    fn authenticate(&self, _reason: &str) -> BiometricAuthOutcome {
        BiometricAuthOutcome::Authenticated
    }
}

#[derive(Default)]
struct SessionCacheState {
    unlocked: bool,
    entries: HashMap<String, Zeroizing<String>>,
}

/// Biometric-gated, session-cached credential vault.
///
/// Design invariants (Spec 0008):
/// - Starts **locked** on app boot — zero Keychain reads and zero prompts at startup.
/// - Unlocks lazily once per app session via OS biometrics (`LAContext` Touch ID on macOS) when
///   an AI/Hybrid workflow or connection test requests a secret.
/// - Holds decrypted secrets strictly in Rust process memory wrapped in [`Zeroizing<String>`].
/// - Clears and zeroizes the entire cache when the app closes, when [`lock_session`] is called,
///   or whenever **any key is deleted** via [`delete_secret`].
pub struct SessionCachedSecretStore {
    backing: Arc<dyn SecretStore>,
    authenticator: Arc<dyn BiometricAuthenticator>,
    storage_mode: String,
    cache: Mutex<SessionCacheState>,
    auth_gate: Mutex<()>,
}

impl SessionCachedSecretStore {
    pub fn new(
        backing: Arc<dyn SecretStore>,
        authenticator: Arc<dyn BiometricAuthenticator>,
        storage_mode: impl Into<String>,
    ) -> Self {
        Self {
            backing,
            authenticator,
            storage_mode: storage_mode.into(),
            cache: Mutex::new(SessionCacheState::default()),
            auth_gate: Mutex::new(()),
        }
    }

    /// Returns current session lock & biometric hardware status without prompting the user.
    pub fn session_status(&self) -> CredentialSessionStatus {
        let bio = self.authenticator.probe();
        let guard = self.cache.lock().unwrap();
        CredentialSessionStatus {
            unlocked: guard.unlocked,
            biometry_type: bio.biometry_type,
            biometry_available: bio.biometry_available,
            device_auth_available: bio.device_auth_available,
            cached_key_count: guard.entries.len(),
            storage_mode: self.storage_mode.clone(),
        }
    }

    /// Explicitly unlocks the credential session via OS biometrics (if currently locked) and
    /// optionally preloads the given `secret_refs` into the `Zeroizing` in-memory session cache.
    pub fn unlock_session(
        &self,
        reason: &str,
        preload_refs: &[String],
    ) -> Result<CredentialSessionStatus, CapabilityError> {
        for secret_ref in preload_refs {
            validate_secret_ref(secret_ref)?;
        }

        {
            let _auth_guard = self.auth_gate.lock().unwrap();
            let already_unlocked = self.cache.lock().unwrap().unlocked;
            if !already_unlocked {
                self.run_biometric_gate(reason)?;
                self.cache.lock().unwrap().unlocked = true;
            }
        }

        // Preload any requested refs while unlocked so subsequent LLM turns hit memory directly.
        for secret_ref in preload_refs {
            let already_cached = self.cache.lock().unwrap().entries.contains_key(secret_ref);
            if !already_cached {
                if let Some(secret) = self.backing.get_secret(secret_ref)? {
                    self.cache
                        .lock()
                        .unwrap()
                        .entries
                        .insert(secret_ref.clone(), Zeroizing::new(secret));
                }
            }
        }

        Ok(self.session_status())
    }

    /// Immediately wipes and zeroizes all cached secrets and returns the session to locked state.
    pub fn lock_session(&self) -> CredentialSessionStatus {
        {
            let mut guard = self.cache.lock().unwrap();
            guard.entries.clear();
            guard.unlocked = false;
        }
        self.session_status()
    }

    fn run_biometric_gate(&self, reason: &str) -> Result<(), CapabilityError> {
        match self.authenticator.authenticate(reason) {
            BiometricAuthOutcome::Authenticated => Ok(()),
            BiometricAuthOutcome::Cancelled(detail) => Err(CapabilityError {
                code: CapabilityErrorCode::PermissionDenied,
                message: format!("Biometric / device password authorization was canceled: {detail}"),
                retryable: true,
                recovery_hint: Some(
                    "Authenticate with Touch ID, Windows Hello, or your device password when launching an AI workflow."
                        .to_string(),
                ),
            }),
            BiometricAuthOutcome::Unavailable(_detail) => {
                // On headless machines or PCs without biometrics configured, allow fallback to OS
                // credential vault access control rather than bricking workflows.
                Ok(())
            }
            BiometricAuthOutcome::Failed(detail) => Err(CapabilityError {
                code: CapabilityErrorCode::PermissionDenied,
                message: format!("Device owner authorization failed: {detail}"),
                retryable: true,
                recovery_hint: Some(
                    "Retry Touch ID, Windows Hello, or enter your device password to unlock your API keys."
                        .to_string(),
                ),
            }),
        }
    }
}

impl SecretStore for SessionCachedSecretStore {
    fn set_secret(&self, secret_ref: &str, value: &str) -> Result<(), CapabilityError> {
        self.backing.set_secret(secret_ref, value)?;
        // Keep session cache warm if the session is already unlocked; if locked, leave locked
        // so the user still authenticates lazily before first workflow execution.
        let mut guard = self.cache.lock().unwrap();
        if guard.unlocked {
            guard
                .entries
                .insert(secret_ref.to_string(), Zeroizing::new(value.to_string()));
        }
        Ok(())
    }

    fn get_secret(&self, secret_ref: &str) -> Result<Option<String>, CapabilityError> {
        validate_secret_ref(secret_ref)?;

        {
            let guard = self.cache.lock().unwrap();
            if guard.unlocked {
                if let Some(cached) = guard.entries.get(secret_ref) {
                    return Ok(Some((**cached).clone()));
                }
            }
        }

        // Defense-in-depth: if a client calls the orchestrator without calling unlock_session
        // first, lazily gate access with biometrics (serialized so concurrent calls never show
        // duplicate OS dialogs).
        {
            let _auth_guard = self.auth_gate.lock().unwrap();
            let unlocked = self.cache.lock().unwrap().unlocked;
            if !unlocked {
                self.run_biometric_gate(
                    "Unlock your saved AI API key for Desktop Automation Platform",
                )?;
                self.cache.lock().unwrap().unlocked = true;
            } else if let Some(cached) = self.cache.lock().unwrap().entries.get(secret_ref) {
                return Ok(Some((**cached).clone()));
            }
        }

        let resolved = self.backing.get_secret(secret_ref)?;
        if let Some(ref secret) = resolved {
            self.cache
                .lock()
                .unwrap()
                .entries
                .insert(secret_ref.to_string(), Zeroizing::new(secret.clone()));
        }
        Ok(resolved)
    }

    fn delete_secret(&self, secret_ref: &str) -> Result<bool, CapabilityError> {
        validate_secret_ref(secret_ref)?;
        let deleted = self.backing.delete_secret(secret_ref)?;
        // Security invariant (Spec 0008): deleting any key immediately purges and re-locks the
        // session cache so removed credentials cannot linger in memory.
        {
            let mut guard = self.cache.lock().unwrap();
            guard.entries.clear();
            guard.unlocked = false;
        }
        Ok(deleted)
    }

    fn has_secret(&self, secret_ref: &str) -> Result<bool, CapabilityError> {
        validate_secret_ref(secret_ref)?;
        if self.cache.lock().unwrap().entries.contains_key(secret_ref) {
            return Ok(true);
        }
        self.backing.has_secret(secret_ref)
    }
}

/// Cross-platform fallback credential store backed by `keyring` (Windows Credential Manager,
/// Linux Secret Service). On macOS, [`crate::platform::macos::keychain::MacOsModernKeychainStore`]
/// is used instead so we avoid legacy `SecKeychain*` APIs.
#[cfg(not(target_os = "macos"))]
pub struct OsKeyringSecretStore;

#[cfg(not(target_os = "macos"))]
impl Default for OsKeyringSecretStore {
    fn default() -> Self {
        Self
    }
}

#[cfg(not(target_os = "macos"))]
impl OsKeyringSecretStore {
    pub fn new() -> Self {
        Self
    }
}

#[cfg(not(target_os = "macos"))]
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
            Err(keyring::Error::NoEntry) => {
                if secret_ref.starts_with("llm.provider.") {
                    let legacy = keyring::Entry::new(LEGACY_KEYCHAIN_SERVICE_NAME, secret_ref)
                        .map_err(|err| keychain_error("initialize legacy keychain entry", err))?;
                    match legacy.get_password() {
                        Ok(secret) => return Ok(Some(secret)),
                        Err(keyring::Error::NoEntry) => return Ok(None),
                        Err(err) => {
                            return Err(keychain_error(
                                "read legacy credential from OS keychain",
                                err,
                            ))
                        }
                    }
                }
                Ok(None)
            }
            Err(err) => Err(keychain_error("read credential from OS keychain", err)),
        }
    }

    fn delete_secret(&self, secret_ref: &str) -> Result<bool, CapabilityError> {
        validate_secret_ref(secret_ref)?;
        let entry = keyring::Entry::new(KEYCHAIN_SERVICE_NAME, secret_ref)
            .map_err(|err| keychain_error("initialize keychain entry", err))?;
        let mut deleted = match entry.delete_credential() {
            Ok(()) => true,
            Err(keyring::Error::NoEntry) => false,
            Err(err) => return Err(keychain_error("delete credential from OS keychain", err)),
        };
        if secret_ref.starts_with("llm.provider.") {
            if let Ok(legacy) = keyring::Entry::new(LEGACY_KEYCHAIN_SERVICE_NAME, secret_ref) {
                if legacy.delete_credential().is_ok() {
                    deleted = true;
                }
            }
        }
        Ok(deleted)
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

/// Constructs the platform-native biometric-gated, session-cached credential vault.
pub fn default_credential_vault() -> Arc<SessionCachedSecretStore> {
    #[cfg(target_os = "macos")]
    {
        let keychain = Arc::new(crate::platform::macos::keychain::MacOsModernKeychainStore::new());
        let mode = keychain.storage_mode().to_string();
        Arc::new(SessionCachedSecretStore::new(
            keychain,
            Arc::new(MacOsBiometricAuthenticator),
            mode,
        ))
    }

    #[cfg(target_os = "windows")]
    {
        Arc::new(SessionCachedSecretStore::new(
            Arc::new(OsKeyringSecretStore::new()),
            Arc::new(WindowsHelloBiometricAuthenticator),
            "windows_credential_manager",
        ))
    }

    #[cfg(not(any(target_os = "macos", target_os = "windows")))]
    {
        Arc::new(SessionCachedSecretStore::new(
            Arc::new(OsKeyringSecretStore::new()),
            Arc::new(PassThroughAuthenticator),
            "os_keyring",
        ))
    }
}

pub fn default_secret_store() -> Arc<dyn SecretStore> {
    default_credential_vault()
}

fn invalid_secret_ref(message: &str) -> CapabilityError {
    CapabilityError {
        code: CapabilityErrorCode::UnsafeTargetRejected,
        message: message.to_string(),
        retryable: false,
        recovery_hint: None,
    }
}

#[cfg(not(target_os = "macos"))]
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
    use std::sync::atomic::{AtomicUsize, Ordering};

    use super::*;

    struct CountingAuthenticator {
        calls: AtomicUsize,
        should_cancel: bool,
    }

    impl CountingAuthenticator {
        fn allow() -> Self {
            Self {
                calls: AtomicUsize::new(0),
                should_cancel: false,
            }
        }

        fn cancel() -> Self {
            Self {
                calls: AtomicUsize::new(0),
                should_cancel: true,
            }
        }

        fn count(&self) -> usize {
            self.calls.load(Ordering::SeqCst)
        }
    }

    impl BiometricAuthenticator for CountingAuthenticator {
        fn probe(&self) -> BiometricStatus {
            BiometricStatus {
                biometry_type: BiometryKind::TouchId,
                biometry_available: true,
                device_auth_available: true,
            }
        }

        fn authenticate(&self, _reason: &str) -> BiometricAuthOutcome {
            self.calls.fetch_add(1, Ordering::SeqCst);
            if self.should_cancel {
                BiometricAuthOutcome::Cancelled("User canceled".to_string())
            } else {
                BiometricAuthOutcome::Authenticated
            }
        }
    }

    #[test]
    fn validates_strict_secret_ref_namespaces() {
        assert!(validate_secret_ref("llm.provider.default.gemini").is_ok());
        assert!(validate_secret_ref("llm.provider.work_1.open-ai").is_ok());
        assert!(validate_secret_ref("llm.key.default.key_a1b2c3d4e5f6").is_ok());
        assert!(validate_secret_ref("system.wifi.password").is_err());
        assert!(validate_secret_ref("llm.provider.default.gemini.extra").is_err());
        assert!(validate_secret_ref("llm.provider.Default.gemini").is_err());
        assert!(validate_secret_ref("llm.key..key_123").is_err());
        assert!(validate_secret_ref("llm.key.default.gem/ini").is_err());
    }

    #[test]
    fn computes_safe_masked_key_hints() {
        assert_eq!(
            compute_key_hint("AIzaSyABCDEF1234567890wxyz"),
            "AIza••••wxyz"
        );
        assert_eq!(compute_key_hint("sk-12345"), "••••345");
        assert_eq!(compute_key_hint("short"), "••••••");
    }

    #[test]
    fn generates_valid_named_key_ids_and_refs() {
        let key_id = generate_key_id().unwrap();
        assert!(key_id.starts_with("key_"));
        assert_eq!(key_id.len(), 16);
        let secret_ref = named_key_secret_ref("default", &key_id).unwrap();
        assert!(validate_secret_ref(&secret_ref).is_ok());
    }

    #[test]
    fn session_vault_prompts_lazily_once_caches_for_session_and_locks_on_delete() {
        let backing = Arc::new(InMemorySecretStore::new());
        let auth = Arc::new(CountingAuthenticator::allow());
        let vault = SessionCachedSecretStore::new(
            backing,
            Arc::clone(&auth) as Arc<dyn BiometricAuthenticator>,
            "test_memory",
        );

        let ref_a = named_key_secret_ref("default", "key_aaaaaaaaaaaa").unwrap();
        let ref_b = named_key_secret_ref("default", "key_bbbbbbbbbbbb").unwrap();

        // Saving keys and checking status must NOT prompt biometrics.
        vault.set_secret(&ref_a, "secret-key-a").unwrap();
        vault.set_secret(&ref_b, "secret-key-b").unwrap();
        assert_eq!(auth.count(), 0);
        assert!(!vault.session_status().unlocked);
        assert!(vault.has_secret(&ref_a).unwrap());
        assert_eq!(auth.count(), 0);

        // First unlock triggers biometrics once and preloads ref_a.
        let status = vault
            .unlock_session("Run AI Folder Organizer", std::slice::from_ref(&ref_a))
            .unwrap();
        assert!(status.unlocked);
        assert_eq!(status.cached_key_count, 1);
        assert_eq!(auth.count(), 1);

        // Repeated reads and second unlock hit memory cache without re-prompting.
        assert_eq!(
            vault.get_secret(&ref_a).unwrap().as_deref(),
            Some("secret-key-a")
        );
        assert_eq!(
            vault.get_secret(&ref_b).unwrap().as_deref(),
            Some("secret-key-b")
        );
        let _ = vault.unlock_session("Run again", &[]).unwrap();
        assert_eq!(auth.count(), 1);
        assert_eq!(vault.session_status().cached_key_count, 2);

        // Deleting ANY key purges and re-locks the session cache immediately.
        assert!(vault.delete_secret(&ref_b).unwrap());
        let locked = vault.session_status();
        assert!(!locked.unlocked);
        assert_eq!(locked.cached_key_count, 0);

        // Next read lazily triggers biometrics again.
        assert_eq!(
            vault.get_secret(&ref_a).unwrap().as_deref(),
            Some("secret-key-a")
        );
        assert_eq!(auth.count(), 2);
    }

    #[test]
    fn session_vault_fails_closed_when_biometric_auth_is_cancelled() {
        let backing = Arc::new(InMemorySecretStore::new());
        let auth = Arc::new(CountingAuthenticator::cancel());
        let vault = SessionCachedSecretStore::new(backing, auth, "test_memory");

        let ref_a = named_key_secret_ref("default", "key_cccccccccccc").unwrap();
        vault.set_secret(&ref_a, "secret-key-c").unwrap();

        let err = vault
            .unlock_session("Run workflow", std::slice::from_ref(&ref_a))
            .unwrap_err();
        assert_eq!(err.code, CapabilityErrorCode::PermissionDenied);
        assert!(!vault.session_status().unlocked);
        assert_eq!(vault.session_status().cached_key_count, 0);
    }
}
