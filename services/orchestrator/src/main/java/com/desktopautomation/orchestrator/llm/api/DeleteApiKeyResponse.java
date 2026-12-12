package com.desktopautomation.orchestrator.llm.api;

/**
 * Response returned when deleting a named API key so the Rust host can remove the matching OS
 * Keychain item and lock its session cache while returning the refreshed config to the UI.
 */
public record DeleteApiKeyResponse(
        String deletedKeyId, String deletedSecretRef, ModelConfigResponse config) {}
