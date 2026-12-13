package com.desktopautomation.orchestrator.capabilities.audit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.desktopautomation.orchestrator.capabilities.aiorganizer.SensitiveContentRedactor;
import com.desktopautomation.orchestrator.capabilities.audit.model.FolderAuditReport;
import com.desktopautomation.orchestrator.capabilities.organizer.DeterministicFileTagger;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class FolderAuditAnalyzeHandlerTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-13T12:00:00Z");
    private static final long DAY_MS = 86_400_000L;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final FolderAuditAnalyzeHandler handler =
            new FolderAuditAnalyzeHandler(
                    new DeterministicFileTagger(),
                    new SensitiveContentRedactor(),
                    objectMapper,
                    Clock.fixed(FIXED_NOW, ZoneOffset.UTC));

    @Test
    void computesHealthScoreDuplicatesHotspotsRollupsHygieneAndVersionSprawl() {
        long nowMs = FIXED_NOW.toEpochMilli();
        String root = "/Users/demo/Downloads";

        List<Map<String, Object>> entries =
                List.of(
                        // Subfolders
                        dir(root + "/Client_A", "Client_A", "Client_A"),
                        dir(root + "/Empty_Folder", "Empty_Folder", "Empty_Folder"),
                        // Exact duplicates (10 MB each -> 10 MB wasted)
                        file(
                                root + "/Client_A/Acme_Contract.pdf",
                                "Client_A/Acme_Contract.pdf",
                                "Acme_Contract.pdf",
                                "pdf",
                                10_000_000L,
                                nowMs - 10 * DAY_MS,
                                false),
                        file(
                                root + "/Acme_Contract (1).pdf",
                                "Acme_Contract (1).pdf",
                                "Acme_Contract (1).pdf",
                                "pdf",
                                10_000_000L,
                                nowMs - 5 * DAY_MS,
                                false),
                        // Legacy installer (20 MB, 120 days old -> stale + reclaimable)
                        file(
                                root + "/ZoomInstaller.dmg",
                                "ZoomInstaller.dmg",
                                "ZoomInstaller.dmg",
                                "dmg",
                                20_000_000L,
                                nowMs - 120 * DAY_MS,
                                false),
                        // Extension mismatch disguised PDF
                        file(
                                root + "/Client_A/disguised.txt",
                                "Client_A/disguised.txt",
                                "disguised.txt",
                                "txt",
                                50_000L,
                                nowMs - 45 * DAY_MS,
                                false),
                        // Exposed credentials (.env)
                        file(
                                root + "/prod.env",
                                "prod.env",
                                "prod.env",
                                "env",
                                1_200L,
                                nowMs - 20 * DAY_MS,
                                false),
                        // Sensitive personal document (passport + > 1 year old)
                        file(
                                root + "/My_Passport_Scan.pdf",
                                "My_Passport_Scan.pdf",
                                "My_Passport_Scan.pdf",
                                "pdf",
                                500_000L,
                                nowMs - 400 * DAY_MS,
                                false),
                        // Partial download
                        file(
                                root + "/movie.mp4.crdownload",
                                "movie.mp4.crdownload",
                                "movie.mp4.crdownload",
                                "crdownload",
                                2_000_000L,
                                nowMs - 2 * DAY_MS,
                                true),
                        // Zero-byte placeholder
                        file(
                                root + "/empty_export.csv",
                                "empty_export.csv",
                                "empty_export.csv",
                                "csv",
                                0L,
                                nowMs - 150 * DAY_MS,
                                false),
                        // Version sprawl cluster
                        file(
                                root + "/Client_A/Offer_Letter_v1.docx",
                                "Client_A/Offer_Letter_v1.docx",
                                "Offer_Letter_v1.docx",
                                "docx",
                                40_000L,
                                nowMs - 18 * DAY_MS,
                                false),
                        file(
                                root + "/Client_A/Offer_Letter_v2_final.docx",
                                "Client_A/Offer_Letter_v2_final.docx",
                                "Offer_Letter_v2_final.docx",
                                "docx",
                                44_000L,
                                nowMs - 3 * DAY_MS,
                                false));

        List<Map<String, Object>> inspectItems =
                List.of(
                        Map.of(
                                "path",
                                root + "/Client_A/disguised.txt",
                                "detectedMime",
                                "application/pdf",
                                "detectedCategory",
                                "DOCUMENT",
                                "extensionMismatch",
                                true),
                        Map.of(
                                "path",
                                root + "/prod.env",
                                "textSnippet",
                                "API_KEY=sk-live1234567890abcdefghijklmnop"));

        List<Map<String, Object>> hashes =
                List.of(
                        Map.of(
                                "path",
                                root + "/Client_A/Acme_Contract.pdf",
                                "sha256",
                                "abcdef1234567890abcdef1234567890"),
                        Map.of(
                                "path",
                                root + "/Acme_Contract (1).pdf",
                                "sha256",
                                "abcdef1234567890abcdef1234567890"));

        Map<String, Object> rawResult =
                handler.execute(
                        null,
                        Map.of(
                                "rootDirectory",
                                root,
                                "entries",
                                entries,
                                "inspectItems",
                                inspectItems,
                                "hashes",
                                hashes,
                                "staleThresholdDays",
                                "90",
                                "includeSubfolders",
                                true,
                                "privateKeywords",
                                "medical"));

        FolderAuditReport report = objectMapper.convertValue(rawResult, FolderAuditReport.class);

        assertNotNull(report.reportId());
        assertEquals(root, report.rootDirectory());
        assertEquals(10, report.summary().regularFiles());
        assertEquals(2, report.summary().subfolders());

        // Duplicates: Acme_Contract.pdf kept as canonical; Acme_Contract (1).pdf flagged as dup
        assertEquals(1, report.duplicateClusters().size());
        assertEquals("Acme_Contract.pdf", report.duplicateClusters().getFirst().canonicalName());
        assertEquals(
                List.of(root + "/Acme_Contract (1).pdf"),
                report.duplicateClusters().getFirst().duplicatePaths());
        assertEquals(10_000_000L, report.summary().duplicateWastedBytes());

        // Reclaimable = 10 MB dup + 20 MB installer + 2 MB partial download = 32 MB
        assertEquals(32_000_000L, report.summary().reclaimableBytes());

        // Subfolder rollup: Client_A should be rolled up cleanly
        assertEquals(1, report.subfolderRollup().size());
        assertEquals("Client_A", report.subfolderRollup().getFirst().relativePath());
        assertEquals(4, report.subfolderRollup().getFirst().fileCount());

        // Largest file is ZoomInstaller.dmg
        assertEquals("ZoomInstaller.dmg", report.largestFiles().getFirst().name());

        // Age buckets: 3 files >= 90 days (120d, 400d, 150d)
        assertEquals(3, report.summary().staleFilesCount());
        assertEquals(4, report.ageDistribution().size());

        // Hygiene & privacy findings
        List<String> findingCodes =
                report.findings().stream().map(FolderAuditReport.AuditFinding::code).toList();
        assertTrue(findingCodes.contains("EXPOSED_CREDENTIALS"));
        assertTrue(findingCodes.contains("EXTENSION_MISMATCH"));
        assertTrue(findingCodes.contains("EXPOSED_SENSITIVE_FILES"));
        assertTrue(findingCodes.contains("EXACT_DUPLICATES"));
        assertTrue(findingCodes.contains("LEGACY_INSTALLERS"));
        assertTrue(findingCodes.contains("ABANDONED_DOWNLOADS"));
        assertTrue(findingCodes.contains("ZERO_BYTE_FILES"));
        assertTrue(findingCodes.contains("EMPTY_SUBFOLDERS"));
        assertTrue(findingCodes.contains("VERSION_SPRAWL"));
        assertEquals(3, report.summary().highSeverityAlertsCount());

        // Version sprawl detected for Offer_Letter
        assertEquals(1, report.versionSprawlGroups().size());
        assertEquals("offer letter", report.versionSprawlGroups().getFirst().baseStem());
        assertEquals(2, report.versionSprawlGroups().getFirst().files().size());

        // Health score heavily penalized (< 60 -> CLUTTERED or HIGH_WASTE)
        assertTrue(
                report.health().score() < 60,
                "Expected score < 60, got " + report.health().score());
        assertFalse(report.health().deductions().isEmpty());

        // Recommendations include workspace-organizer handoff prefilled with rootDirectory
        assertTrue(
                report.recommendations().stream()
                        .anyMatch(r ->
                                "workspace-organizer".equals(r.targetWorkflowId())
                                        && root.equals(r.prefillInputs().get("targetDirectory"))));
    }

    @Test
    void returnsPerfectHealthScoreForCleanEmptyDirectory() {
        Map<String, Object> rawResult =
                handler.execute(
                        null,
                        Map.of(
                                "rootDirectory",
                                "/Users/demo/Clean",
                                "entries",
                                List.of(),
                                "inspectItems",
                                List.of(),
                                "hashes",
                                List.of()));
        FolderAuditReport report = objectMapper.convertValue(rawResult, FolderAuditReport.class);
        assertEquals(100, report.health().score());
        assertEquals("HEALTHY", report.health().grade());
        assertEquals(0, report.summary().regularFiles());
        assertTrue(report.findings().isEmpty());
    }

    private static Map<String, Object> dir(String path, String relativePath, String name) {
        return Map.of(
                "path", path,
                "relativePath", relativePath,
                "name", name,
                "isDir", true,
                "sizeBytes", 0L);
    }

    private static Map<String, Object> file(
            String path,
            String relativePath,
            String name,
            String ext,
            long sizeBytes,
            long modifiedEpochMs,
            boolean partial) {
        return Map.of(
                "path", path,
                "relativePath", relativePath,
                "name", name,
                "extension", ext,
                "isDir", false,
                "sizeBytes", sizeBytes,
                "modifiedEpochMs", modifiedEpochMs,
                "isPartialDownload", partial);
    }
}
