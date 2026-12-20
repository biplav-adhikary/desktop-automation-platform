use std::ptr;
use std::sync::atomic::{AtomicBool, Ordering};

use core_foundation::base::{CFType, CFTypeRef, OSStatus, TCFType};
use core_foundation::boolean::CFBoolean;
use core_foundation::data::CFData;
use core_foundation::dictionary::CFMutableDictionary;
use core_foundation::string::{CFString, CFStringRef};
use security_framework_sys::access_control::kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly;
use security_framework_sys::base::{errSecDuplicateItem, errSecItemNotFound, errSecSuccess};
use security_framework_sys::item::{
    kSecAttrAccount, kSecAttrLabel, kSecAttrService, kSecClass, kSecClassGenericPassword,
    kSecMatchLimit, kSecReturnAttributes, kSecReturnData, kSecValueData,
};
use security_framework_sys::keychain_item::{
    SecItemAdd, SecItemCopyMatching, SecItemDelete, SecItemUpdate,
};

use crate::contract::{CapabilityError, CapabilityErrorCode};
use crate::platform::macos::vault::MacOsEncryptedVault;
use crate::secrets::{
    validate_secret_ref, SecretStore, KEYCHAIN_SERVICE_NAME, LEGACY_KEYCHAIN_SERVICE_NAME,
};

#[link(name = "Security", kind = "framework")]
extern "C" {
    static kSecMatchLimitOne: CFStringRef;
    static kSecAttrAccessible: CFStringRef;
    static kSecUseDataProtectionKeychain: CFStringRef;
}

/// macOS `errSecMissingEntitlement`: returned when calling Data Protection Keychain from an
/// unsigned/ad-hoc debug binary without a Keychain Access Group entitlement.
const ERR_SEC_MISSING_ENTITLEMENT: OSStatus = -34018;
/// macOS `errSecUserCanceled` / `errSecAuthFailed`.
const ERR_SEC_USER_CANCELED: OSStatus = -128;
const ERR_SEC_AUTH_FAILED: OSStatus = -25293;

/// Modern Apple `Security.framework` (`SecItem*`) Keychain store.
///
/// Uses `kSecUseDataProtectionKeychain = true` whenever the binary has a Keychain Access Group
/// entitlement (signed `.app` releases or locally signed dev builds) and falls back cleanly to
/// modern `SecItem*` queries in the user's login keychain during unsigned `cargo tauri dev`
/// sessions — avoiding deprecated `SecKeychain*` APIs entirely.
///
/// Key UX guarantee: [`has_secret`] queries `kSecReturnAttributes` ONLY (omitting `kSecReturnData`),
/// so checking whether an entry exists never reads secret bytes or triggers a password prompt.
pub struct MacOsModernKeychainStore {
    data_protection_disabled: AtomicBool,
    logged_fallback: AtomicBool,
    vault: MacOsEncryptedVault,
}

impl Default for MacOsModernKeychainStore {
    fn default() -> Self {
        Self::new()
    }
}

impl MacOsModernKeychainStore {
    pub fn new() -> Self {
        Self {
            data_protection_disabled: AtomicBool::new(false),
            logged_fallback: AtomicBool::new(false),
            vault: MacOsEncryptedVault::new(),
        }
    }

    pub fn storage_mode(&self) -> &'static str {
        if self.data_protection_disabled.load(Ordering::Relaxed) {
            "macos_encrypted_vault_dev_fallback"
        } else {
            "macos_data_protection_keychain"
        }
    }

    fn prefer_data_protection(&self) -> bool {
        !self.data_protection_disabled.load(Ordering::Relaxed)
    }

    fn note_missing_entitlement(&self) {
        self.data_protection_disabled.store(true, Ordering::Relaxed);
        if !self.logged_fallback.swap(true, Ordering::Relaxed) {
            eprintln!(
                "[native-interaction] Modern Data Protection Keychain requires a signed app bundle \
                 (errSecMissingEntitlement -34018); using local Touch-ID-gated encrypted vault (0600) \
                 for this unsigned build to avoid legacy Login Keychain password prompts."
            );
        }
    }

    fn base_query(
        service: &str,
        account: &str,
        use_data_protection: bool,
    ) -> CFMutableDictionary<CFString, CFType> {
        let mut dict = CFMutableDictionary::<CFString, CFType>::new();
        // SAFETY: All `kSec*` static `CFStringRef` constants are owned by Apple's Security.framework
        // for the lifetime of the process; `wrap_under_get_rule` retains them safely.
        unsafe {
            dict.set(
                CFString::wrap_under_get_rule(kSecClass),
                CFString::wrap_under_get_rule(kSecClassGenericPassword).as_CFType(),
            );
            dict.set(
                CFString::wrap_under_get_rule(kSecAttrService),
                CFString::new(service).as_CFType(),
            );
            dict.set(
                CFString::wrap_under_get_rule(kSecAttrAccount),
                CFString::new(account).as_CFType(),
            );
            if use_data_protection {
                dict.set(
                    CFString::wrap_under_get_rule(kSecUseDataProtectionKeychain),
                    CFBoolean::true_value().as_CFType(),
                );
            }
        }
        dict
    }

    fn write_for_service(
        &self,
        service: &str,
        account: &str,
        value: &str,
        use_data_protection: bool,
    ) -> Result<(), OSStatus> {
        let mut add_attrs = Self::base_query(service, account, use_data_protection);
        let value_data = CFData::from_buffer(value.as_bytes());
        let item_label = format!("Desktop Automation Platform ({account})");

        unsafe {
            add_attrs.set(
                CFString::wrap_under_get_rule(kSecValueData),
                value_data.as_CFType(),
            );
            add_attrs.set(
                CFString::wrap_under_get_rule(kSecAttrLabel),
                CFString::new(&item_label).as_CFType(),
            );
            add_attrs.set(
                CFString::wrap_under_get_rule(kSecAttrAccessible),
                CFString::wrap_under_get_rule(kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly)
                    .as_CFType(),
            );

            let status = SecItemAdd(add_attrs.as_concrete_TypeRef(), ptr::null_mut());
            if status == errSecSuccess {
                return Ok(());
            }
            if status == errSecDuplicateItem {
                let query = Self::base_query(service, account, use_data_protection);
                let mut update_attrs = CFMutableDictionary::<CFString, CFType>::new();
                update_attrs.set(
                    CFString::wrap_under_get_rule(kSecValueData),
                    value_data.as_CFType(),
                );
                let update_status = SecItemUpdate(
                    query.as_concrete_TypeRef(),
                    update_attrs.as_concrete_TypeRef(),
                );
                return if update_status == errSecSuccess {
                    Ok(())
                } else {
                    Err(update_status)
                };
            }
            Err(status)
        }
    }

    fn read_for_service(
        &self,
        service: &str,
        account: &str,
        use_data_protection: bool,
    ) -> Result<Option<String>, OSStatus> {
        let mut query = Self::base_query(service, account, use_data_protection);
        unsafe {
            query.set(
                CFString::wrap_under_get_rule(kSecReturnData),
                CFBoolean::true_value().as_CFType(),
            );
            query.set(
                CFString::wrap_under_get_rule(kSecMatchLimit),
                CFString::wrap_under_get_rule(kSecMatchLimitOne).as_CFType(),
            );

            let mut result: CFTypeRef = ptr::null();
            let status = SecItemCopyMatching(query.as_concrete_TypeRef(), &mut result);
            if status == errSecItemNotFound {
                return Ok(None);
            }
            if status != errSecSuccess {
                return Err(status);
            }
            if result.is_null() {
                return Ok(None);
            }
            // SAFETY: `SecItemCopyMatching` with `kSecReturnData = true` and `kSecMatchLimitOne`
            // returns an owned `CFDataRef` on success.
            let data = CFData::wrap_under_create_rule(result as *const _);
            let secret = String::from_utf8(data.bytes().to_vec()).map_err(|_| -50)?;
            Ok(Some(secret))
        }
    }

    fn exists_for_service(
        &self,
        service: &str,
        account: &str,
        use_data_protection: bool,
    ) -> Result<bool, OSStatus> {
        let mut query = Self::base_query(service, account, use_data_protection);
        unsafe {
            // Query metadata attributes ONLY (no `kSecReturnData`) so macOS never prompts for
            // password or decrypts secret bytes just to check presence.
            query.set(
                CFString::wrap_under_get_rule(kSecReturnAttributes),
                CFBoolean::true_value().as_CFType(),
            );
            query.set(
                CFString::wrap_under_get_rule(kSecMatchLimit),
                CFString::wrap_under_get_rule(kSecMatchLimitOne).as_CFType(),
            );

            let mut result: CFTypeRef = ptr::null();
            let status = SecItemCopyMatching(query.as_concrete_TypeRef(), &mut result);
            if !result.is_null() {
                // Release owned CFType returned by SecItemCopyMatching.
                let _ = CFType::wrap_under_create_rule(result);
            }
            if status == errSecItemNotFound {
                return Ok(false);
            }
            if status == errSecSuccess {
                return Ok(true);
            }
            Err(status)
        }
    }

    fn delete_for_service(
        &self,
        service: &str,
        account: &str,
        use_data_protection: bool,
    ) -> Result<bool, OSStatus> {
        let query = Self::base_query(service, account, use_data_protection);
        unsafe {
            let status = SecItemDelete(query.as_concrete_TypeRef());
            if status == errSecItemNotFound {
                return Ok(false);
            }
            if status == errSecSuccess {
                return Ok(true);
            }
            Err(status)
        }
    }
}

impl SecretStore for MacOsModernKeychainStore {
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

        if self.prefer_data_protection() {
            match self.write_for_service(KEYCHAIN_SERVICE_NAME, secret_ref, value, true) {
                Ok(()) => return Ok(()),
                Err(ERR_SEC_MISSING_ENTITLEMENT) => self.note_missing_entitlement(),
                Err(status) => {
                    return Err(os_status_error("save credential in macOS Keychain", status))
                }
            }
        }

        // Unsigned/ad-hoc macOS builds store credentials in our Touch-ID-gated encrypted local
        // vault (0600) rather than legacy Login Keychain so rebuilds never trigger password dialogs.
        self.vault.set_secret(secret_ref, value)
    }

    fn get_secret(&self, secret_ref: &str) -> Result<Option<String>, CapabilityError> {
        validate_secret_ref(secret_ref)?;

        // 1. Try modern Data Protection Keychain under primary service name.
        if self.prefer_data_protection() {
            match self.read_for_service(KEYCHAIN_SERVICE_NAME, secret_ref, true) {
                Ok(Some(secret)) => return Ok(Some(secret)),
                Ok(None) => {}
                Err(ERR_SEC_MISSING_ENTITLEMENT) => self.note_missing_entitlement(),
                Err(status) => {
                    return Err(os_status_error(
                        "read credential from macOS Keychain",
                        status,
                    ));
                }
            }
        }

        // 2. Check the Touch-ID-gated encrypted local vault first (zero Login Keychain prompts).
        if let Some(secret) = self.vault.get_secret(secret_ref)? {
            return Ok(Some(secret));
        }

        // 3. One-time metadata-first migration from legacy macOS Login Keychain. Only invoke
        // `read_for_service` when attributes confirm the entry exists, then persist into `vault`
        // so future launches never prompt for the macOS Login Keychain password again.
        if matches!(
            self.exists_for_service(KEYCHAIN_SERVICE_NAME, secret_ref, false),
            Ok(true)
        ) {
            if let Some(secret) = self
                .read_for_service(KEYCHAIN_SERVICE_NAME, secret_ref, false)
                .map_err(|status| os_status_error("read credential from macOS Keychain", status))?
            {
                let _ = self.vault.set_secret(secret_ref, &secret);
                return Ok(Some(secret));
            }
        }

        // 4. Seamless backward-compatible fallback for pre-Spec-0008 legacy service entries.
        if secret_ref.starts_with("llm.provider.")
            && matches!(
                self.exists_for_service(LEGACY_KEYCHAIN_SERVICE_NAME, secret_ref, false),
                Ok(true)
            )
        {
            if let Some(legacy) = self
                .read_for_service(LEGACY_KEYCHAIN_SERVICE_NAME, secret_ref, false)
                .map_err(|status| {
                    os_status_error("read legacy credential from macOS Keychain", status)
                })?
            {
                let _ = self.vault.set_secret(secret_ref, &legacy);
                return Ok(Some(legacy));
            }
        }

        Ok(None)
    }

    fn delete_secret(&self, secret_ref: &str) -> Result<bool, CapabilityError> {
        validate_secret_ref(secret_ref)?;
        let mut deleted = false;

        if self.prefer_data_protection() {
            match self.delete_for_service(KEYCHAIN_SERVICE_NAME, secret_ref, true) {
                Ok(removed) => deleted |= removed,
                Err(ERR_SEC_MISSING_ENTITLEMENT) => self.note_missing_entitlement(),
                Err(status) => {
                    return Err(os_status_error(
                        "delete credential from macOS Keychain",
                        status,
                    ));
                }
            }
        }

        deleted |= self.vault.delete_secret(secret_ref)?;

        if matches!(
            self.exists_for_service(KEYCHAIN_SERVICE_NAME, secret_ref, false),
            Ok(true)
        ) {
            if let Ok(removed) = self.delete_for_service(KEYCHAIN_SERVICE_NAME, secret_ref, false) {
                deleted |= removed;
            }
        }

        if secret_ref.starts_with("llm.provider.")
            && matches!(
                self.exists_for_service(LEGACY_KEYCHAIN_SERVICE_NAME, secret_ref, false),
                Ok(true)
            )
        {
            if let Ok(removed) =
                self.delete_for_service(LEGACY_KEYCHAIN_SERVICE_NAME, secret_ref, false)
            {
                deleted |= removed;
            }
        }

        Ok(deleted)
    }

    fn has_secret(&self, secret_ref: &str) -> Result<bool, CapabilityError> {
        validate_secret_ref(secret_ref)?;

        if self.prefer_data_protection() {
            match self.exists_for_service(KEYCHAIN_SERVICE_NAME, secret_ref, true) {
                Ok(true) => return Ok(true),
                Ok(false) => {}
                Err(ERR_SEC_MISSING_ENTITLEMENT) => self.note_missing_entitlement(),
                Err(status) => {
                    return Err(os_status_error(
                        "inspect credential metadata in macOS Keychain",
                        status,
                    ));
                }
            }
        }

        if self.vault.has_secret(secret_ref)? {
            return Ok(true);
        }

        if self
            .exists_for_service(KEYCHAIN_SERVICE_NAME, secret_ref, false)
            .map_err(|status| {
                os_status_error("inspect credential metadata in macOS Keychain", status)
            })?
        {
            return Ok(true);
        }

        if secret_ref.starts_with("llm.provider.") {
            return self
                .exists_for_service(LEGACY_KEYCHAIN_SERVICE_NAME, secret_ref, false)
                .map_err(|status| {
                    os_status_error(
                        "inspect legacy credential metadata in macOS Keychain",
                        status,
                    )
                });
        }

        Ok(false)
    }
}

fn os_status_error(action: &str, status: OSStatus) -> CapabilityError {
    if status == ERR_SEC_USER_CANCELED || status == ERR_SEC_AUTH_FAILED {
        return CapabilityError {
            code: CapabilityErrorCode::PermissionDenied,
            message: format!("macOS Keychain authorization was canceled while trying to {action}."),
            retryable: true,
            recovery_hint: Some(
                "Approve Touch ID or Keychain access when prompted to unlock your API key."
                    .to_string(),
            ),
        };
    }

    CapabilityError {
        code: CapabilityErrorCode::InternalError,
        message: format!("Failed to {action} (macOS Security OSStatus {status})."),
        retryable: false,
        recovery_hint: Some(
            "Verify your macOS login keychain is unlocked and allows Desktop Automation Platform \
             to store credentials."
                .to_string(),
        ),
    }
}
