package com.desktopautomation.orchestrator.platform.nativeclient;

/** Structured capability failure details returned by Rust. */
public record CapabilityError(
        CapabilityErrorCode code, String message, boolean retryable, String recoveryHint) {}
