package com.desktopautomation.orchestrator.capabilities.organizer.model;

import java.util.List;

/** Aggregated destination folder node shown in the reusable preview tree. */
public record ProposedFolderNode(
        String category, String folderPath, int fileCount, long totalBytes, List<String> opIds) {

    public ProposedFolderNode {
        opIds = opIds == null ? List.of() : List.copyOf(opIds);
    }
}
