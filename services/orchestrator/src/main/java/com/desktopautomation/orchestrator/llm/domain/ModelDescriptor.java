package com.desktopautomation.orchestrator.llm.domain;

import java.util.Set;

/** Static capability metadata for a curated model entry. */
public record ModelDescriptor(
        String providerId,
        String modelId,
        String displayName,
        Set<ModelCapability> capabilities,
        int contextWindowTokens,
        ModelLocality locality,
        ModelTier tier,
        String costHint,
        String privacyNote) {

    public ModelDescriptor {
        capabilities = capabilities == null ? Set.of() : Set.copyOf(capabilities);
    }
}
