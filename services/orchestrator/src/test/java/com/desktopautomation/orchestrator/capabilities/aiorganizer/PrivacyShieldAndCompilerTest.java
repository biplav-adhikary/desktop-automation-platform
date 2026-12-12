package com.desktopautomation.orchestrator.capabilities.aiorganizer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.desktopautomation.orchestrator.capabilities.aiorganizer.model.RedactionResult;
import com.desktopautomation.orchestrator.capabilities.organizer.OrganizationPathSafety;
import com.desktopautomation.orchestrator.capabilities.organizer.model.OrganizationAction;
import com.desktopautomation.orchestrator.capabilities.organizer.model.PlannedFileOperation;
import com.desktopautomation.orchestrator.engine.domain.CapabilityPolicyValidator;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class PrivacyShieldAndCompilerTest {

    private final SensitiveContentRedactor redactor = new SensitiveContentRedactor();
    private final AiOrganizationPlanCompiler compiler = new AiOrganizationPlanCompiler();

    @Test
    void ignorePatternMatcherHandlesGlobsAndKeywords() {
        IgnorePatternMatcher matcher =
                IgnorePatternMatcher.parse("*.env, *.key, draft_*, node_modules, secret");

        assertEquals("*.env", matcher.match("prod.env", "sub/prod.env").orElseThrow());
        assertEquals("*.key", matcher.match("server.key", "server.key").orElseThrow());
        assertEquals(
                "draft_*", matcher.match("Draft_Budget.xlsx", "Draft_Budget.xlsx").orElseThrow());
        assertEquals(
                "node_modules",
                matcher.match("index.js", "app/node_modules/pkg/index.js").orElseThrow());
        assertEquals(
                "secret",
                matcher.match("my_secret_notes.txt", "my_secret_notes.txt").orElseThrow());
        assertTrue(matcher.match("invoice_2025.pdf", "finance/invoice_2025.pdf").isEmpty());
    }

    @Test
    void redactorWithholdsCodeAndSensitiveKeysAndScrubsInlineTokens() {
        // 1. Source code file -> withheld completely with safe surrogate
        RedactionResult javaRes =
                redactor.redact(
                        1,
                        "AuthController.java",
                        "text/plain",
                        "package com.acme; public class AuthController { String secret = \"x\"; }");
        assertTrue(javaRes.redacted());
        assertEquals("SOURCE_CODE", javaRes.category());
        assertTrue(javaRes.surrogateFileName().startsWith("source_code_java_1"));
        assertFalse(javaRes.safeExcerptForAi().contains("AuthController"));
        assertFalse(javaRes.safeExcerptForAi().contains("package com.acme"));

        // 2. Credential / API key file -> withheld completely
        RedactionResult keyRes =
                redactor.redact(
                        2,
                        "prod_credentials.txt",
                        "text/plain",
                        "AWS_ACCESS_KEY_ID=AKIA1234567890ABCDEF\nOPENAI_KEY=sk-proj-1234567890abcdefghij");
        assertTrue(keyRes.redacted());
        assertEquals("SENSITIVE_SECRET", keyRes.category());
        assertFalse(keyRes.surrogateFileName().contains("prod_credentials"));
        assertFalse(keyRes.safeExcerptForAi().contains("AKIA1234567890ABCDEF"));
        assertFalse(keyRes.safeExcerptForAi().contains("sk-proj-"));

        // 3. Passport / government ID filename -> anonymized
        RedactionResult idRes =
                redactor.redact(
                        3, "biplav_passport_scan.pdf", "application/pdf", "Passport A1234567");
        assertTrue(idRes.redacted());
        assertEquals("SENSITIVE_ID", idRes.category());
        assertFalse(idRes.surrogateFileName().contains("biplav"));
        assertFalse(idRes.safeExcerptForAi().contains("A1234567"));

        // 4. Ordinary invoice with inline email & SSN -> scrubbed inline, topic kept
        RedactionResult invoiceRes =
                redactor.redact(
                        4,
                        "acme_invoice_2025.pdf",
                        "application/pdf",
                        "Acme Cloud Invoice #1042 for alice@example.com SSN 123-45-6789 total $420");
        assertFalse(invoiceRes.redacted());
        assertEquals("acme_invoice_2025.pdf", invoiceRes.surrogateFileName());
        assertTrue(invoiceRes.safeExcerptForAi().contains("Acme Cloud Invoice"));
        assertTrue(invoiceRes.safeExcerptForAi().contains("[EMAIL_REDACTED]"));
        assertTrue(invoiceRes.safeExcerptForAi().contains("[SSN_REDACTED]"));
        assertFalse(invoiceRes.safeExcerptForAi().contains("alice@example.com"));
        assertFalse(invoiceRes.safeExcerptForAi().contains("123-45-6789"));
    }

    @Test
    void pathSafetyEnforcesNestedBoundsAndExtensionPreservingRenames() {
        assertEquals(
                "Finance/2025 Taxes",
                OrganizationPathSafety.sanitizeRelativeFolderPath("/Finance/2025 Taxes/", 2));
        assertEquals(
                "Finance/2025 Taxes",
                OrganizationPathSafety.sanitizeRelativeFolderPath(
                        "Finance/2025 Taxes/Q4/Extra", 2));
        assertThrows(
                CapabilityPolicyValidator.PolicyViolationException.class,
                () -> OrganizationPathSafety.sanitizeRelativeFolderPath("../etc/passwd", 3));
        assertThrows(
                CapabilityPolicyValidator.PolicyViolationException.class,
                () -> OrganizationPathSafety.sanitizeRelativeFolderPath("Finance/.hidden", 3));

        // Strictly preserves original extension even if LLM suggests an executable extension
        assertEquals(
                "Acme Invoice 2025.pdf",
                OrganizationPathSafety.sanitizeTargetFileName(
                        "Acme Invoice 2025.sh", "scan_001.pdf"));
        assertEquals(
                "Tax Receipt.pdf",
                OrganizationPathSafety.sanitizeTargetFileName("Tax Receipt", "IMG_001.pdf"));
    }

    @Test
    void compilerMapsBackSurrogatesSuppressesRedactedRenamesAndNumbersCollisionsWithSpaces() {
        Path root = Path.of("/tmp/ai-organizer-unit");

        Map<String, Map<String, Object>> fileIndex = new LinkedHashMap<>();
        fileIndex.put(
                "F1",
                Map.of(
                        "fileId", "F1",
                        "path", root.resolve("scan_a.pdf").toString(),
                        "fileName", "scan_a.pdf",
                        "sizeBytes", 1024L,
                        "baselineCategory", "Finance",
                        "baselineConfidence", "HIGH",
                        "baselineReason", "invoice",
                        "tags", List.of(),
                        "redacted", false));
        fileIndex.put(
                "F2",
                Map.of(
                        "fileId", "F2",
                        "path", root.resolve("scan_b.pdf").toString(),
                        "fileName", "scan_b.pdf",
                        "sizeBytes", 2048L,
                        "baselineCategory", "Finance",
                        "baselineConfidence", "HIGH",
                        "baselineReason", "invoice",
                        "tags", List.of(),
                        "redacted", false));
        fileIndex.put(
                "F3",
                Map.of(
                        "fileId", "F3",
                        "path", root.resolve("AuthService.java").toString(),
                        "fileName", "AuthService.java",
                        "sizeBytes", 512L,
                        "baselineCategory", "Code & Data",
                        "baselineConfidence", "HIGH",
                        "baselineReason", "code",
                        "tags", List.of(),
                        "redacted", true));

        // LLM tries to rename both F1 and F2 to "Tax Receipt.pdf", tries to rename redacted F3,
        // and includes a hallucinated F999 ID.
        Map<String, Object> llmOutput =
                Map.of(
                        "assistantMessage",
                        "Grouped taxes under Finance/2025 Taxes and code under Development/Java.",
                        "folders",
                        List.of(
                                Map.of("path", "Finance/2025 Taxes", "description", "Tax receipts"),
                                Map.of("path", "Development/Java", "description", "Java source")),
                        "assignments",
                        List.of(
                                Map.of(
                                        "fileId",
                                        "F1",
                                        "folderPath",
                                        "Finance/2025 Taxes",
                                        "suggestedFileName",
                                        "Tax Receipt.pdf",
                                        "confidence",
                                        "HIGH",
                                        "reason",
                                        "Tax receipt"),
                                Map.of(
                                        "fileId",
                                        "F2",
                                        "folderPath",
                                        "Finance/2025 Taxes",
                                        "suggestedFileName",
                                        "Tax Receipt.pdf",
                                        "confidence",
                                        "HIGH",
                                        "reason",
                                        "Second tax receipt"),
                                Map.of(
                                        "fileId",
                                        "F3",
                                        "folderPath",
                                        "Development/Java",
                                        "suggestedFileName",
                                        "source_code_java_3.java",
                                        "confidence",
                                        "HIGH",
                                        "reason",
                                        "Java code"),
                                Map.of(
                                        "fileId",
                                        "F999",
                                        "folderPath",
                                        "Hallucinated",
                                        "confidence",
                                        "HIGH")));

        AiOrganizationPlanCompiler.CompilationResult compiled =
                compiler.compile(
                        root.toString(),
                        fileIndex,
                        List.of(
                                root.resolve("scan_a.pdf").toString(),
                                root.resolve("scan_b.pdf").toString(),
                                root.resolve("AuthService.java").toString()),
                        List.of(
                                Map.of(
                                        "path",
                                        root.resolve("local.env").toString(),
                                        "fileName",
                                        "local.env",
                                        "matchedPattern",
                                        "*.env",
                                        "reasonCode",
                                        "IGNORED_BY_PATTERN")),
                        List.of(),
                        Map.of("redactedForAiCount", 1),
                        llmOutput,
                        2,
                        true,
                        true,
                        null);

        assertEquals(3, compiled.plan().operations().size());

        PlannedFileOperation op1 = compiled.plan().operations().get(0);
        PlannedFileOperation op2 = compiled.plan().operations().get(1);
        PlannedFileOperation op3 = compiled.plan().operations().get(2);

        // Collision resolved with clean " 2" postfix!
        assertEquals("Tax Receipt.pdf", op1.targetFileName());
        assertEquals("Tax Receipt 2.pdf", op2.targetFileName());
        assertEquals(
                root.resolve("Finance/2025 Taxes/Tax Receipt 2.pdf").toString(),
                op2.proposedDestinationPath());

        // Redacted code file mapped back to real AuthService.java and AI rename suppressed!
        assertEquals("AuthService.java", op3.fileName());
        assertNull(op3.targetFileName());
        assertTrue(op3.redactedForAi());
        assertEquals(
                root.resolve("Development/Java/AuthService.java").toString(),
                op3.proposedDestinationPath());
        assertEquals(OrganizationAction.MOVE, op3.action());

        // Ignored file surfaced in skipped + hallucinated ID warning recorded
        assertEquals(1, compiled.plan().skipped().size());
        assertEquals("IGNORED_BY_PATTERN", compiled.plan().skipped().getFirst().get("reasonCode"));
        assertTrue(
                compiled.plan().warnings().stream()
                        .anyMatch(w -> "HALLUCINATED_IDS_IGNORED".equals(w.get("code"))));
    }
}
