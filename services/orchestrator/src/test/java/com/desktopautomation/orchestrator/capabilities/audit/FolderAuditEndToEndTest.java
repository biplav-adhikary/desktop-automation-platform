package com.desktopautomation.orchestrator.capabilities.audit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.desktopautomation.orchestrator.execution.api.ExecutionResponse;
import com.desktopautomation.orchestrator.execution.api.StartExecutionRequest;
import com.desktopautomation.orchestrator.execution.domain.ExecutionState;
import com.desktopautomation.orchestrator.execution.domain.WorkflowRuntimeService;
import com.desktopautomation.orchestrator.llm.domain.ModelErrorCode;
import com.desktopautomation.orchestrator.llm.domain.ModelGateway;
import com.desktopautomation.orchestrator.llm.domain.ModelGatewayException;
import com.desktopautomation.orchestrator.llm.domain.ModelLocality;
import com.desktopautomation.orchestrator.llm.domain.ModelRequest;
import com.desktopautomation.orchestrator.llm.domain.ModelResponse;
import com.desktopautomation.orchestrator.platform.nativeclient.InvocationScope;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest
class FolderAuditEndToEndTest {

    @TempDir static Path tempDir;

    private static HttpServer mockNativeServer;
    private static int nativePort;

    @Autowired private WorkflowRuntimeService runtimeService;
    @MockitoBean private ModelGateway modelGateway;

    @BeforeAll
    static void startMockNativeServer() throws IOException {
        mockNativeServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        nativePort = mockNativeServer.getAddress().getPort();

        mockNativeServer.createContext(
                "/native/v1/capabilities",
                exchange ->
                        sendJson(
                                exchange,
                                200,
                                """
                                {
                                  "capabilities": [
                                    { "id": "native.fs.scan@1", "strategy": "HEADLESS", "requiresControlLock": false, "effectClass": "READ", "description": "Scan" },
                                    { "id": "native.fs.inspect@1", "strategy": "HEADLESS", "requiresControlLock": false, "effectClass": "READ", "description": "Inspect" },
                                    { "id": "native.fs.hash@1", "strategy": "HEADLESS", "requiresControlLock": false, "effectClass": "READ", "description": "Hash" }
                                  ]
                                }
                                """));

        mockNativeServer.createContext(
                "/native/v1/capabilities/invoke",
                exchange -> {
                    String reqBody =
                            new String(
                                    exchange.getRequestBody().readAllBytes(),
                                    StandardCharsets.UTF_8);
                    if (reqBody.contains("native.fs.scan@1")) {
                        sendJson(
                                exchange,
                                200,
                                """
                                {
                                  "requestId": "req-scan",
                                  "status": "OK",
                                  "strategy": "HEADLESS",
                                  "durationMs": 4,
                                  "untrustedData": true,
                                  "result": {
                                    "rootPath": "/tmp/audit-e2e",
                                    "truncated": false,
                                    "skippedCount": 0,
                                    "entries": [
                                      {
                                        "path": "/tmp/audit-e2e/Proposal_v1.docx",
                                        "relativePath": "Proposal_v1.docx",
                                        "name": "Proposal_v1.docx",
                                        "extension": "docx",
                                        "isDir": false,
                                        "isSymlink": false,
                                        "sizeBytes": 50000,
                                        "modifiedEpochMs": 1760000000000,
                                        "isPartialDownload": false
                                      },
                                      {
                                        "path": "/tmp/audit-e2e/Proposal_v2_final.docx",
                                        "relativePath": "Proposal_v2_final.docx",
                                        "name": "Proposal_v2_final.docx",
                                        "extension": "docx",
                                        "isDir": false,
                                        "isSymlink": false,
                                        "sizeBytes": 55000,
                                        "modifiedEpochMs": 1795000000000,
                                        "isPartialDownload": false
                                      },
                                      {
                                        "path": "/tmp/audit-e2e/Installer.dmg",
                                        "relativePath": "Installer.dmg",
                                        "name": "Installer.dmg",
                                        "extension": "dmg",
                                        "isDir": false,
                                        "isSymlink": false,
                                        "sizeBytes": 5000000,
                                        "modifiedEpochMs": 1750000000000,
                                        "isPartialDownload": false
                                      }
                                    ]
                                  }
                                }
                                """);
                    } else if (reqBody.contains("native.fs.inspect@1")) {
                        sendJson(
                                exchange,
                                200,
                                """
                                {
                                  "requestId": "req-inspect",
                                  "status": "OK",
                                  "strategy": "HEADLESS",
                                  "durationMs": 3,
                                  "untrustedData": true,
                                  "result": { "items": [] }
                                }
                                """);
                    } else {
                        sendJson(
                                exchange,
                                200,
                                """
                                {
                                  "requestId": "req-hash",
                                  "status": "OK",
                                  "strategy": "HEADLESS",
                                  "durationMs": 2,
                                  "untrustedData": true,
                                  "result": { "hashes": [] }
                                }
                                """);
                    }
                });
        mockNativeServer.start();
    }

    @AfterAll
    static void stopMockNativeServer() {
        if (mockNativeServer != null) {
            mockNativeServer.stop(0);
        }
    }

    @DynamicPropertySource
    static void configureProps(DynamicPropertyRegistry registry) {
        registry.add("orchestrator.native.base-url", () -> "http://127.0.0.1:" + nativePort);
        registry.add("orchestrator.native.token", () -> "audit-e2e-token");
        registry.add(
                "orchestrator.persistence.db-path",
                () -> tempDir.resolve("audit-e2e.db").toAbsolutePath().toString());
    }

    @Test
    void runsOfflineDeterministicAuditWithoutApprovalOrLlmCalls() {
        ExecutionResponse res =
                runtimeService.startExecution(
                        "default",
                        new StartExecutionRequest(
                                "folder-audit",
                                null,
                                Map.of(
                                        "targetDirectory",
                                        "/tmp/audit-e2e",
                                        "includeAiInsights",
                                        false),
                                new InvocationScope(List.of(), List.of("/tmp/audit-e2e")),
                                false));

        assertEquals(ExecutionState.SUCCEEDED, res.state());
        assertNull(res.pendingApproval());
        assertNotNull(res.summary());
        assertNotNull(res.summary().get("folderAuditReport"));
        assertNull(res.summary().get("aiAuditBrief"));
        verifyNoInteractions(modelGateway);
    }

    @Test
    @SuppressWarnings("unchecked")
    void runsHybridAiInsightsAuditAndVerifiesCitations() {
        when(modelGateway.generateStructured(eq("default"), any(ModelRequest.class)))
                .thenReturn(
                        new ModelResponse(
                                "gemini",
                                "gemini-2.5-flash",
                                ModelLocality.CLOUD,
                                "{}",
                                Map.of(
                                        "executiveSummary",
                                        "Contains draft proposals and a 5 MB leftover installer.",
                                        "workspaceThemes",
                                        List.of("Project Proposals", "Legacy Installers"),
                                        "versionSprawlAdvice",
                                        List.of(
                                                Map.of(
                                                        "groupLabel",
                                                        "Proposal",
                                                        "recommendedKeepFileId",
                                                        "F1",
                                                        "reviewFileIds",
                                                        List.of("F2", "F999"),
                                                        "rationale",
                                                        "Keep newer final revision.")),
                                        "cleanupRecommendations",
                                        List.of("Delete Installer.dmg to reclaim 5 MB."),
                                        "suggestedFolderStrategy",
                                        "Use Proposals/ and Archive/."),
                                320,
                                180,
                                410L));

        ExecutionResponse res =
                runtimeService.startExecution(
                        "default",
                        new StartExecutionRequest(
                                "folder-audit",
                                null,
                                Map.of(
                                        "targetDirectory",
                                        "/tmp/audit-e2e",
                                        "includeAiInsights",
                                        true),
                                new InvocationScope(List.of(), List.of("/tmp/audit-e2e")),
                                false));

        assertEquals(ExecutionState.SUCCEEDED, res.state());
        assertNotNull(res.summary().get("folderAuditReport"));
        Map<String, Object> aiBrief = (Map<String, Object>) res.summary().get("aiAuditBrief");
        assertNotNull(aiBrief);
        assertEquals(true, aiBrief.get("generated"));
        assertEquals(1, ((Number) aiBrief.get("droppedInvalidCitations")).intValue());
    }

    @Test
    @SuppressWarnings("unchecked")
    void preservesDeterministicAuditCheckpointWhenAiFailsClosed() {
        when(modelGateway.generateStructured(eq("default"), any(ModelRequest.class)))
                .thenThrow(
                        new ModelGatewayException(
                                ModelErrorCode.PRIVACY_CONSENT_REQUIRED,
                                "Cloud privacy consent required.",
                                false,
                                "Acknowledge cloud privacy disclosure in Settings."));

        ExecutionResponse res =
                runtimeService.startExecution(
                        "default",
                        new StartExecutionRequest(
                                "folder-audit",
                                null,
                                Map.of(
                                        "targetDirectory",
                                        "/tmp/audit-e2e",
                                        "includeAiInsights",
                                        true),
                                new InvocationScope(List.of(), List.of("/tmp/audit-e2e")),
                                false));

        assertEquals(ExecutionState.FAILED, res.state());
        assertEquals("PRIVACY_CONSENT_REQUIRED", res.error().get("code"));

        // Deterministic audit step was already persisted before the optional AI step failed!
        Map<String, Object> steps = (Map<String, Object>) res.checkpoint().get("steps");
        assertTrue(steps.containsKey("analyze_folder"));
    }

    private static void sendJson(
            com.sun.net.httpserver.HttpExchange exchange, int status, String json)
            throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }
}
