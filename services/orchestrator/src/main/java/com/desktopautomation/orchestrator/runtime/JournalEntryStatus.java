package com.desktopautomation.orchestrator.runtime;

/** Status of a material-action entry in {@code action_journal}. */
public enum JournalEntryStatus {
    PLANNED,
    RECORDED,
    COMPENSATED,
    COMPENSATION_FAILED
}
