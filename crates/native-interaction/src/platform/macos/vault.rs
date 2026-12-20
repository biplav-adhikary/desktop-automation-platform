use std::collections::BTreeMap;
use std::ffi::c_void;
use std::fs::{self, OpenOptions};
use std::io::Write;
use std::os::unix::fs::{OpenOptionsExt, PermissionsExt};
use std::path::{Path, PathBuf};
use std::sync::Mutex;

use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use zeroize::Zeroizing;

use crate::contract::{CapabilityError, CapabilityErrorCode};
use crate::scope::constant_time_eq;
use crate::secrets::validate_secret_ref;

const VAULT_FILE_NAME: &str = "credentials.vault";
const VAULT_KEY_FILE_NAME: &str = ".vault.key";
const VAULT_VERSION: u32 = 1;

const CC_ENCRYPT: u32 = 0;
const CC_DECRYPT: u32 = 1;
const CC_ALGORITHM_AES: u32 = 0;
const CC_OPTION_PKCS7_PADDING: u32 = 1;
const CC_SUCCESS: i32 = 0;
const AES256_KEY_LEN: usize = 32;
const AES_BLOCK_LEN: usize = 16;

#[repr(C)]
struct Timespec {
    tv_sec: i64,
    tv_nsec: i64,
}

#[link(name = "System")]
extern "C" {
    fn CCCrypt(
        op: u32,
        alg: u32,
        options: u32,
        key: *const c_void,
        key_length: usize,
        iv: *const c_void,
        data_in: *const c_void,
        data_in_length: usize,
        data_out: *mut c_void,
        data_out_available: usize,
        data_out_moved: *mut usize,
    ) -> i32;

    fn gethostuuid(id: *mut u8, wait: *const Timespec) -> i32;
}

#[derive(Debug, Clone, Serialize, Deserialize)]
struct VaultEnvelope {
    version: u32,
    salt_hex: String,
    entries: BTreeMap<String, VaultEntry>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
struct VaultEntry {
    iv_hex: String,
    ciphertext_hex: String,
    mac_hex: String,
}

/// Owner-only (`0600`), AES-256-CBC + HMAC-SHA256 (Encrypt-then-MAC) local credential vault used on
/// unsigned/ad-hoc macOS builds when modern Data Protection Keychain returns
/// `errSecMissingEntitlement (-34018)`.
///
/// Security model:
/// - Access is still strictly gated by `SessionCachedSecretStore` + `LocalAuthentication` Touch ID.
/// - Keys are encrypted at rest with separate AES-256 and HMAC-SHA256 keys derived from a random
///   per-install 32-byte `.vault.key` (`0600`) + the Mac's hardware UUID (`gethostuuid`) + salt.
/// - Authenticated MAC covers the `secret_ref`, IV, and ciphertext to prevent entry swapping or
///   tampering; MAC is verified in constant time before decryption.
/// - Eliminates repeated legacy Login Keychain password dialogs after every dev/unsigned rebuild.
pub struct MacOsEncryptedVault {
    dir: PathBuf,
    io_lock: Mutex<()>,
}

impl Default for MacOsEncryptedVault {
    fn default() -> Self {
        Self::new()
    }
}

impl MacOsEncryptedVault {
    pub fn new() -> Self {
        Self::at_dir(default_vault_dir())
    }

    pub fn at_dir(dir: PathBuf) -> Self {
        Self {
            dir,
            io_lock: Mutex::new(()),
        }
    }

    pub fn set_secret(&self, secret_ref: &str, value: &str) -> Result<(), CapabilityError> {
        validate_secret_ref(secret_ref)?;
        if value.trim().is_empty() {
            return Err(CapabilityError {
                code: CapabilityErrorCode::InvalidRequest,
                message: "Secret value must not be empty.".to_string(),
                retryable: false,
                recovery_hint: None,
            });
        }

        let _guard = self.io_lock.lock().unwrap();
        let master_key = self.load_or_create_master_key()?;
        let mut envelope = self.load_or_create_envelope()?;
        let salt = decode_hex_fixed::<32>(&envelope.salt_hex)?;
        let (enc_key, mac_key) = derive_keys(&master_key, &salt);

        let mut iv = [0u8; AES_BLOCK_LEN];
        getrandom::fill(&mut iv)
            .map_err(|err| vault_err(&format!("Failed to generate vault IV: {err}")))?;

        let ciphertext = aes256_cbc_crypt(CC_ENCRYPT, &enc_key, &iv, value.as_bytes())?;
        let mac = compute_entry_mac(&mac_key, secret_ref, &iv, &ciphertext);

        envelope.entries.insert(
            secret_ref.to_string(),
            VaultEntry {
                iv_hex: encode_hex(&iv),
                ciphertext_hex: encode_hex(&ciphertext),
                mac_hex: encode_hex(&mac),
            },
        );
        self.save_envelope(&envelope)
    }

    pub fn get_secret(&self, secret_ref: &str) -> Result<Option<String>, CapabilityError> {
        validate_secret_ref(secret_ref)?;
        let _guard = self.io_lock.lock().unwrap();
        let Some(envelope) = self.read_envelope_if_exists()? else {
            return Ok(None);
        };
        let Some(entry) = envelope.entries.get(secret_ref) else {
            return Ok(None);
        };

        let master_key = self.load_existing_master_key()?;
        let salt = decode_hex_fixed::<32>(&envelope.salt_hex)?;
        let (enc_key, mac_key) = derive_keys(&master_key, &salt);

        let iv = decode_hex_fixed::<AES_BLOCK_LEN>(&entry.iv_hex)?;
        let ciphertext = decode_hex(&entry.ciphertext_hex)?;
        let expected_mac = encode_hex(&compute_entry_mac(&mac_key, secret_ref, &iv, &ciphertext));

        if !constant_time_eq(&expected_mac, &entry.mac_hex) {
            return Err(vault_err(
                "Local credential vault integrity check failed (HMAC mismatch).",
            ));
        }

        let plaintext = Zeroizing::new(aes256_cbc_crypt(CC_DECRYPT, &enc_key, &iv, &ciphertext)?);
        let secret = String::from_utf8(plaintext.to_vec())
            .map_err(|_| vault_err("Decrypted vault secret is not valid UTF-8."))?;
        Ok(Some(secret))
    }

    pub fn delete_secret(&self, secret_ref: &str) -> Result<bool, CapabilityError> {
        validate_secret_ref(secret_ref)?;
        let _guard = self.io_lock.lock().unwrap();
        let Some(mut envelope) = self.read_envelope_if_exists()? else {
            return Ok(false);
        };
        let removed = envelope.entries.remove(secret_ref).is_some();
        if removed {
            self.save_envelope(&envelope)?;
        }
        Ok(removed)
    }

    pub fn has_secret(&self, secret_ref: &str) -> Result<bool, CapabilityError> {
        validate_secret_ref(secret_ref)?;
        let _guard = self.io_lock.lock().unwrap();
        let Some(envelope) = self.read_envelope_if_exists()? else {
            return Ok(false);
        };
        Ok(envelope.entries.contains_key(secret_ref))
    }

    fn vault_path(&self) -> PathBuf {
        self.dir.join(VAULT_FILE_NAME)
    }

    fn key_path(&self) -> PathBuf {
        self.dir.join(VAULT_KEY_FILE_NAME)
    }

    fn ensure_dir(&self) -> Result<(), CapabilityError> {
        fs::create_dir_all(&self.dir)
            .map_err(|err| vault_err(&format!("Failed to prepare credential vault dir: {err}")))?;
        let _ = fs::set_permissions(&self.dir, fs::Permissions::from_mode(0o700));
        Ok(())
    }

    fn load_or_create_master_key(
        &self,
    ) -> Result<Zeroizing<[u8; AES256_KEY_LEN]>, CapabilityError> {
        self.ensure_dir()?;
        let path = self.key_path();
        if path.is_file() {
            return self.load_existing_master_key();
        }
        let mut key = Zeroizing::new([0u8; AES256_KEY_LEN]);
        getrandom::fill(&mut *key)
            .map_err(|err| vault_err(&format!("Failed to generate vault master key: {err}")))?;
        write_owner_only_atomic(&path, &*key)?;
        Ok(key)
    }

    fn load_existing_master_key(&self) -> Result<Zeroizing<[u8; AES256_KEY_LEN]>, CapabilityError> {
        let path = self.key_path();
        let bytes = Zeroizing::new(
            fs::read(&path)
                .map_err(|err| vault_err(&format!("Failed to read vault master key: {err}")))?,
        );
        if bytes.len() != AES256_KEY_LEN {
            return Err(vault_err("Vault master key file has an invalid length."));
        }
        let mut key = Zeroizing::new([0u8; AES256_KEY_LEN]);
        key.copy_from_slice(&bytes);
        Ok(key)
    }

    fn read_envelope_if_exists(&self) -> Result<Option<VaultEnvelope>, CapabilityError> {
        let path = self.vault_path();
        if !path.is_file() {
            return Ok(None);
        }
        let raw = fs::read_to_string(&path)
            .map_err(|err| vault_err(&format!("Failed to read credential vault: {err}")))?;
        let envelope: VaultEnvelope = serde_json::from_str(&raw)
            .map_err(|err| vault_err(&format!("Credential vault JSON is corrupted: {err}")))?;
        if envelope.version != VAULT_VERSION {
            return Err(vault_err(&format!(
                "Unsupported credential vault version: {}.",
                envelope.version
            )));
        }
        Ok(Some(envelope))
    }

    fn load_or_create_envelope(&self) -> Result<VaultEnvelope, CapabilityError> {
        if let Some(existing) = self.read_envelope_if_exists()? {
            return Ok(existing);
        }
        let mut salt = [0u8; 32];
        getrandom::fill(&mut salt)
            .map_err(|err| vault_err(&format!("Failed to generate vault salt: {err}")))?;
        Ok(VaultEnvelope {
            version: VAULT_VERSION,
            salt_hex: encode_hex(&salt),
            entries: BTreeMap::new(),
        })
    }

    fn save_envelope(&self, envelope: &VaultEnvelope) -> Result<(), CapabilityError> {
        self.ensure_dir()?;
        let json = serde_json::to_vec_pretty(envelope)
            .map_err(|err| vault_err(&format!("Failed to serialize credential vault: {err}")))?;
        write_owner_only_atomic(&self.vault_path(), &json)
    }
}

fn default_vault_dir() -> PathBuf {
    if let Ok(home) = std::env::var("HOME") {
        return PathBuf::from(home)
            .join("Library")
            .join("Application Support")
            .join("DesktopAutomationPlatform");
    }
    std::env::temp_dir().join("DesktopAutomationPlatform")
}

fn write_owner_only_atomic(target: &Path, bytes: &[u8]) -> Result<(), CapabilityError> {
    let tmp = target.with_extension("tmp");
    let mut file = OpenOptions::new()
        .create(true)
        .truncate(true)
        .write(true)
        .mode(0o600)
        .open(&tmp)
        .map_err(|err| vault_err(&format!("Failed to open temporary vault file: {err}")))?;
    file.write_all(bytes)
        .map_err(|err| vault_err(&format!("Failed to write temporary vault file: {err}")))?;
    file.sync_all()
        .map_err(|err| vault_err(&format!("Failed to sync temporary vault file: {err}")))?;
    drop(file);
    let _ = fs::set_permissions(&tmp, fs::Permissions::from_mode(0o600));
    fs::rename(&tmp, target)
        .map_err(|err| vault_err(&format!("Failed to atomically commit vault file: {err}")))?;
    let _ = fs::set_permissions(target, fs::Permissions::from_mode(0o600));
    Ok(())
}

fn read_host_uuid() -> [u8; 16] {
    let mut uuid = [0u8; 16];
    let timeout = Timespec {
        tv_sec: 1,
        tv_nsec: 0,
    };
    // SAFETY: `uuid` is 16 writable bytes and `timeout` is a valid `timespec` pointer.
    let rc = unsafe { gethostuuid(uuid.as_mut_ptr(), &timeout) };
    if rc == 0 {
        uuid
    } else {
        [0u8; 16]
    }
}

fn derive_keys(
    master_key: &[u8; AES256_KEY_LEN],
    salt: &[u8; 32],
) -> (Zeroizing<[u8; 32]>, Zeroizing<[u8; 32]>) {
    let host_uuid = read_host_uuid();

    let mut enc_hasher = Sha256::new();
    enc_hasher.update(b"dap-vault-enc-v1");
    enc_hasher.update(master_key);
    enc_hasher.update(host_uuid);
    enc_hasher.update(salt);
    let enc_digest = enc_hasher.finalize();

    let mut mac_hasher = Sha256::new();
    mac_hasher.update(b"dap-vault-mac-v1");
    mac_hasher.update(master_key);
    mac_hasher.update(host_uuid);
    mac_hasher.update(salt);
    let mac_digest = mac_hasher.finalize();

    let mut enc_key = Zeroizing::new([0u8; 32]);
    let mut mac_key = Zeroizing::new([0u8; 32]);
    enc_key.copy_from_slice(&enc_digest);
    mac_key.copy_from_slice(&mac_digest);
    (enc_key, mac_key)
}

fn compute_entry_mac(
    mac_key: &[u8; 32],
    secret_ref: &str,
    iv: &[u8; AES_BLOCK_LEN],
    ciphertext: &[u8],
) -> [u8; 32] {
    let mut msg = Vec::with_capacity(12 + secret_ref.len() + 1 + iv.len() + ciphertext.len());
    msg.extend_from_slice(b"dap-entry-v1");
    msg.extend_from_slice(secret_ref.as_bytes());
    msg.push(0);
    msg.extend_from_slice(iv);
    msg.extend_from_slice(ciphertext);
    hmac_sha256(mac_key, &msg)
}

fn hmac_sha256(key: &[u8; 32], data: &[u8]) -> [u8; 32] {
    const BLOCK_SIZE: usize = 64;
    let mut ipad = Zeroizing::new([0x36u8; BLOCK_SIZE]);
    let mut opad = Zeroizing::new([0x5cu8; BLOCK_SIZE]);
    for i in 0..key.len() {
        ipad[i] ^= key[i];
        opad[i] ^= key[i];
    }

    let mut inner = Sha256::new();
    inner.update(*ipad);
    inner.update(data);
    let inner_digest = inner.finalize();

    let mut outer = Sha256::new();
    outer.update(*opad);
    outer.update(inner_digest);
    let outer_digest = outer.finalize();

    let mut out = [0u8; 32];
    out.copy_from_slice(&outer_digest);
    out
}

fn aes256_cbc_crypt(
    op: u32,
    key: &[u8; AES256_KEY_LEN],
    iv: &[u8; AES_BLOCK_LEN],
    input: &[u8],
) -> Result<Vec<u8>, CapabilityError> {
    let mut output = vec![0u8; input.len() + AES_BLOCK_LEN];
    let mut out_len: usize = 0;

    // SAFETY: `key` (32 bytes), `iv` (16 bytes), `input`, and `output` (input.len() + 16 bytes)
    // satisfy CommonCrypto's documented buffer size requirements for AES-256-CBC with PKCS7.
    let status = unsafe {
        CCCrypt(
            op,
            CC_ALGORITHM_AES,
            CC_OPTION_PKCS7_PADDING,
            key.as_ptr().cast::<c_void>(),
            key.len(),
            iv.as_ptr().cast::<c_void>(),
            input.as_ptr().cast::<c_void>(),
            input.len(),
            output.as_mut_ptr().cast::<c_void>(),
            output.len(),
            &mut out_len,
        )
    };
    if status != CC_SUCCESS {
        return Err(vault_err(&format!(
            "macOS CommonCrypto AES-256 operation failed (status {status})."
        )));
    }
    output.truncate(out_len);
    Ok(output)
}

fn encode_hex(bytes: &[u8]) -> String {
    const HEX: &[u8; 16] = b"0123456789abcdef";
    let mut out = String::with_capacity(bytes.len() * 2);
    for &b in bytes {
        out.push(HEX[(b >> 4) as usize] as char);
        out.push(HEX[(b & 0x0f) as usize] as char);
    }
    out
}

fn decode_hex(hex: &str) -> Result<Vec<u8>, CapabilityError> {
    let bytes = hex.as_bytes();
    if !bytes.len().is_multiple_of(2) {
        return Err(vault_err("Invalid hex encoding in credential vault."));
    }
    let mut out = Vec::with_capacity(bytes.len() / 2);
    for pair in bytes.as_chunks::<2>().0 {
        let hi = hex_nibble(pair[0])?;
        let lo = hex_nibble(pair[1])?;
        out.push((hi << 4) | lo);
    }
    Ok(out)
}

fn decode_hex_fixed<const N: usize>(hex: &str) -> Result<[u8; N], CapabilityError> {
    let vec = decode_hex(hex)?;
    if vec.len() != N {
        return Err(vault_err("Invalid fixed-length field in credential vault."));
    }
    let mut arr = [0u8; N];
    arr.copy_from_slice(&vec);
    Ok(arr)
}

fn hex_nibble(b: u8) -> Result<u8, CapabilityError> {
    match b {
        b'0'..=b'9' => Ok(b - b'0'),
        b'a'..=b'f' => Ok(b - b'a' + 10),
        b'A'..=b'F' => Ok(b - b'A' + 10),
        _ => Err(vault_err("Invalid hex character in credential vault.")),
    }
}

fn vault_err(message: &str) -> CapabilityError {
    CapabilityError {
        code: CapabilityErrorCode::InternalError,
        message: message.to_string(),
        retryable: false,
        recovery_hint: None,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn round_trips_encrypted_secrets_with_owner_only_permissions() {
        let dir = std::env::temp_dir().join(format!("dap-macos-vault-{}", std::process::id()));
        let _ = fs::remove_dir_all(&dir);
        let vault = MacOsEncryptedVault::at_dir(dir.clone());
        let ref_a = "llm.key.default.key_aabbccddeeff";
        let secret = "AIzaSySuperSecretTestValue123456";

        assert!(!vault.has_secret(ref_a).unwrap());
        assert_eq!(vault.get_secret(ref_a).unwrap(), None);

        vault.set_secret(ref_a, secret).unwrap();
        assert!(vault.has_secret(ref_a).unwrap());
        assert_eq!(vault.get_secret(ref_a).unwrap().as_deref(), Some(secret));

        let raw_vault = fs::read_to_string(dir.join(VAULT_FILE_NAME)).unwrap();
        assert!(!raw_vault.contains(secret));

        let vault_mode = fs::metadata(dir.join(VAULT_FILE_NAME))
            .unwrap()
            .permissions()
            .mode()
            & 0o777;
        let key_mode = fs::metadata(dir.join(VAULT_KEY_FILE_NAME))
            .unwrap()
            .permissions()
            .mode()
            & 0o777;
        assert_eq!(vault_mode, 0o600);
        assert_eq!(key_mode, 0o600);

        assert!(vault.delete_secret(ref_a).unwrap());
        assert!(!vault.has_secret(ref_a).unwrap());
        assert_eq!(vault.get_secret(ref_a).unwrap(), None);

        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn detects_tampered_ciphertext_and_swapped_secret_refs() {
        let dir =
            std::env::temp_dir().join(format!("dap-macos-vault-tamper-{}", std::process::id()));
        let _ = fs::remove_dir_all(&dir);
        let vault = MacOsEncryptedVault::at_dir(dir.clone());
        let ref_a = "llm.key.default.key_111111111111";
        let ref_b = "llm.key.default.key_222222222222";

        vault.set_secret(ref_a, "secret-value-one").unwrap();

        let vault_file = dir.join(VAULT_FILE_NAME);
        let mut envelope: VaultEnvelope =
            serde_json::from_str(&fs::read_to_string(&vault_file).unwrap()).unwrap();

        // Swapping the entry under a different secret_ref must fail HMAC check.
        let cloned = envelope.entries.get(ref_a).unwrap().clone();
        envelope.entries.insert(ref_b.to_string(), cloned);
        fs::write(&vault_file, serde_json::to_vec(&envelope).unwrap()).unwrap();
        assert!(vault.get_secret(ref_b).is_err());

        // Flipping a byte in ciphertext must fail HMAC check.
        if let Some(entry) = envelope.entries.get_mut(ref_a) {
            let mut bytes = entry.ciphertext_hex.clone().into_bytes();
            bytes[0] = if bytes[0] == b'0' { b'1' } else { b'0' };
            entry.ciphertext_hex = String::from_utf8(bytes).unwrap();
        }
        fs::write(&vault_file, serde_json::to_vec(&envelope).unwrap()).unwrap();
        assert!(vault.get_secret(ref_a).is_err());

        let _ = fs::remove_dir_all(&dir);
    }
}
