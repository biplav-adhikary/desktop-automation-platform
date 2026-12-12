package com.desktopautomation.orchestrator.llm.persistence;

import java.time.Instant;

/** Persisted non-secret metadata for a configured AI model provider. */
public record ModelProviderConfigRecord(
        String id,
        String profileId,
        String providerId,
        String modelId,
        String baseUrl,
        String secretRef,
        boolean active,
        Instant privacyAcknowledgedAt,
        Instant createdAt,
        Instant updatedAt) {}
