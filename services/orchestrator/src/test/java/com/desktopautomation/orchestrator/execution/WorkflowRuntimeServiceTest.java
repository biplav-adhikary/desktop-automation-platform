package com.desktopautomation.orchestrator.execution;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.desktopautomation.orchestrator.engine.domain.CapabilityPolicyValidator;
import com.desktopautomation.orchestrator.execution.api.ApprovalDecisionRequest;
import com.desktopautomation.orchestrator.execution.api.ExecutionResponse;
import com.desktopautomation.orchestrator.execution.api.StartExecutionRequest;
import com.desktopautomation.orchestrator.execution.domain.ApprovalDecision;
import com.desktopautomation.orchestrator.execution.domain.ExecutionRecoveryService;
import com.desktopautomation.orchestrator.execution.domain.ExecutionState;
import com.desktopautomation.orchestrator.execution.domain.WorkflowRuntimeService;
import com.desktopautomation.orchestrator.execution.persistence.ActionJournalRecord;
import com.desktopautomation.orchestrator.execution.persistence.ExecutionEventRecord;
import com.desktopautomation.orchestrator.execution.persistence.ExecutionRecord;
import com.desktopautomation.orchestrator.execution.persistence.ExecutionRepository;
import com.desktopautomation.orchestrator.platform.nativeclient.InvocationScope;
import com.desktopautomation.orchestrator.workflow.domain.WorkflowPackageLoader;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest
class WorkflowRuntimeServiceTest {

    private static final String TEST_NATIVE_TOKEN = "runtime-test-native-token";
    private static HttpServer stubNativeServer;
    private static final AtomicBoolean simulatePermissionDenied = new AtomicBoolean(false);
    private static final AtomicInteger nativeInvokeCount = new AtomicInteger(0);

    @Autowired private WorkflowRuntimeService runtimeService;
    @Autowired private ExecutionRepository executionRepository;
    @Autowired private ExecutionRecoveryService recoveryService;
    @Autowired private WorkflowPackageLoader packageLoader;

    @BeforeAll
    static void startStubNativeServer() throws IOException {
        stubNativeServer =
                HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        stubNativeServer.createContext(
                "/native/v1/capabilities",
                exchange -> {
                    if (!TEST_NATIVE_TOKEN.equals(
                            exchange.getRequestHeaders().getFirst("X-Native-Token"))) {
                        exchange.sendResponseHeaders(401, -1);
                        exchange.close();
                        return;
                    }
                    String body =
                            """
                            {
                              "capabilities": [
                                {
                                  "id": "native.fs.list@1",
                                  "strategy": "HEADLESS",
                                  "requiresControlLock": false,
                                  "effectClass": "READ",
                                  "description": "List directory entries"
                                }
                              ]
                            }
                            """;
                    sendJson(exchange, 200, body);
                });

        stubNativeServer.createContext(
                "/native/v1/capabilities/invoke",
                exchange -> {
                    if (!TEST_NATIVE_TOKEN.equals(
                            exchange.getRequestHeaders().getFirst("X-Native-Token"))) {
                        exchange.sendResponseHeaders(401, -1);
                        exchange.close();
                        return;
                    }
                    nativeInvokeCount.incrementAndGet();
                    if (simulatePermissionDenied.get()) {
                        String denied =
                                """
                                {
                                  "requestId": "req_perm",
                                  "status": "ERROR",
                                  "strategy": "HEADLESS",
                                  "durationMs": 2,
                                  "untrustedData": false,
                                  "result": null,
                                  "evidence": null,
                                  "error": {
                                    "code": "PERMISSION_DENIED",
                                    "message": "Full Disk Access required.",
                                    "retryable": false,
                                    "recoveryHint": "Grant folder permission and resume."
                                  }
                                }
                                """;
                        sendJson(exchange, 200, denied);
                        return;
                    }
                    String ok =
                            """
                            {
                              "requestId": "req_list_1",
                              "status": "OK",
                              "strategy": "HEADLESS",
                              "durationMs": 4,
                              "untrustedData": true,
                              "result": {
                                "entries": [
                                  { "name": "notes.txt", "isDir": false, "sizeBytes": 128 }
                                ],
                                "count": 1
                              },
                              "evidence": {
                                "checkedPath": "/tmp/audit-demo"
                              },
                              "error": null
                            }
                            """;
                    sendJson(exchange, 200, ok);
                });
        stubNativeServer.start();
    }

    @AfterAll
    static void stopStubNativeServer() {
        if (stubNativeServer != null) {
            stubNativeServer.stop(0);
        }
    }

    @DynamicPropertySource
    static void configureNativeClient(DynamicPropertyRegistry registry) {
        int port = stubNativeServer.getAddress().getPort();
        registry.add("orchestrator.native.base-url", () -> "http://127.0.0.1:" + port);
        registry.add("orchestrator.native.token", () -> TEST_NATIVE_TOKEN);
    }

    @BeforeEach
    void resetStubState() {
        simulatePermissionDenied.set(false);
        nativeInvokeCount.set(0);
        packageLoader.loadFromDirectory(
                Path.of("src/test/resources/test-workflows").toAbsolutePath(), null);
    }

    @Test
    void runsFolderAuditThroughApprovalAndVerifyToSucceeded() {
        StartExecutionRequest req =
                new StartExecutionRequest(
                        "approval-smoke",
                        null,
                        Map.of("targetDirectory", "/tmp/audit-demo", "requireConfirmation", true),
                        new InvocationScope(List.of(), List.of("/tmp/audit-demo")),
                        false);

        ExecutionResponse pausedForApproval = runtimeService.startExecution("default", req);
        assertEquals(ExecutionState.AWAITING_APPROVAL, pausedForApproval.state());
        assertNotNull(pausedForApproval.pendingApproval());
        assertEquals(
                "Confirm generating summary for /tmp/audit-demo.",
                pausedForApproval.pendingApproval().prompt());

        // Action journal recorded the completed TOOL step prior to approval.
        List<ActionJournalRecord> journal =
                runtimeService.listJournal("default", pausedForApproval.id());
        assertEquals(1, journal.size());
        assertEquals("native.fs.list@1", journal.getFirst().capabilityId());

        // Cursor-based event replay works before approval.
        List<ExecutionEventRecord> beforeEvents =
                runtimeService.listEvents("default", pausedForApproval.id(), 0);
        assertTrue(beforeEvents.stream().anyMatch(e -> e.type().equals("APPROVAL_REQUIRED")));
        long cursor = beforeEvents.getLast().sequence();

        // Approve -> executes VERIFY -> SUCCEEDED.
        ExecutionResponse completed =
                runtimeService.decideApproval(
                        "default",
                        pausedForApproval.id(),
                        pausedForApproval.pendingApproval().id(),
                        new ApprovalDecisionRequest(ApprovalDecision.APPROVE, "Looks good"));
        assertEquals(ExecutionState.SUCCEEDED, completed.state());
        assertNull(completed.pendingApproval());
        assertNotNull(completed.summary());
        assertNotNull(completed.completedAt());

        List<ExecutionEventRecord> deltaEvents =
                runtimeService.listEvents("default", pausedForApproval.id(), cursor);
        assertTrue(deltaEvents.stream().anyMatch(e -> e.type().equals("APPROVAL_APPROVED")));
        assertTrue(deltaEvents.stream().anyMatch(e -> e.type().equals("VERIFICATION_PASSED")));
        assertTrue(deltaEvents.stream().anyMatch(e -> e.type().equals("EXECUTION_SUCCEEDED")));
    }

    @Test
    void rejectsApprovalAndTransitionsToCancelled() {
        ExecutionResponse waiting =
                runtimeService.startExecution(
                        "default",
                        new StartExecutionRequest(
                                "approval-smoke",
                                null,
                                Map.of("targetDirectory", "/tmp/audit-demo"),
                                new InvocationScope(List.of(), List.of("/tmp/audit-demo")),
                                false));
        assertEquals(ExecutionState.AWAITING_APPROVAL, waiting.state());

        ExecutionResponse cancelled =
                runtimeService.decideApproval(
                        "default",
                        waiting.id(),
                        waiting.pendingApproval().id(),
                        new ApprovalDecisionRequest(ApprovalDecision.REJECT, "Not now"));
        assertEquals(ExecutionState.CANCELLED, cancelled.state());
        assertNotNull(cancelled.completedAt());
    }

    @Test
    void skipsApprovalWhenConditionIsFalse() {
        ExecutionResponse completed =
                runtimeService.startExecution(
                        "default",
                        new StartExecutionRequest(
                                "approval-smoke",
                                null,
                                Map.of(
                                        "targetDirectory",
                                        "/tmp/audit-demo",
                                        "requireConfirmation",
                                        false),
                                new InvocationScope(List.of(), List.of("/tmp/audit-demo")),
                                false));
        assertEquals(ExecutionState.SUCCEEDED, completed.state());
        assertEquals(1, nativeInvokeCount.get());
    }

    @Test
    void failsCleanlyInValidatingForInvalidInputsAndBlocksOutOfScopePaths() {
        ExecutionResponse invalid =
                runtimeService.startExecution(
                        "default",
                        new StartExecutionRequest(
                                "approval-smoke", null, Map.of(), InvocationScope.empty(), false));
        assertEquals(ExecutionState.FAILED, invalid.state());
        assertEquals("INVALID_INPUT", invalid.error().get("code"));

        assertThrows(
                CapabilityPolicyValidator.PolicyViolationException.class,
                () ->
                        runtimeService.startExecution(
                                "default",
                                new StartExecutionRequest(
                                        "approval-smoke",
                                        null,
                                        Map.of("targetDirectory", "/etc/secrets"),
                                        new InvocationScope(List.of(), List.of("/tmp/audit-demo")),
                                        false)));
    }

    @Test
    void suspendsOnPermissionDeniedAndResumesCleanly() {
        simulatePermissionDenied.set(true);
        ExecutionResponse awaitingPerm =
                runtimeService.startExecution(
                        "default",
                        new StartExecutionRequest(
                                "approval-smoke",
                                null,
                                Map.of(
                                        "targetDirectory",
                                        "/tmp/audit-demo",
                                        "requireConfirmation",
                                        false),
                                new InvocationScope(List.of(), List.of("/tmp/audit-demo")),
                                false));
        assertEquals(ExecutionState.AWAITING_PERMISSION, awaitingPerm.state());
        assertEquals("list_entries", awaitingPerm.currentStepId());

        // Grant permission and resume -> re-validates and succeeds.
        simulatePermissionDenied.set(false);
        ExecutionResponse resumed = runtimeService.resumeExecution("default", awaitingPerm.id());
        assertEquals(ExecutionState.SUCCEEDED, resumed.state());
    }

    @Test
    void recoversInterruptedRunningExecutionOnStartupAndResumesFromCheckpoint() {
        Instant now = Instant.now();
        // Simulate a JVM crash right after list_entries was checkpointed while state was RUNNING.
        ExecutionRecord crashed =
                new ExecutionRecord(
                        "exec_crashed_1",
                        "default",
                        "approval-smoke",
                        "1.0.0",
                        ExecutionState.RUNNING,
                        Map.of("targetDirectory", "/tmp/audit-demo", "requireConfirmation", false),
                        new InvocationScope(List.of(), List.of("/tmp/audit-demo")),
                        false,
                        "verify_entries",
                        Map.of(
                                "executedStepCount",
                                2,
                                "steps",
                                Map.of(
                                        "list_entries",
                                        Map.of(
                                                "result",
                                                Map.of(
                                                        "entries",
                                                        List.of(Map.of("name", "a.txt")))))),
                        null,
                        null,
                        now,
                        now,
                        null);
        executionRepository.insert(crashed);

        int recoveredCount = recoveryService.recoverInterruptedExecutions();
        assertEquals(1, recoveredCount);

        ExecutionResponse paused = runtimeService.getExecution("default", "exec_crashed_1");
        assertEquals(ExecutionState.PAUSED, paused.state());
        List<ExecutionEventRecord> events =
                runtimeService.listEvents("default", "exec_crashed_1", 0);
        assertTrue(events.stream().anyMatch(e -> e.type().equals("EXECUTION_RECOVERED_PAUSED")));

        // Resuming executes only verify_entries (does NOT re-run native.fs.list@1!).
        ExecutionResponse resumed = runtimeService.resumeExecution("default", "exec_crashed_1");
        assertEquals(ExecutionState.SUCCEEDED, resumed.state());
        assertEquals(0, nativeInvokeCount.get());
    }

    @Test
    void pausesAndCancelsWaitingExecutionCleanly() {
        ExecutionResponse waiting =
                runtimeService.startExecution(
                        "default",
                        new StartExecutionRequest(
                                "approval-smoke",
                                null,
                                Map.of(
                                        "targetDirectory",
                                        "/tmp/audit-demo",
                                        "requireConfirmation",
                                        true),
                                new InvocationScope(List.of(), List.of("/tmp/audit-demo")),
                                false));
        assertEquals(ExecutionState.AWAITING_APPROVAL, waiting.state());

        ExecutionResponse paused = runtimeService.pauseExecution("default", waiting.id());
        assertEquals(ExecutionState.PAUSED, paused.state());

        ExecutionResponse cancelled = runtimeService.cancelExecution("default", waiting.id());
        assertEquals(ExecutionState.CANCELLED, cancelled.state());
        assertNotNull(cancelled.completedAt());

        List<ExecutionEventRecord> events = runtimeService.listEvents("default", waiting.id(), 0);
        assertTrue(events.stream().anyMatch(e -> e.type().equals("EXECUTION_PAUSED")));
        assertTrue(events.stream().anyMatch(e -> e.type().equals("EXECUTION_CANCELLED")));
    }

    @Test
    void failsReservedLlmStepWithModelNotConfigured(@TempDir Path dir) throws IOException {
        Path llmDir = dir.resolve("llm-reserved");
        Files.createDirectories(llmDir);
        Files.writeString(
                llmDir.resolve("workflow.json"),
                """
                {
                  "schemaVersion": "1.0",
                  "id": "llm-reserved",
                  "version": "1.0.0",
                  "name": "Reserved LLM Test",
                  "executionMode": "AI_POWERED",
                  "connectivity": "ONLINE_REQUIRED",
                  "reversibility": "REVERSIBLE",
                  "requiredCapabilities": [],
                  "steps": [
                    {
                      "id": "reason",
                      "type": "LLM",
                      "prompt": "Summarize files"
                    }
                  ]
                }
                """);
        assertEquals(1, packageLoader.loadFromDirectory(dir, null));

        ExecutionResponse failed =
                runtimeService.startExecution(
                        "default",
                        new StartExecutionRequest(
                                "llm-reserved", null, Map.of(), InvocationScope.empty(), false));
        assertEquals(ExecutionState.FAILED, failed.state());
        assertEquals("MODEL_NOT_CONFIGURED", failed.error().get("code"));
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
