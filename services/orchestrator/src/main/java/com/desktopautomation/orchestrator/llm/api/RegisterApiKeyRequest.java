package com.desktopautomation.orchestrator.llm.api;

/**
 * Non-secret request body to register metadata for an API key that the Rust native layer has
 * already written to the OS Keychain.
 */
public record RegisterApiKeyRequest(
        String id,
        String providerId,
        String label,
        String secretRef,
        String keyHint,
        boolean makeDefault) {}
