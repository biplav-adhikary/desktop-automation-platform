package com.desktopautomation.orchestrator.execution.persistence;

import com.desktopautomation.orchestrator.execution.domain.JournalEntryStatus;
import com.desktopautomation.orchestrator.platform.nativeclient.EffectClass;
import com.desktopautomation.orchestrator.workflow.model.ReversibilityClass;
import java.time.Instant;
import java.util.Map;

/** Persistent material-action entry in {@code action_journal} supporting audit and undo. */
public record ActionJournalRecord(
        String id,
        String profileId,
        String executionId,
        String stepId,
        String capabilityId,
        EffectClass effectClass,
        ReversibilityClass reversibility,
        Map<String, Object> requestSummary,
        Map<String, Object> evidence,
        Map<String, Object> compensation,
        JournalEntryStatus status,
        Instant createdAt) {}
