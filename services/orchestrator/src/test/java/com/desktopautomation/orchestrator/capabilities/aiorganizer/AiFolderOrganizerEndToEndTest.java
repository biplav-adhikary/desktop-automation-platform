package com.desktopautomation.orchestrator.capabilities.aiorganizer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.desktopautomation.orchestrator.execution.api.ApprovalDecisionRequest;
import com.desktopautomation.orchestrator.execution.api.ExecutionResponse;
import com.desktopautomation.orchestrator.execution.api.StartExecutionRequest;
import com.desktopautomation.orchestrator.execution.domain.ApprovalDecision;
import com.desktopautomation.orchestrator.execution.domain.ExecutionState;
import com.desktopautomation.orchestrator.execution.domain.RollbackService;
import com.desktopautomation.orchestrator.execution.domain.WorkflowRuntimeService;
import com.desktopautomation.orchestrator.execution.persistence.ExecutionEventRecord;
import com.desktopautomation.orchestrator.llm.api.SaveModelConfigRequest;
import com.desktopautomation.orchestrator.llm.domain.ModelConfigService;
import com.desktopautomation.orchestrator.llm.domain.ModelGateway;
import com.desktopautomation.orchestrator.llm.domain.ModelLocality;
import com.desktopautomation.orchestrator.llm.domain.ModelRequest;
import com.desktopautomation.orchestrator.llm.domain.ModelResponse;
import com.desktopautomation.orchestrator.platform.nativeclient.InvocationScope;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
class AiFolderOrganizerEndToEndTest {

    private static final String NATIVE_TOKEN = "ai-organizer-e2e-token";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static HttpServer loopbackNativeServer;

    @TempDir static Path tempDir;

    @Autowired private WorkflowRuntimeService runtimeService;
    @Autowired private RollbackService rollbackService;
    @Autowired private ModelConfigService modelConfigService;

    @MockitoBean private ModelGateway modelGateway;

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        int port = loopbackNativeServer.getAddress().getPort();
        registry.add("orchestrator.native.base-url", () -> "http://127.0.0.1:" + port);
        registry.add("orchestrator.native.token", () -> NATIVE_TOKEN);
        registry.add(
                "orchestrator.persistence.db-path",
                () -> tempDir.resolve("ai-organizer-e2e.db").toAbsolutePath().toString());
    }

    @BeforeAll
    static void startNativeServer() throws IOException {
        loopbackNativeServer =
                HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);

        loopbackNativeServer.createContext(
                "/native/v1/capabilities",
                exchange ->
                        sendJson(
                                exchange,
                                200,
                                """
                                {
                                  "capabilities": [
                                    { "id": "native.fs.scan@1", "strategy": "HEADLESS", "requiresControlLock": false, "effectClass": "READ", "description": "scan" },
                                    { "id": "native.fs.inspect@1", "strategy": "HEADLESS", "requiresControlLock": false, "effectClass": "READ", "description": "inspect" },
                                    { "id": "native.fs.hash@1", "strategy": "HEADLESS", "requiresControlLock": false, "effectClass": "READ", "description": "hash" },
                                    { "id": "native.fs.extract_text@1", "strategy": "HEADLESS", "requiresControlLock": false, "effectClass": "READ", "description": "extract" },
                                    { "id": "native.fs.mkdir@1", "strategy": "HEADLESS", "requiresControlLock": false, "effectClass": "WRITE", "description": "mkdir" },
                                    { "id": "native.fs.move@1", "strategy": "HEADLESS", "requiresControlLock": false, "effectClass": "WRITE", "description": "move" },
                                    { "id": "native.fs.rmdir_if_empty@1", "strategy": "HEADLESS", "requiresControlLock": false, "effectClass": "WRITE", "description": "rmdir" }
                                  ]
                                }
                                """));

        loopbackNativeServer.createContext(
                "/native/v1/capabilities/invoke",
                exchange -> {
                    if (!NATIVE_TOKEN.equals(
                            exchange.getRequestHeaders().getFirst("X-Native-Token"))) {
                        exchange.sendResponseHeaders(401, -1);
                        exchange.close();
                        return;
                    }
                    String reqBody =
                            new String(
                                    exchange.getRequestBody().readAllBytes(),
                                    StandardCharsets.UTF_8);
                    JsonNode root = JSON.readTree(reqBody);
                    String capId = root.path("capabilityId").asText();
                    JsonNode args = root.path("arguments");

                    if ("native.fs.move@1".equals(capId)
                            && args.path("sourcePath").asText().contains("locked_during_move")) {
                        Map<String, Object> errEnvelope = new LinkedHashMap<>();
                        errEnvelope.put("requestId", root.path("requestId").asText());
                        errEnvelope.put("status", "ERROR");
                        errEnvelope.put("strategy", "HEADLESS");
                        errEnvelope.put("durationMs", 1L);
                        errEnvelope.put("untrustedData", false);
                        errEnvelope.put(
                                "error",
                                Map.of(
                                        "code",
                                        "INTERNAL_ERROR",
                                        "message",
                                        "The process cannot access the file because it is being"
                                                + " used by another process.",
                                        "retryable",
                                        false));
                        sendJson(exchange, 200, JSON.writeValueAsString(errEnvelope));
                        return;
                    }

                    Map<String, Object> result =
                            switch (capId) {
                                case "native.fs.scan@1" -> handleScan(args);
                                case "native.fs.inspect@1" -> handleInspect(args);
                                case "native.fs.hash@1" -> Map.of("hashes", List.of());
                                case "native.fs.extract_text@1" -> handleExtract(args);
                                case "native.fs.mkdir@1" -> handleMkdir(args);
                                case "native.fs.move@1" -> handleMove(args);
                                case "native.fs.rmdir_if_empty@1" -> handleRmdir(args);
                                default ->
                                        throw new IllegalArgumentException("Unknown cap " + capId);
                            };

                    Map<String, Object> envelope = new LinkedHashMap<>();
                    envelope.put("requestId", root.path("requestId").asText());
                    envelope.put("status", "OK");
                    envelope.put("strategy", "HEADLESS");
                    envelope.put("result", result);
                    Map<String, Object> evidence = new LinkedHashMap<>();
                    evidence.put("capabilityId", capId);
                    if ("native.fs.move@1".equals(capId)) {
                        evidence.put("destinationExists", true);
                    }
                    envelope.put("evidence", evidence);
                    envelope.put("durationMs", 1L);
                    envelope.put(
                            "untrustedData",
                            capId.startsWith("native.fs.scan")
                                    || capId.startsWith("native.fs.extract"));
                    sendJson(exchange, 200, JSON.writeValueAsString(envelope));
                });

        loopbackNativeServer.start();
    }

    @AfterAll
    static void stopNativeServer() {
        if (loopbackNativeServer != null) {
            loopbackNativeServer.stop(0);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void endToEndPrivacyRedactionRefinementDeterministicNestedMoveAndRollback() throws Exception {
        // Configure an active local/cloud provider with privacy consent for refinement guard
        modelConfigService.saveConfig(
                "default",
                new SaveModelConfigRequest("gemini", "gemini-4-hydrogen", null, true, true));

        Path workspace = tempDir.resolve("messy-ai-folder");
        Path nestedOldInbox = workspace.resolve("old_inbox/sub");
        Files.createDirectories(nestedOldInbox);

        Path taxA = nestedOldInbox.resolve("receipt_a.txt");
        Path taxB = workspace.resolve("receipt_b.txt");
        Path javaFile = workspace.resolve("SecretAuthService.java");
        Path apiKeyFile = workspace.resolve("aws_keys.txt");
        Path ignoredEnv = workspace.resolve("draft_local.env");

        Files.writeString(taxA, "2025 Federal Tax Receipt Acme Consulting $1200");
        Files.writeString(taxB, "2025 State Tax Receipt Acme Consulting $450");
        Files.writeString(
                javaFile,
                "package com.secret; public class SecretAuthService { String superSecretCode = \"TOP_SECRET_CODE\"; }");
        Files.writeString(
                apiKeyFile, "AWS_ACCESS_KEY_ID=AKIA1234567890ABCDEF\nSECRET=mySuperSecret123");
        Files.writeString(ignoredEnv, "DB_PASSWORD=never_touch_me");

        List<ModelRequest> capturedRequests = new CopyOnWriteArrayList<>();

        when(modelGateway.generateStructured(eq("default"), any(ModelRequest.class)))
                .thenAnswer(invocation -> {
                    ModelRequest req = invocation.getArgument(1);
                    capturedRequests.add(req);

                    if (capturedRequests.size() == 1) {
                        // Initial AI proposal: note deterministic sorted F1..F4 order:
                        // F1 = SecretAuthService.java, F2 = aws_keys.txt, F3 = receipt_a.txt, F4 =
                        // receipt_b.txt
                        return new ModelResponse(
                                "gemini",
                                "gemini-4-hydrogen",
                                ModelLocality.CLOUD,
                                "{}",
                                Map.of(
                                        "assistantMessage",
                                        "Grouped receipts under Finance, code under Code, and keys under Private/Credentials.",
                                        "folders",
                                        List.of(
                                                Map.of(
                                                        "path",
                                                        "Finance",
                                                        "description",
                                                        "Tax receipts"),
                                                Map.of(
                                                        "path",
                                                        "Code",
                                                        "description",
                                                        "Source code"),
                                                Map.of(
                                                        "path",
                                                        "Private/Credentials",
                                                        "description",
                                                        "Protected keys")),
                                        "assignments",
                                        List.of(
                                                Map.of(
                                                        "fileId",
                                                        "F1",
                                                        "folderPath",
                                                        "Code",
                                                        "suggestedFileName",
                                                        "bad_rename.java",
                                                        "confidence",
                                                        "HIGH",
                                                        "reason",
                                                        "Java source"),
                                                Map.of(
                                                        "fileId",
                                                        "F2",
                                                        "folderPath",
                                                        "Private/Credentials",
                                                        "confidence",
                                                        "HIGH",
                                                        "reason",
                                                        "Keys"),
                                                Map.of(
                                                        "fileId",
                                                        "F3",
                                                        "folderPath",
                                                        "Finance",
                                                        "suggestedFileName",
                                                        "Tax Receipt.txt",
                                                        "confidence",
                                                        "HIGH",
                                                        "reason",
                                                        "Tax A"),
                                                Map.of(
                                                        "fileId",
                                                        "F4",
                                                        "folderPath",
                                                        "Finance",
                                                        "suggestedFileName",
                                                        "Tax Receipt.txt",
                                                        "confidence",
                                                        "HIGH",
                                                        "reason",
                                                        "Tax B")),
                                        "suggestions",
                                        List.of("Nest Finance by year", "Keep Code in place")),
                                150,
                                80,
                                120L);
                    }

                    // Refinement turn: user asks to nest receipts under Finance/2025 Taxes
                    return new ModelResponse(
                            "gemini",
                            "gemini-4-hydrogen",
                            ModelLocality.CLOUD,
                            "{}",
                            Map.of(
                                    "assistantMessage",
                                    "Moved your 2 tax receipts into Finance/2025 Taxes.",
                                    "folders",
                                    List.of(
                                            Map.of(
                                                    "path",
                                                    "Finance/2025 Taxes",
                                                    "description",
                                                    "2025 tax receipts"),
                                            Map.of("path", "Code", "description", "Source code"),
                                            Map.of(
                                                    "path",
                                                    "Private/Credentials",
                                                    "description",
                                                    "Protected keys")),
                                    "assignments",
                                    List.of(
                                            Map.of(
                                                    "fileId",
                                                    "F1",
                                                    "folderPath",
                                                    "Code",
                                                    "confidence",
                                                    "HIGH",
                                                    "reason",
                                                    "Java source"),
                                            Map.of(
                                                    "fileId",
                                                    "F2",
                                                    "folderPath",
                                                    "Private/Credentials",
                                                    "confidence",
                                                    "HIGH",
                                                    "reason",
                                                    "Keys"),
                                            Map.of(
                                                    "fileId",
                                                    "F3",
                                                    "folderPath",
                                                    "Finance/2025 Taxes",
                                                    "suggestedFileName",
                                                    "Tax Receipt.txt",
                                                    "confidence",
                                                    "HIGH",
                                                    "reason",
                                                    "2025 tax"),
                                            Map.of(
                                                    "fileId",
                                                    "F4",
                                                    "folderPath",
                                                    "Finance/2025 Taxes",
                                                    "suggestedFileName",
                                                    "Tax Receipt.txt",
                                                    "confidence",
                                                    "HIGH",
                                                    "reason",
                                                    "2025 tax")),
                                    "suggestions",
                                    List.of("Keep installers in place")),
                            180,
                            90,
                            110L);
                });

        // 1. Start hybrid AI organizer -> pauses at AWAITING_APPROVAL
        ExecutionResponse paused =
                runtimeService.startExecution(
                        "default",
                        new StartExecutionRequest(
                                "ai-folder-organizer",
                                "1.0.0",
                                Map.of(
                                        "targetDirectory",
                                        workspace.toString(),
                                        "organizationGoal",
                                        "Group cleanly",
                                        "folderDepth",
                                        "NESTED_2",
                                        "allowAiRenaming",
                                        true,
                                        "ignorePatterns",
                                        "*.env, draft_*",
                                        "includeSubfolders",
                                        true,
                                        "removeEmptyFolders",
                                        true,
                                        "deduplicateByContent",
                                        false,
                                        "dryRunOnly",
                                        false),
                                new InvocationScope(List.of(), List.of(workspace.toString())),
                                false),
                        false);

        assertEquals(ExecutionState.AWAITING_APPROVAL, paused.state());
        assertNotNull(paused.pendingApproval());
        assertEquals(Boolean.TRUE, paused.pendingApproval().impact().get("refinable"));

        // Verify Privacy Shield: ZERO raw code, ZERO AWS keys, ZERO ignored .env filename/content
        // sent to LLM!
        assertEquals(1, capturedRequests.size());
        String initialPrompt = capturedRequests.getFirst().userPrompt();
        assertFalse(initialPrompt.contains("TOP_SECRET_CODE"), "Raw Java code leaked to LLM!");
        assertFalse(initialPrompt.contains("SecretAuthService"), "Code filename leaked to LLM!");
        assertFalse(initialPrompt.contains("AKIA1234567890ABCDEF"), "AWS key leaked to LLM!");
        assertFalse(initialPrompt.contains("mySuperSecret123"), "Secret leaked to LLM!");
        assertFalse(initialPrompt.contains("draft_local.env"), "Ignored file leaked to LLM!");
        assertTrue(initialPrompt.contains("source_code_java_"));
        assertTrue(initialPrompt.contains("sensitive_credential_file_"));

        // Verify ignored file is surfaced in plan.skipped AND Turn 1 unwrapped LLM structured
        // output
        Map<String, Object> initialPlan = runtimeService.getExecutionPlan("default", paused.id());
        List<Map<String, Object>> initialTree =
                (List<Map<String, Object>>) initialPlan.get("proposedTree");
        assertTrue(
                initialTree.stream().anyMatch(n -> "Private/Credentials".equals(n.get("category"))),
                "Turn 1 must unwrap steps.propose_structure.result.structured and apply AI folders!");
        List<Map<String, Object>> skipped = (List<Map<String, Object>>) initialPlan.get("skipped");
        assertEquals(1, skipped.size());
        assertEquals("IGNORED_BY_PATTERN", skipped.getFirst().get("reasonCode"));
        assertEquals("draft_local.env", skipped.getFirst().get("fileName"));

        // 2. Refine conversationally via POST /plan/refine logic
        Map<String, Object> refinedResp =
                runtimeService.refineExecutionPlan(
                        "default", paused.id(), "Put 2025 tax receipts under Finance/2025 Taxes");
        assertEquals(1, refinedResp.get("turnCount"));
        assertEquals(2, capturedRequests.size());
        // Verify refinement prompt also contains zero leaked secrets/code
        String refinePrompt = capturedRequests.get(1).userPrompt();
        assertFalse(refinePrompt.contains("TOP_SECRET_CODE"));
        assertFalse(refinePrompt.contains("AKIA1234567890ABCDEF"));

        List<ExecutionEventRecord> events = runtimeService.listEvents("default", paused.id(), 0);
        assertTrue(events.stream().anyMatch(e -> "PLAN_REFINED".equals(e.type())));

        // 3. Approve -> executes 100% deterministically (ZERO extra LLM calls!)
        ExecutionResponse applied =
                runtimeService.decideApproval(
                        "default",
                        paused.id(),
                        paused.pendingApproval().id(),
                        new ApprovalDecisionRequest(
                                ApprovalDecision.APPROVE, "Looks great", Map.of()),
                        false);

        assertEquals(
                ExecutionState.SUCCEEDED,
                applied.state(),
                () ->
                        "Expected SUCCEEDED but got error: "
                                + applied.error()
                                + " | apply_plan="
                                + ((Map<?, ?>) applied.checkpoint().get("steps"))
                                        .get("apply_plan"));
        assertEquals(2, capturedRequests.size(), "Apply phase must make ZERO LLM calls!");

        // Verify real files on disk: nested folder + " 2" collision rename + un-renamed redacted
        // files + untouched ignored file + bottom-up pruning of empty source subfolders
        assertTrue(Files.exists(workspace.resolve("Finance/2025 Taxes/Tax Receipt.txt")));
        assertTrue(Files.exists(workspace.resolve("Finance/2025 Taxes/Tax Receipt 2.txt")));
        assertTrue(Files.exists(workspace.resolve("Code/SecretAuthService.java")));
        assertTrue(Files.exists(workspace.resolve("Private/Credentials/aws_keys.txt")));
        assertTrue(Files.exists(ignoredEnv), "Ignored file must remain untouched!");
        assertFalse(
                Files.exists(nestedOldInbox),
                "Empty nested source subfolder should be pruned after moving files out.");
        assertFalse(
                Files.exists(workspace.resolve("old_inbox")),
                "Empty parent source folder should be pruned bottom-up.");

        // 4. One-click Rollback -> restores every file to exact original name/path (recreating
        // pruned source folders) and deletes newly created target folders
        ExecutionResponse undone = rollbackService.undoExecution("default", paused.id());
        assertEquals(ExecutionState.CANCELLED, undone.state());

        assertTrue(Files.exists(nestedOldInbox));
        assertTrue(Files.exists(taxA));
        assertTrue(Files.exists(taxB));
        assertTrue(Files.exists(javaFile));
        assertTrue(Files.exists(apiKeyFile));
        assertTrue(Files.exists(ignoredEnv));
        assertFalse(Files.exists(workspace.resolve("Finance/2025 Taxes")));
        assertFalse(Files.exists(workspace.resolve("Finance")));
        assertFalse(Files.exists(workspace.resolve("Code")));
        assertFalse(Files.exists(workspace.resolve("Private/Credentials")));
        assertFalse(Files.exists(workspace.resolve("Private")));
    }

    @Test
    @SuppressWarnings("unchecked")
    void skipsUnreadableExtractionFailedAndLockedFilesAndReportsThemInResults() throws Exception {
        modelConfigService.saveConfig(
                "default",
                new SaveModelConfigRequest("gemini", "gemini-4-hydrogen", null, true, true));

        Path workspace = tempDir.resolve("fault-isolation-folder");
        Files.createDirectories(workspace);

        Path corruptPdf = workspace.resolve("corrupt_scan.pdf");
        Path healthy = workspace.resolve("healthy_notes.txt");
        Path lockedMove = workspace.resolve("locked_during_move.txt");
        Path unreadable = workspace.resolve("unreadable_locked.txt");

        Files.writeString(corruptPdf, "NOT_A_PDF");
        Files.writeString(healthy, "Meeting notes for Q4 roadmap");
        Files.writeString(lockedMove, "Open in another editor");
        Files.writeString(unreadable, "Permission denied fixture");

        // Sorted eligible files (excluding unreadable):
        // F1 = corrupt_scan.pdf, F2 = healthy_notes.txt, F3 = locked_during_move.txt
        when(modelGateway.generateStructured(eq("default"), any(ModelRequest.class)))
                .thenReturn(
                        new ModelResponse(
                                "gemini",
                                "gemini-4-hydrogen",
                                ModelLocality.CLOUD,
                                "{}",
                                Map.of(
                                        "assistantMessage",
                                        "Grouped files into Documents.",
                                        "folders",
                                        List.of(
                                                Map.of(
                                                        "path",
                                                        "Documents",
                                                        "description",
                                                        "General documents")),
                                        "assignments",
                                        List.of(
                                                Map.of(
                                                        "fileId",
                                                        "F1",
                                                        "folderPath",
                                                        "Documents",
                                                        "confidence",
                                                        "MEDIUM",
                                                        "reason",
                                                        "PDF document"),
                                                Map.of(
                                                        "fileId",
                                                        "F2",
                                                        "folderPath",
                                                        "Documents",
                                                        "confidence",
                                                        "HIGH",
                                                        "reason",
                                                        "Meeting notes"),
                                                Map.of(
                                                        "fileId",
                                                        "F3",
                                                        "folderPath",
                                                        "Documents",
                                                        "confidence",
                                                        "HIGH",
                                                        "reason",
                                                        "Text document")),
                                        "suggestions",
                                        List.of("Keep PDFs separate")),
                                100,
                                80,
                                50L));

        ExecutionResponse awaiting =
                runtimeService.startExecution(
                        "default",
                        new StartExecutionRequest(
                                "ai-folder-organizer",
                                null,
                                Map.of("targetDirectory", workspace.toString()),
                                new InvocationScope(List.of(), List.of(workspace.toString())),
                                false));
        assertEquals(ExecutionState.AWAITING_APPROVAL, awaiting.state());

        Map<String, Object> plan =
                (Map<String, Object>) awaiting.pendingApproval().impact().get("plan");
        List<Map<String, Object>> skipped = (List<Map<String, Object>>) plan.get("skipped");
        List<Map<String, Object>> warnings = (List<Map<String, Object>>) plan.get("warnings");

        assertTrue(
                skipped.stream()
                        .anyMatch(s ->
                                "FILE_READ_ERROR".equals(s.get("reasonCode"))
                                        && "unreadable_locked.txt".equals(s.get("fileName"))),
                "Unreadable file must be safely skipped and reported in plan.skipped");
        assertTrue(
                warnings.stream()
                        .anyMatch(w ->
                                "TEXT_EXTRACTION_SKIPPED".equals(w.get("code"))
                                        && "corrupt_scan.pdf".equals(w.get("fileName"))),
                "Corrupt PDF extraction failure must emit a TEXT_EXTRACTION_SKIPPED warning");

        // Approve -> corruptPdf and healthy move cleanly; lockedMove fails gracefully and is
        // reported in applyResult.failedItems while overall execution still SUCCEEDS.
        ExecutionResponse done =
                runtimeService.decideApproval(
                        "default",
                        awaiting.id(),
                        awaiting.pendingApproval().id(),
                        new ApprovalDecisionRequest(ApprovalDecision.APPROVE, "Apply"));

        assertEquals(
                ExecutionState.SUCCEEDED,
                done.state(),
                () -> "Expected SUCCEEDED with partial skip, got error: " + done.error());

        assertTrue(Files.exists(workspace.resolve("Documents/corrupt_scan.pdf")));
        assertTrue(Files.exists(workspace.resolve("Documents/healthy_notes.txt")));
        assertTrue(Files.exists(lockedMove), "Locked file should remain in place safely");
        assertTrue(Files.exists(unreadable), "Unreadable file should remain untouched");

        Map<String, Object> applyResult = (Map<String, Object>) done.summary().get("applyResult");
        assertEquals(Boolean.TRUE, applyResult.get("partialSuccess"));
        assertEquals(2, ((Number) applyResult.get("movedCount")).intValue());
        assertEquals(1, ((Number) applyResult.get("failedCount")).intValue());
        List<Map<String, Object>> failedItems =
                (List<Map<String, Object>>) applyResult.get("failedItems");
        assertEquals(1, failedItems.size());
        assertEquals("locked_during_move.txt", failedItems.getFirst().get("fileName"));
        assertTrue(done.summary().containsKey("planSkipped"));
        assertTrue(done.summary().containsKey("planWarnings"));
    }

    private static Map<String, Object> handleScan(JsonNode args) throws IOException {
        Path dir = Path.of(args.path("path").asText());
        boolean recursive = args.path("recursive").asBoolean(false);
        List<Map<String, Object>> entries = new ArrayList<>();
        try (Stream<Path> stream = recursive ? Files.walk(dir) : Files.list(dir)) {
            for (Path p : stream.filter(path -> !path.equals(dir)).toList()) {
                boolean isDir = Files.isDirectory(p);
                entries.add(
                        Map.of(
                                "path",
                                p.toString(),
                                "name",
                                p.getFileName().toString(),
                                "isDir",
                                isDir,
                                "sizeBytes",
                                isDir ? 0L : Files.size(p),
                                "modifiedAtMs",
                                Files.getLastModifiedTime(p).toMillis(),
                                "isPartialDownload",
                                false));
            }
        }
        return Map.of("rootPath", dir.toString(), "entries", entries, "skippedCount", 0);
    }

    private static Map<String, Object> handleInspect(JsonNode args) throws IOException {
        List<Map<String, Object>> items = new ArrayList<>();
        for (JsonNode pathNode : args.path("paths")) {
            Path p = Path.of(pathNode.asText());
            if (p.getFileName().toString().contains("unreadable_locked")) {
                items.add(
                        Map.of(
                                "path",
                                p.toString(),
                                "error",
                                "Unable to open file: Access is denied (os error 5)"));
                continue;
            }
            String snippet = Files.exists(p) ? Files.readString(p) : "";
            items.add(
                    Map.of(
                            "path",
                            p.toString(),
                            "detectedMime",
                            "text/plain",
                            "textSnippet",
                            snippet.substring(0, Math.min(snippet.length(), 400)),
                            "mimeMismatch",
                            false,
                            "isScreenshot",
                            false,
                            "finderTags",
                            List.of()));
        }
        return Map.of("items", items);
    }

    private static Map<String, Object> handleExtract(JsonNode args) throws IOException {
        List<Map<String, Object>> docs = new ArrayList<>();
        for (JsonNode pathNode : args.path("paths")) {
            Path p = Path.of(pathNode.asText());
            if (p.getFileName().toString().contains("corrupt_scan")) {
                docs.add(
                        Map.of(
                                "path",
                                p.toString(),
                                "extractionMethod",
                                "pdf",
                                "charCount",
                                0,
                                "truncated",
                                false,
                                "error",
                                "PDF parser encountered malformed or unsupported content."));
                continue;
            }
            docs.add(
                    Map.of(
                            "path",
                            p.toString(),
                            "text",
                            Files.exists(p) ? Files.readString(p) : "",
                            "method",
                            "PLAIN_TEXT"));
        }
        return Map.of("documents", docs);
    }

    private static Map<String, Object> handleMkdir(JsonNode args) throws IOException {
        Path p = Path.of(args.path("path").asText());
        boolean existed = Files.exists(p);
        Files.createDirectories(p);
        return Map.of("path", p.toString(), "created", !existed);
    }

    private static Map<String, Object> handleMove(JsonNode args) throws IOException {
        Path src = Path.of(args.path("sourcePath").asText());
        Path dst = Path.of(args.path("destinationPath").asText());
        Files.createDirectories(dst.getParent());
        Files.move(src, dst);
        return Map.of(
                "sourcePath",
                src.toString(),
                "destinationPath",
                dst.toString(),
                "destinationExists",
                true);
    }

    private static Map<String, Object> handleRmdir(JsonNode args) throws IOException {
        Path p = Path.of(args.path("path").asText());
        boolean removed = false;
        if (Files.isDirectory(p)) {
            try (Stream<Path> s = Files.list(p)) {
                if (s.findAny().isEmpty()) {
                    Files.delete(p);
                    removed = true;
                }
            }
        }
        return Map.of("path", p.toString(), "removed", removed);
    }

    private static void sendJson(HttpExchange exchange, int status, String body)
            throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}
