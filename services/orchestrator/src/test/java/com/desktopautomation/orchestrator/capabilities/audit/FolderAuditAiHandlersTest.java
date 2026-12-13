package com.desktopautomation.orchestrator.capabilities.audit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.desktopautomation.orchestrator.capabilities.aiorganizer.SensitiveContentRedactor;
import com.desktopautomation.orchestrator.capabilities.audit.model.FolderAuditReport.AiAuditBrief;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class FolderAuditAiHandlersTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final FolderAuditPrepareAiHandler prepareHandler =
            new FolderAuditPrepareAiHandler(new SensitiveContentRedactor());
    private final FolderAuditVerifyAiHandler verifyHandler =
            new FolderAuditVerifyAiHandler(objectMapper);

    @Test
    void redactsCredentialsSensitiveFilesAndCodeBeforeSendingToAi() {
        Map<String, Object> fakeReport =
                Map.of(
                        "summary",
                        Map.of(
                                "regularFiles", 3,
                                "subfolders", 0,
                                "totalBytes", 20_000,
                                "reclaimableBytes", 0,
                                "duplicateFilesCount", 0,
                                "staleFilesCount", 0),
                        "health",
                        Map.of("score", 72, "grade", "NEEDS_CLEANUP"),
                        "categoryBreakdown",
                        List.of(),
                        "findings",
                        List.of(),
                        "versionSprawlGroups",
                        List.of(),
                        "files",
                        List.of(
                                Map.of(
                                        "path", "/tmp/w/.env",
                                        "name", ".env",
                                        "category", "Other",
                                        "sizeBytes", 500,
                                        "ageDays", 3),
                                Map.of(
                                        "path", "/tmp/w/My_Medical_Report.txt",
                                        "name", "My_Medical_Report.txt",
                                        "category", "Private",
                                        "sizeBytes", 1500,
                                        "ageDays", 5),
                                Map.of(
                                        "path", "/tmp/w/Q4_Roadmap.md",
                                        "name", "Q4_Roadmap.md",
                                        "category", "Work",
                                        "sizeBytes", 4000,
                                        "ageDays", 2)));

        List<Map<String, Object>> inspectItems =
                List.of(
                        Map.of(
                                "path",
                                "/tmp/w/.env",
                                "textSnippet",
                                "STRIPE_KEY=sk-live9999999999999999999999"),
                        Map.of(
                                "path",
                                "/tmp/w/My_Medical_Report.txt",
                                "textSnippet",
                                "Patient blood work diagnosis confidential"),
                        Map.of(
                                "path",
                                "/tmp/w/Q4_Roadmap.md",
                                "textSnippet",
                                "Contact alice@example.com for Q4 launch milestones."));

        Map<String, Object> prepared =
                prepareHandler.execute(
                        null,
                        Map.of(
                                "report", fakeReport,
                                "inspectItems", inspectItems,
                                "privateKeywords", "medical"));

        String digest = String.valueOf(prepared.get("digestText"));
        assertTrue(digest.startsWith("<untrusted_workspace_metadata>"));
        assertTrue(digest.endsWith("</untrusted_workspace_metadata>"));
        // Secrets and sensitive medical snippets must never leak into the prompt digest.
        assertFalse(digest.contains("sk-live999999"));
        assertFalse(digest.contains("blood work diagnosis"));
        assertFalse(digest.contains("My_Medical_Report.txt"));
        // Inline email in ordinary document is scrubbed.
        assertFalse(digest.contains("alice@example.com"));
        assertTrue(digest.contains("[EMAIL_REDACTED]"));
        assertEquals(2, ((Number) prepared.get("redactedFilesCount")).intValue());
    }

    @Test
    void verifiesFileIdCitationsAndStripsHallucinatedIds() {
        Map<String, Object> prepared =
                Map.of(
                        "redactedFilesCount",
                        1,
                        "fileIndex",
                        Map.of(
                                "F1",
                                Map.of(
                                        "fileId", "F1",
                                        "path", "/tmp/w/Proposal_v2_final.docx",
                                        "name", "Proposal_v2_final.docx"),
                                "F2",
                                Map.of(
                                        "fileId", "F2",
                                        "path", "/tmp/w/Proposal_v1.docx",
                                        "name", "Proposal_v1.docx")));

        Map<String, Object> llmResult =
                Map.of(
                        "providerId",
                        "gemini",
                        "modelId",
                        "gemini-2.5-flash",
                        "locality",
                        "CLOUD",
                        "structured",
                        Map.of(
                                "executiveSummary",
                                "Workspace holds client proposals and drafts.",
                                "workspaceThemes",
                                List.of("Client Proposals"),
                                "cleanupRecommendations",
                                List.of("Archive Proposal_v1.docx"),
                                "suggestedFolderStrategy",
                                "Group by client project.",
                                "versionSprawlAdvice",
                                List.of(
                                        Map.of(
                                                "groupLabel",
                                                "Client Proposal",
                                                "recommendedKeepFileId",
                                                "F1",
                                                "reviewFileIds",
                                                List.of("F2", "F999"),
                                                "rationale",
                                                "F1 is the final signed draft."),
                                        Map.of(
                                                "groupLabel",
                                                "Hallucinated Group",
                                                "recommendedKeepFileId",
                                                "F888",
                                                "reviewFileIds",
                                                List.of("F777"),
                                                "rationale",
                                                "Does not exist."))));

        Map<String, Object> rawVerified =
                verifyHandler.execute(null, Map.of("prepared", prepared, "llmResult", llmResult));
        AiAuditBrief brief = objectMapper.convertValue(rawVerified, AiAuditBrief.class);

        assertTrue(brief.generated());
        assertEquals("gemini", brief.providerId());
        assertEquals(1, brief.versionSprawlAdvice().size());
        assertEquals(
                "/tmp/w/Proposal_v2_final.docx",
                brief.versionSprawlAdvice().getFirst().recommendedKeepPath());
        assertEquals(
                List.of("/tmp/w/Proposal_v1.docx"),
                brief.versionSprawlAdvice().getFirst().reviewPaths());
        // F999 and F888 were dropped as invalid citations.
        assertEquals(2, brief.droppedInvalidCitations());
        assertEquals(1, brief.redactedFilesCount());
    }
}
