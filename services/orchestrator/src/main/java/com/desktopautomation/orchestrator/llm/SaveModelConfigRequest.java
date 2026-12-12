package com.desktopautomation.orchestrator.llm;

/** Non-secret request body to save or activate an AI model provider configuration. */
public record SaveModelConfigRequest(
        String providerId,
        String modelId,
        String baseUrl,
        boolean activate,
        boolean privacyAcknowledged) {}
