-- Milestone 6.5 (Spec 0008): Named API Key Metadata & Default Selection (zero plaintext secrets).
-- Raw BYO API keys live exclusively in the OS Keychain via the Rust native layer.

CREATE TABLE model_api_keys (
    id TEXT PRIMARY KEY,
    profile_id TEXT NOT NULL DEFAULT 'default' REFERENCES profiles (id) ON DELETE CASCADE,
    provider_id TEXT NOT NULL,
    label TEXT NOT NULL,
    secret_ref TEXT NOT NULL,
    key_hint TEXT NOT NULL DEFAULT '',
    is_default INTEGER NOT NULL DEFAULT 0 CHECK (is_default IN (0, 1)),
    created_at TEXT NOT NULL,
    updated_at TEXT NOT NULL
);

-- Guarantees at most one default named API key per (profile, provider).
CREATE UNIQUE INDEX idx_model_api_keys_single_default
    ON model_api_keys (profile_id, provider_id)
    WHERE is_default = 1;

CREATE INDEX idx_model_api_keys_profile_provider
    ON model_api_keys (profile_id, provider_id, is_default DESC, updated_at DESC);

-- Seamlessly migrate any pre-Spec-0008 provider secret_ref into a named default key.
INSERT INTO model_api_keys (
    id, profile_id, provider_id, label, secret_ref, key_hint, is_default, created_at, updated_at
)
SELECT
    'legacy_' || provider_id,
    profile_id,
    provider_id,
    'Saved ' || UPPER(SUBSTR(provider_id, 1, 1)) || SUBSTR(provider_id, 2) || ' Key',
    secret_ref,
    'Keychain',
    1,
    created_at,
    updated_at
FROM model_provider_configs
WHERE secret_ref IS NOT NULL AND TRIM(secret_ref) <> '';
