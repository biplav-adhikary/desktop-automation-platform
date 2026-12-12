package com.desktopautomation.orchestrator.platform.web;

/** Raised when a lifecycle transition or decision conflicts with current execution state. */
public class ConflictException extends RuntimeException {
    public ConflictException(String message) {
        super(message);
    }
}
