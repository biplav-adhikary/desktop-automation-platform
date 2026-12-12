package com.desktopautomation.orchestrator.capabilities.organizer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.desktopautomation.orchestrator.execution.api.ApprovalDecisionRequest;
import com.desktopautomation.orchestrator.execution.api.ExecutionResponse;
import com.desktopautomation.orchestrator.execution.api.StartExecutionRequest;
import com.desktopautomation.orchestrator.execution.domain.ApprovalDecision;
import com.desktopautomation.orchestrator.execution.domain.ExecutionState;
import com.desktopautomation.orchestrator.execution.domain.JournalEntryStatus;
import com.desktopautomation.orchestrator.execution.domain.RollbackService;
import com.desktopautomation.orchestrator.execution.domain.WorkflowRuntimeService;
import com.desktopautomation.orchestrator.execution.persistence.ActionJournalRecord;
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
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
class WorkspaceOrganizerEndToEndTest {

    private static final String NATIVE_TOKEN = "organizer-e2e-native-token";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static HttpServer loopbackNativeServer;

    @TempDir static Path tempDir;

    @Autowired private WorkflowRuntimeService runtimeService;
    @Autowired private RollbackService rollbackService;

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        int port = loopbackNativeServer.getAddress().getPort();
        registry.add("orchestrator.native.base-url", () -> "http://127.0.0.1:" + port);
        registry.add("orchestrator.native.token", () -> NATIVE_TOKEN);
        registry.add(
                "orchestrator.persistence.db-path",
                () -> tempDir.resolve("organizer-e2e.db").toAbsolutePath().toString());
    }

    @BeforeAll
    static void startNativeFileServer() throws IOException {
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
                    JsonNode req = JSON.readTree(reqBody);
                    String capId = req.get("capabilityId").asString();
                    String reqId = req.get("requestId").asString();
                    JsonNode args = req.get("arguments");

                    try {
                        Map<String, Object> response = handleNativeInvoke(capId, reqId, args);
                        sendJson(exchange, 200, JSON.writeValueAsString(response));
                    } catch (Exception ex) {
                        sendJson(exchange, 500, "{\"error\":\"" + ex.getMessage() + "\"}");
                    }
                });

        loopbackNativeServer.start();
    }

    @AfterAll
    static void stopNativeFileServer() {
        if (loopbackNativeServer != null) {
            loopbackNativeServer.stop(0);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void organizesPreviewWithOptionalOverrideExecutesAndRestoresLosslessly() throws Exception {
        Path workspace = Files.createDirectories(tempDir.resolve("downloads-fixture")).toRealPath();
        Path passport =
                Files.writeString(
                        workspace.resolve("passport_2026.pdf"), "%PDF-1.4\n(Passport copy)\n");
        Path invoiceA =
                Files.writeString(workspace.resolve("invoice.pdf"), "%PDF-1.4\n(Invoice #100)\n");
        Path invoiceDup =
                Files.writeString(
                        workspace.resolve("invoice (1).pdf"), "%PDF-1.4\n(Invoice #100)\n");
        Path headerInvoice =
                Files.writeString(workspace.resolve("doc_01.txt"), "Monthly Invoice #9001 due");
        Path ambiguousScan =
                Files.writeString(workspace.resolve("scan_999.pdf"), "%PDF-1.4\n(Unknown scan)\n");
        Path activeDl = Files.writeString(workspace.resolve("movie.crdownload"), "downloading...");
        Path fakeJpg =
                Files.write(
                        workspace.resolve("fake.jpg"),
                        new byte[] {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0x00});

        // Stage 1-3: Analyze and pause at AWAITING_APPROVAL (zero files moved yet)
        ExecutionResponse awaiting =
                runtimeService.startExecution(
                        "default",
                        new StartExecutionRequest(
                                "workspace-organizer",
                                null,
                                Map.of(
                                        "targetDirectory",
                                        workspace.toString(),
                                        "defaultLowConfidenceAction",
                                        "LEAVE_IN_PLACE",
                                        "deduplicateByContent",
                                        true,
                                        "includeSubfolders",
                                        false),
                                new InvocationScope(List.of(), List.of(workspace.toString())),
                                false));

        assertEquals(ExecutionState.AWAITING_APPROVAL, awaiting.state());
        assertNotNull(awaiting.pendingApproval());

        Map<String, Object> plan = runtimeService.getExecutionPlan("default", awaiting.id());
        List<Map<String, Object>> operations = (List<Map<String, Object>>) plan.get("operations");
        List<Map<String, Object>> lowConf =
                (List<Map<String, Object>>) plan.get("lowConfidenceItems");
        List<Map<String, Object>> skipped = (List<Map<String, Object>>) plan.get("skipped");

        assertTrue(skipped.stream().anyMatch(s -> "movie.crdownload".equals(s.get("fileName"))));
        assertTrue(lowConf.stream().anyMatch(op -> "scan_999.pdf".equals(op.get("fileName"))));
        assertTrue(lowConf.stream().anyMatch(op -> "fake.jpg".equals(op.get("fileName"))));

        // Every original file must still exist untouched prior to approval!
        assertTrue(Files.exists(passport));
        assertTrue(Files.exists(invoiceDup));
        assertTrue(Files.exists(activeDl));

        // Locate scan_999.pdf opId for optional user reclassification -> Work, and exclude fake.jpg
        String scanOpId =
                operations.stream()
                        .filter(o -> "scan_999.pdf".equals(o.get("fileName")))
                        .map(o -> String.valueOf(o.get("opId")))
                        .findFirst()
                        .orElseThrow();
        String fakeJpgOpId =
                operations.stream()
                        .filter(o -> "fake.jpg".equals(o.get("fileName")))
                        .map(o -> String.valueOf(o.get("opId")))
                        .findFirst()
                        .orElseThrow();

        // Approve with optional overrides
        ExecutionResponse succeeded =
                runtimeService.decideApproval(
                        "default",
                        awaiting.id(),
                        awaiting.pendingApproval().id(),
                        new ApprovalDecisionRequest(
                                ApprovalDecision.APPROVE,
                                "Looks clean",
                                Map.of(
                                        "categoryOverrides",
                                        Map.of(scanOpId, "Work"),
                                        "excludedOpIds",
                                        List.of(fakeJpgOpId))));

        assertEquals(
                ExecutionState.SUCCEEDED,
                succeeded.state(),
                () -> "Unexpected state error: " + succeeded.error());
        assertTrue(Files.exists(workspace.resolve("Govt & Official/passport_2026.pdf")));
        assertTrue(Files.exists(workspace.resolve("Finance/invoice.pdf")));
        assertTrue(Files.exists(workspace.resolve("Finance/doc_01.txt")));
        assertTrue(Files.exists(workspace.resolve("_Duplicates/invoice (1).pdf")));
        assertTrue(Files.exists(workspace.resolve("Work/scan_999.pdf")));
        // Excluded & active download remained untouched
        assertTrue(Files.exists(fakeJpg));
        assertTrue(Files.exists(activeDl));
        assertFalse(Files.exists(passport));

        // Standalone rollback manifest was persisted on disk
        Path manifest = tempDir.resolve("rollbacks").resolve(awaiting.id() + ".json");
        assertTrue(Files.exists(manifest));

        // Journal contains RECORDED entries
        List<ActionJournalRecord> journal = runtimeService.listJournal("default", awaiting.id());
        assertFalse(journal.isEmpty());
        assertTrue(journal.stream().allMatch(j -> j.status() == JournalEntryStatus.RECORDED));

        // Rollback via RollbackService -> restores every moved file and removes empty dirs
        ExecutionResponse rolledBack = rollbackService.undoExecution("default", awaiting.id());
        assertEquals(ExecutionState.CANCELLED, rolledBack.state());
        assertTrue(Files.exists(passport));
        assertTrue(Files.exists(invoiceA));
        assertTrue(Files.exists(invoiceDup));
        assertTrue(Files.exists(headerInvoice));
        assertTrue(Files.exists(ambiguousScan));
        assertTrue(Files.exists(activeDl));
        assertTrue(Files.exists(fakeJpg));
        assertFalse(Files.exists(workspace.resolve("Govt & Official")));
        assertFalse(Files.exists(workspace.resolve("_Duplicates")));
        assertFalse(Files.exists(workspace.resolve("Work")));
    }

    @Test
    @SuppressWarnings("unchecked")
    void rollbackRefusesToOverwriteNewFileOccupyingOriginalSourcePath() throws Exception {
        Path workspace = Files.createDirectories(tempDir.resolve("conflict-fixture")).toRealPath();
        Path passport = Files.writeString(workspace.resolve("passport_id.pdf"), "%PDF-1.4\n(ID)\n");
        Path receipt =
                Files.writeString(workspace.resolve("receipt_june.pdf"), "%PDF-1.4\n(Receipt)\n");

        ExecutionResponse awaiting =
                runtimeService.startExecution(
                        "default",
                        new StartExecutionRequest(
                                "workspace-organizer",
                                null,
                                Map.of("targetDirectory", workspace.toString()),
                                new InvocationScope(List.of(), List.of(workspace.toString())),
                                false));

        ExecutionResponse done =
                runtimeService.decideApproval(
                        "default",
                        awaiting.id(),
                        awaiting.pendingApproval().id(),
                        new ApprovalDecisionRequest(ApprovalDecision.APPROVE, "Go"));
        assertEquals(
                ExecutionState.SUCCEEDED,
                done.state(),
                () -> "Unexpected state error: " + done.error());

        // Simulate a user saving a brand-new file at the old passport path before hitting Undo
        Files.writeString(passport, "NEW IMPORTANT CONTENT");

        ExecutionResponse rollback = rollbackService.undoExecution("default", awaiting.id());
        assertEquals(ExecutionState.FAILED, rollback.state());
        assertEquals("PARTIAL_COMPENSATION_FAILURE", rollback.error().get("code"));

        // New file must NOT be overwritten; moved passport remains safely in Govt & Official
        assertEquals("NEW IMPORTANT CONTENT", Files.readString(passport));
        assertTrue(Files.exists(workspace.resolve("Govt & Official/passport_id.pdf")));
        // Receipt that had no conflict MUST still be restored cleanly
        assertTrue(Files.exists(receipt));

        Map<String, Object> rollbackSummary =
                (Map<String, Object>) rollback.summary().get("rollback");
        assertEquals(1, ((Number) rollbackSummary.get("failedCount")).intValue());
    }

    private static Map<String, Object> handleNativeInvoke(String capId, String reqId, JsonNode args)
            throws Exception {
        Map<String, Object> env = new LinkedHashMap<>();
        env.put("requestId", reqId);
        env.put("strategy", "HEADLESS");
        env.put("durationMs", 1L);

        switch (capId) {
            case "native.fs.scan@1" -> {
                Path root = Path.of(args.get("path").asString()).toRealPath();
                List<Map<String, Object>> entries = new ArrayList<>();
                try (Stream<Path> s = Files.list(root)) {
                    for (Path p : s.sorted().toList()) {
                        String name = p.getFileName().toString();
                        int dot = name.lastIndexOf('.');
                        String ext = dot > 0 ? name.substring(dot + 1).toLowerCase() : null;
                        boolean isDir = Files.isDirectory(p);
                        entries.add(
                                Map.of(
                                        "path",
                                        p.toString(),
                                        "relativePath",
                                        name,
                                        "name",
                                        name,
                                        "extension",
                                        ext == null ? "" : ext,
                                        "isDir",
                                        isDir,
                                        "isSymlink",
                                        Files.isSymbolicLink(p),
                                        "sizeBytes",
                                        isDir ? 0L : Files.size(p),
                                        "modifiedEpochMs",
                                        Files.getLastModifiedTime(p).toMillis(),
                                        "isPartialDownload",
                                        "crdownload".equals(ext)));
                    }
                }
                env.put("status", "OK");
                env.put("untrustedData", true);
                env.put("result", Map.of("rootPath", root.toString(), "entries", entries));
            }
            case "native.fs.inspect@1" -> {
                List<Map<String, Object>> items = new ArrayList<>();
                for (JsonNode pNode : args.get("paths")) {
                    Path p = Path.of(pNode.asString());
                    byte[] bytes = Files.readAllBytes(p);
                    boolean isPng = bytes.length >= 4 && bytes[0] == (byte) 0x89 && bytes[1] == 'P';
                    boolean mismatch = isPng && p.toString().endsWith(".jpg");
                    String text =
                            p.toString().endsWith(".txt")
                                    ? new String(bytes, StandardCharsets.UTF_8)
                                    : null;
                    String cat = isPng ? "IMAGE" : "DOCUMENT";
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("path", p.toString());
                    item.put("detectedMime", isPng ? "image/png" : "application/pdf");
                    item.put("detectedCategory", cat);
                    item.put("extensionMismatch", mismatch);
                    item.put("isScreenshot", false);
                    item.put("finderTags", List.of());
                    if (text != null) {
                        item.put("textSnippet", text);
                    }
                    items.add(item);
                }
                env.put("status", "OK");
                env.put("untrustedData", true);
                env.put("result", Map.of("items", items));
            }
            case "native.fs.hash@1" -> {
                MessageDigest md = MessageDigest.getInstance("SHA-256");
                List<Map<String, Object>> hashes = new ArrayList<>();
                for (JsonNode pNode : args.get("paths")) {
                    Path p = Path.of(pNode.asString());
                    byte[] data = Files.readAllBytes(p);
                    String hex = HexFormat.of().formatHex(md.digest(data));
                    hashes.add(
                            Map.of(
                                    "path",
                                    p.toString(),
                                    "sha256",
                                    hex,
                                    "bytesHashed",
                                    (long) data.length));
                }
                env.put("status", "OK");
                env.put("untrustedData", true);
                env.put("result", Map.of("hashes", hashes));
            }
            case "native.fs.mkdir@1" -> {
                Path p = Path.of(args.get("path").asString());
                boolean existed = Files.exists(p);
                if (!existed) {
                    Files.createDirectories(p);
                }
                env.put("status", "OK");
                env.put("untrustedData", false);
                env.put(
                        "result",
                        Map.of(
                                "path",
                                p.toString(),
                                "created",
                                !existed,
                                "alreadyExisted",
                                existed));
                env.put("evidence", Map.of("directoryExists", Files.isDirectory(p)));
            }
            case "native.fs.move@1" -> {
                Path src = Path.of(args.get("sourcePath").asString());
                Path dst = Path.of(args.get("destinationPath").asString());
                boolean overwrite = args.has("overwrite") && args.get("overwrite").asBoolean();
                if (Files.exists(dst) && !overwrite) {
                    env.put("status", "ERROR");
                    env.put("untrustedData", false);
                    env.put(
                            "error",
                            Map.of(
                                    "code",
                                    "UNSAFE_TARGET_REJECTED",
                                    "message",
                                    "Destination already exists and overwrite=false.",
                                    "retryable",
                                    false));
                } else {
                    Files.move(src, dst);
                    env.put("status", "OK");
                    env.put("untrustedData", false);
                    env.put(
                            "result",
                            Map.of(
                                    "sourcePath",
                                    src.toString(),
                                    "destinationPath",
                                    dst.toString(),
                                    "moved",
                                    true));
                    env.put("evidence", Map.of("destinationExists", Files.exists(dst)));
                }
            }
            case "native.fs.rmdir_if_empty@1" -> {
                Path p = Path.of(args.get("path").asString());
                boolean removed = false;
                boolean skipped = false;
                if (Files.isDirectory(p)) {
                    try (Stream<Path> s = Files.list(p)) {
                        if (s.findAny().isEmpty()) {
                            Files.delete(p);
                            removed = true;
                        } else {
                            skipped = true;
                        }
                    }
                }
                env.put("status", "OK");
                env.put("untrustedData", false);
                env.put(
                        "result",
                        Map.of(
                                "path",
                                p.toString(),
                                "removed",
                                removed,
                                "skippedNonEmpty",
                                skipped));
            }
            default -> {
                env.put("status", "ERROR");
                env.put("untrustedData", false);
                env.put(
                        "error",
                        Map.of(
                                "code",
                                "INVALID_REQUEST",
                                "message",
                                "Unknown capability " + capId,
                                "retryable",
                                false));
            }
        }
        return env;
    }

    private static void sendJson(HttpExchange exchange, int status, String json)
            throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }
}
