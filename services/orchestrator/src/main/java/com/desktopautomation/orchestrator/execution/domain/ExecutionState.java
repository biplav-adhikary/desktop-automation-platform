package com.desktopautomation.orchestrator.execution.domain;

/** Durable 10-state execution lifecycle defined in {@code high-level-architecture.md} §11. */
public enum ExecutionState {
    QUEUED,
    VALIDATING,
    AWAITING_PERMISSION,
    RUNNING,
    AWAITING_APPROVAL,
    PAUSED,
    COMPENSATING,
    SUCCEEDED,
    FAILED,
    CANCELLED;

    public boolean isTerminal() {
        return this == SUCCEEDED || this == FAILED || this == CANCELLED;
    }
}
