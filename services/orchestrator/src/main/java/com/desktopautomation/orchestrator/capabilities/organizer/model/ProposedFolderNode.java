package com.desktopautomation.orchestrator.capabilities.organizer.model;

import java.util.List;

/** Aggregated destination folder node shown in the reusable preview tree. */
public record ProposedFolderNode(
        String category,
        String folderPath,
        int fileCount,
        long totalBytes,
        List<String> opIds,
        String description) {

    public ProposedFolderNode {
        opIds = opIds == null ? List.of() : List.copyOf(opIds);
        description = description == null || description.isBlank() ? null : description.trim();
    }

    /** Backward-compatible constructor for deterministic Milestone 4 planners. */
    public ProposedFolderNode(
            String category,
            String folderPath,
            int fileCount,
            long totalBytes,
            List<String> opIds) {
        this(category, folderPath, fileCount, totalBytes, opIds, null);
    }
}
