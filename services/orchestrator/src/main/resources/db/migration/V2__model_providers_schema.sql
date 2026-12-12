-- Milestone 5: Model Provider Configuration Metadata (zero plaintext secrets).
-- Actual BYO API keys live exclusively in the OS keychain via the Rust native layer.

CREATE TABLE model_provider_configs (
    id TEXT PRIMARY KEY,
    profile_id TEXT NOT NULL DEFAULT 'default' REFERENCES profiles (id) ON DELETE CASCADE,
    provider_id TEXT NOT NULL,
    model_id TEXT NOT NULL,
    base_url TEXT,
    secret_ref TEXT,
    is_active INTEGER NOT NULL DEFAULT 0 CHECK (is_active IN (0, 1)),
    privacy_acknowledged_at TEXT,
    created_at TEXT NOT NULL,
    updated_at TEXT NOT NULL,
    UNIQUE (profile_id, provider_id)
);

-- Guarantees at most one active model provider per local profile at the database level.
CREATE UNIQUE INDEX idx_model_provider_single_active
    ON model_provider_configs (profile_id)
    WHERE is_active = 1;

CREATE INDEX idx_model_provider_profile_updated
    ON model_provider_configs (profile_id, updated_at DESC);
