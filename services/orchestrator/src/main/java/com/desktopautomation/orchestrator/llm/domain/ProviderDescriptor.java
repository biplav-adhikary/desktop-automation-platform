package com.desktopautomation.orchestrator.llm.domain;

import java.util.List;

/** Describes a supported AI model provider and its curated models. */
public record ProviderDescriptor(
        String providerId,
        String displayName,
        String description,
        ModelLocality locality,
        boolean requiresApiKey,
        String defaultBaseUrl,
        String privacyDisclosure,
        List<ModelDescriptor> models) {

    public ProviderDescriptor {
        models = models == null ? List.of() : List.copyOf(models);
    }
}
