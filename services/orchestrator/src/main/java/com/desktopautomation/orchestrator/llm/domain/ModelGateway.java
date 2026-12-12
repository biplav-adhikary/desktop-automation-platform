package com.desktopautomation.orchestrator.llm.domain;

/**
 * Framework-independent LLM gateway contract used by the workflow runtime.
 *
 * <p>Core orchestration code depends strictly on this interface rather than LangChain4j or
 * vendor-specific SDK classes.
 */
public interface ModelGateway {

    /**
     * Generates a validated structured JSON response using the active configured provider for the
     * given local profile.
     */
    ModelResponse generateStructured(String profileId, ModelRequest request);

    /** Tests live connectivity for a specific provider/model configuration. */
    ModelConnectionTestResult testConnection(
            String profileId, String providerId, String modelId, String baseUrl);
}
