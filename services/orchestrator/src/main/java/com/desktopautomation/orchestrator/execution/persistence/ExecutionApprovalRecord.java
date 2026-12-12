package com.desktopautomation.orchestrator.execution.persistence;

import com.desktopautomation.orchestrator.execution.domain.ApprovalStatus;
import java.time.Instant;
import java.util.Map;

/** Persistent approval gate record in {@code execution_approvals}. */
public record ExecutionApprovalRecord(
        String id,
        String profileId,
        String executionId,
        String stepId,
        ApprovalStatus status,
        String prompt,
        Map<String, Object> impact,
        String decisionNote,
        Instant createdAt,
        Instant decidedAt) {}
