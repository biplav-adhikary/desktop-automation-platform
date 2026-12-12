package com.desktopautomation.orchestrator.llm.api;

import com.desktopautomation.orchestrator.llm.domain.ModelLocality;
import java.time.Instant;
import java.util.List;

/** Non-secret configuration response returned to UI/clients. */
public record ModelConfigResponse(
        ConfiguredProviderSummary active, List<ConfiguredProviderSummary> configuredProviders) {

    public ModelConfigResponse {
        configuredProviders =
                configuredProviders == null ? List.of() : List.copyOf(configuredProviders);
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
            Instant updatedAt) {}
}
