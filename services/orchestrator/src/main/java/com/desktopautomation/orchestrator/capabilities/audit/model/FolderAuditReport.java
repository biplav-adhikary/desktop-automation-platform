package com.desktopautomation.orchestrator.capabilities.audit.model;

import java.util.List;
import java.util.Map;

/**
 * Strongly-typed, GraalVM AOT-safe contract for the deterministic Folder & Workspace Audit report
 * (Spec 0006) and optional verified AI Executive Brief.
 */
public record FolderAuditReport(
        String reportId,
        String rootDirectory,
        String scannedAt,
        int staleThresholdDays,
        boolean scanTruncated,
        boolean filesTruncated,
        AuditHealth health,
        AuditSummary summary,
        List<CategoryBreakdownItem> categoryBreakdown,
        List<LargestFileItem> largestFiles,
        List<SubfolderRollupItem> subfolderRollup,
        List<AgeBucketItem> ageDistribution,
        List<DuplicateClusterItem> duplicateClusters,
        List<AuditFinding> findings,
        List<VersionSprawlGroup> versionSprawlGroups,
        List<AuditRecommendation> recommendations,
        List<AuditedFileItem> files) {

    public record AuditHealth(
            int score, String grade, String headline, List<HealthDeduction> deductions) {}

    public record HealthDeduction(String code, int points, String summary) {}

    public record AuditSummary(
            int totalEntries,
            int regularFiles,
            int subfolders,
            long totalBytes,
            long reclaimableBytes,
            int duplicateFilesCount,
            long duplicateWastedBytes,
            int staleFilesCount,
            long staleBytes,
            int hygieneAlertsCount,
            int highSeverityAlertsCount,
            int versionSprawlGroupsCount) {}

    public record CategoryBreakdownItem(
            String category, int fileCount, long totalBytes, double percentOfBytes) {}

    public record LargestFileItem(
            String path,
            String relativePath,
            String name,
            String category,
            long sizeBytes,
            double percentOfBytes,
            long ageDays) {}

    public record SubfolderRollupItem(
            String relativePath, int fileCount, long totalBytes, double percentOfBytes) {}

    public record AgeBucketItem(String bucket, String label, int fileCount, long totalBytes) {}

    public record DuplicateClusterItem(
            String sha256Prefix,
            String canonicalPath,
            String canonicalName,
            List<String> duplicatePaths,
            long fileSizeBytes,
            long wastedBytes) {}

    public record AuditFinding(
            String id,
            String severity,
            String code,
            String title,
            String detail,
            List<String> paths) {}

    public record VersionSprawlGroup(String baseStem, List<VersionSprawlFile> files) {}

    public record VersionSprawlFile(
            String path, String relativePath, String name, long sizeBytes, long ageDays) {}

    public record AuditRecommendation(
            String id,
            String priority,
            String title,
            String impactSummary,
            String actionType,
            String targetWorkflowId,
            Map<String, Object> prefillInputs) {}

    public record AuditedFileItem(
            String path,
            String relativePath,
            String name,
            String category,
            long sizeBytes,
            long ageDays,
            boolean isDuplicate,
            boolean hasAlert) {}

    public record AiAuditBrief(
            boolean generated,
            String providerId,
            String modelId,
            String locality,
            String executiveSummary,
            List<String> workspaceThemes,
            List<VersionSprawlAdvice> versionSprawlAdvice,
            List<String> cleanupRecommendations,
            String suggestedFolderStrategy,
            int droppedInvalidCitations,
            int redactedFilesCount) {}

    public record VersionSprawlAdvice(
            String groupLabel,
            String recommendedKeepPath,
            String recommendedKeepName,
            List<String> reviewPaths,
            String rationale) {}
}
