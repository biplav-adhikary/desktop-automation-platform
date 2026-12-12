package com.desktopautomation.orchestrator.platform.nativeclient;

/** Standardized failure codes returned across the Java-to-Rust IPC boundary. */
public enum CapabilityErrorCode {
    UNAUTHORIZED,
    PERMISSION_DENIED,
    CONTROL_LOCK_REQUIRED,
    CONTROL_LOCK_CONTENDED,
    CONTROL_LOCK_INTERRUPTED,
    TARGET_APP_NOT_RUNNING,
    WINDOW_NOT_FOUND,
    ELEMENT_NOT_FOUND,
    AMBIGUOUS_SELECTOR,
    ACTION_NOT_SUPPORTED,
    UNSAFE_TARGET_REJECTED,
    TIMEOUT,
    INVALID_REQUEST,
    INTERNAL_ERROR
}
