package com.desktopautomation.orchestrator.workflow.model;

/** Declared undo/rollback classification for a workflow or recorded action. */
public enum ReversibilityClass {
    REVERSIBLE,
    COMPENSATABLE,
    IRREVERSIBLE
}
