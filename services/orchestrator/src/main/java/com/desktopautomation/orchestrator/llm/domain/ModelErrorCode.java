package com.desktopautomation.orchestrator.llm.domain;

/** Normalized error codes returned by {@link ModelGateway} regardless of provider SDK. */
public enum ModelErrorCode {
    MODEL_NOT_CONFIGURED,
    PRIVACY_CONSENT_REQUIRED,
    MODEL_AUTH_FAILED,
    MODEL_RATE_LIMITED,
    MODEL_UNAVAILABLE,
    MODEL_INVALID_OUTPUT
}
