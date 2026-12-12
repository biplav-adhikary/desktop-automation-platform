package com.desktopautomation.orchestrator.capabilities.organizer.model;

import java.util.List;

/** Single proposed file operation inside a reusable {@link OrganizationPlan}. */
public record PlannedFileOperation(
        String opId,
        String sourcePath,
        String fileName,
        String proposedDestinationPath,
        String assignedCategory,
        OrganizationAction action,
        ConfidenceLevel confidence,
        List<FileTag> tags,
        String duplicateOf,
        long sizeBytes,
        String reason,
        String targetFileName,
        boolean redactedForAi) {

    public PlannedFileOperation {
        tags = tags == null ? List.of() : List.copyOf(tags);
        targetFileName =
                targetFileName == null || targetFileName.isBlank() ? null : targetFileName.trim();
    }

    /** Backward-compatible constructor for deterministic Milestone 4 planners. */
    public PlannedFileOperation(
            String opId,
            String sourcePath,
            String fileName,
            String proposedDestinationPath,
            String assignedCategory,
            OrganizationAction action,
            ConfidenceLevel confidence,
            List<FileTag> tags,
            String duplicateOf,
            long sizeBytes,
            String reason) {
        this(
                opId,
                sourcePath,
                fileName,
                proposedDestinationPath,
                assignedCategory,
                action,
                confidence,
                tags,
                duplicateOf,
                sizeBytes,
                reason,
                null,
                false);
    }

    /** Returns the effective destination filename (AI/user renamed name or original filename). */
    public String effectiveFileName() {
        return targetFileName != null && !targetFileName.isBlank() ? targetFileName : fileName;
    }
}
