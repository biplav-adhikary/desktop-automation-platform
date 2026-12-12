package com.desktopautomation.orchestrator.llm.domain;

/** Structured exception thrown by {@link ModelGateway} with user-actionable recovery hints. */
public class ModelGatewayException extends RuntimeException {

    private final ModelErrorCode errorCode;
    private final boolean retryable;
    private final String recoveryHint;

    public ModelGatewayException(
            ModelErrorCode errorCode, String message, boolean retryable, String recoveryHint) {
        super(message);
        this.errorCode = errorCode;
        this.retryable = retryable;
        this.recoveryHint = recoveryHint;
    }

    public ModelGatewayException(
            ModelErrorCode errorCode,
            String message,
            boolean retryable,
            String recoveryHint,
            Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
        this.retryable = retryable;
        this.recoveryHint = recoveryHint;
    }

    public ModelErrorCode errorCode() {
        return errorCode;
    }

    public boolean retryable() {
        return retryable;
    }

    public String recoveryHint() {
        return recoveryHint;
    }
}
