package com.desktopautomation.orchestrator.platform.web;

/** Raised when a requested profile, workflow, execution, or approval does not exist in scope. */
public class ResourceNotFoundException extends RuntimeException {
    public ResourceNotFoundException(String message) {
        super(message);
    }
}
