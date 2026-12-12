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
        String reason) {

    public PlannedFileOperation {
        tags = tags == null ? List.of() : List.copyOf(tags);
    }
}
