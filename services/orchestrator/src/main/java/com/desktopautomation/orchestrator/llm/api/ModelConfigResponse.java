package com.desktopautomation.orchestrator.llm.api;

import com.desktopautomation.orchestrator.llm.domain.ModelLocality;
import java.time.Instant;
import java.util.List;

/** Non-secret configuration response returned to UI/clients. */
public record ModelConfigResponse(
        ConfiguredProviderSummary active,
        List<ConfiguredProviderSummary> configuredProviders,
        List<ApiKeySummary> apiKeys) {

    public ModelConfigResponse {
        configuredProviders =
                configuredProviders == null ? List.of() : List.copyOf(configuredProviders);
        apiKeys = apiKeys == null ? List.of() : List.copyOf(apiKeys);
    }

    public record ConfiguredProviderSummary(
            String providerId,
            String displayName,
            String modelId,
            ModelLocality locality,
            String baseUrl,
            boolean requiresApiKey,
            boolean hasApiKey,
            boolean active,
            boolean privacyAcknowledged,
            Instant privacyAcknowledgedAt,
            Instant updatedAt,
            String defaultKeyId,
            String defaultKeyLabel,
            String defaultKeyHint,
            String activeSecretRef,
            List<ApiKeySummary> apiKeys) {

        public ConfiguredProviderSummary {
            apiKeys = apiKeys == null ? List.of() : List.copyOf(apiKeys);
        }
    }

    /** Non-secret display metadata for a user-named BYO API key stored in OS Keychain. */
    public record ApiKeySummary(
            String id,
            String providerId,
            String label,
            String keyHint,
            String secretRef,
            boolean isDefault,
            Instant createdAt,
            Instant updatedAt) {}
}
