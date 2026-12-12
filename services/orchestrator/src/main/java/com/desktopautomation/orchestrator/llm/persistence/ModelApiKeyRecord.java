package com.desktopautomation.orchestrator.llm.persistence;

import java.time.Instant;

/** Non-secret SQLite row describing a user-named BYO API key stored in the OS Keychain. */
public record ModelApiKeyRecord(
        String id,
        String profileId,
        String providerId,
        String label,
        String secretRef,
        String keyHint,
        boolean isDefault,
        Instant createdAt,
        Instant updatedAt) {}
