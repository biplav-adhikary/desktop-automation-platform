package com.desktopautomation.orchestrator.platform.profile;

import java.time.Instant;

/** Local user profile tenant record. */
public record Profile(
        String id, String displayName, boolean isDefault, Instant createdAt, Instant updatedAt) {}
