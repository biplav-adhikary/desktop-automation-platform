package com.desktopautomation.orchestrator.execution.domain;

/** Status of a material-action entry in {@code action_journal}. */
public enum JournalEntryStatus {
    PLANNED,
    RECORDED,
    COMPENSATED,
    COMPENSATION_FAILED
}
