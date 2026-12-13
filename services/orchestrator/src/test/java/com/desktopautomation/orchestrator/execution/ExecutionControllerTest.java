package com.desktopautomation.orchestrator.execution;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.desktopautomation.orchestrator.platform.profile.ProfileRepository;
import com.desktopautomation.orchestrator.platform.profile.ProfileResolver;
import com.desktopautomation.orchestrator.platform.security.LocalBoundaryFilter;
import com.desktopautomation.orchestrator.workflow.domain.WorkflowPackageLoader;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(
        properties = {
            "orchestrator.security.require-session-token=true",
            "orchestrator.security.session-token=test-session-token"
        })
@AutoConfigureMockMvc
class ExecutionControllerTest {

    private static final String NATIVE_TOKEN = "controller-test-native-token";
    private static HttpServer stubNativeServer;

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private ProfileRepository profileRepository;
    @Autowired private WorkflowPackageLoader packageLoader;

    @BeforeAll
    static void startStubServer() throws IOException {
        stubNativeServer =
                HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        stubNativeServer.createContext(
                "/native/v1/capabilities",
                exchange ->
                        sendJson(
                                exchange,
                                200,
                                """
                                {
                                  "capabilities": [
                                    {
                                      "id": "native.fs.list@1",
                                      "strategy": "HEADLESS",
                                      "requiresControlLock": false,
                                      "effectClass": "READ",
                                      "description": "List directory"
                                    }
                                  ]
                                }
                                """));
        stubNativeServer.createContext(
                "/native/v1/capabilities/invoke",
                exchange ->
                        sendJson(
                                exchange,
                                200,
                                """
                                {
                                  "requestId": "req_api_1",
                                  "status": "OK",
                                  "strategy": "HEADLESS",
                                  "durationMs": 3,
                                  "untrustedData": true,
                                  "result": { "entries": [{ "name": "readme.md" }] },
                                  "evidence": { "entryCount": 1 },
                                  "error": null
                                }
                                """));
        stubNativeServer.start();
    }

    @AfterAll
    static void stopStubServer() {
        if (stubNativeServer != null) {
            stubNativeServer.stop(0);
        }
    }

    @DynamicPropertySource
    static void configureNative(DynamicPropertyRegistry registry) {
        int port = stubNativeServer.getAddress().getPort();
        registry.add("orchestrator.native.base-url", () -> "http://127.0.0.1:" + port);
        registry.add("orchestrator.native.token", () -> NATIVE_TOKEN);
    }

    @Test
    void rejectsUnauthenticatedRequests() throws Exception {
        mockMvc.perform(get("/api/v1/workflows")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/executions")).andExpect(status().isUnauthorized());
    }

    @Test
    void enforcesWorkflowDiscoveryApprovalFlowAndCrossProfileIsolation() throws Exception {
        profileRepository.create("work", "Work Profile", false);
        packageLoader.loadFromDirectory(
                Path.of("src/test/resources/test-workflows").toAbsolutePath(), null);

        mockMvc.perform(
                        get("/api/v1/workflows")
                                .header(
                                        LocalBoundaryFilter.SESSION_TOKEN_HEADER,
                                        "test-session-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == 'folder-audit')]").exists());

        // Start execution under default profile -> suspends at AWAITING_APPROVAL.
        MvcResult createResult =
                mockMvc.perform(
                                post("/api/v1/executions")
                                        .header(
                                                LocalBoundaryFilter.SESSION_TOKEN_HEADER,
                                                "test-session-token")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {
                                                  "workflowId": "approval-smoke",
                                                  "inputs": {
                                                    "targetDirectory": "/tmp/audit-api",
                                                    "requireConfirmation": true
                                                  },
                                                  "grantedScope": {
                                                    "allowedPaths": ["/tmp/audit-api"],
                                                    "allowedAppBundleIds": []
                                                  },
                                                  "allowVisualControl": false
                                                }
                                                """))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.state").value("AWAITING_APPROVAL"))
                        .andExpect(jsonPath("$.profileId").value("default"))
                        .andExpect(jsonPath("$.pendingApproval.id").isNotEmpty())
                        .andReturn();

        JsonNode createdJson =
                objectMapper.readTree(createResult.getResponse().getContentAsString());
        String executionId = createdJson.get("id").asString();
        String approvalId = createdJson.get("pendingApproval").get("id").asString();

        // Tenant isolation: 'work' profile cannot see, approve, pause, or inspect default's run.
        mockMvc.perform(
                        get("/api/v1/executions/" + executionId)
                                .header(
                                        LocalBoundaryFilter.SESSION_TOKEN_HEADER,
                                        "test-session-token")
                                .header(ProfileResolver.PROFILE_ID_HEADER, "work"))
                .andExpect(status().isNotFound());

        mockMvc.perform(
                        get("/api/v1/executions")
                                .header(
                                        LocalBoundaryFilter.SESSION_TOKEN_HEADER,
                                        "test-session-token")
                                .header(ProfileResolver.PROFILE_ID_HEADER, "work"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        mockMvc.perform(
                        post("/api/v1/executions/" + executionId + "/approvals/" + approvalId)
                                .header(
                                        LocalBoundaryFilter.SESSION_TOKEN_HEADER,
                                        "test-session-token")
                                .header(ProfileResolver.PROFILE_ID_HEADER, "work")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"decision\":\"APPROVE\"}"))
                .andExpect(status().isNotFound());

        // Approve under default profile -> SUCCEEDED.
        mockMvc.perform(
                        post("/api/v1/executions/" + executionId + "/approvals/" + approvalId)
                                .header(
                                        LocalBoundaryFilter.SESSION_TOKEN_HEADER,
                                        "test-session-token")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"decision\":\"APPROVE\",\"note\":\"Approved\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("SUCCEEDED"));

        // Invalid transition on terminal execution -> 409 CONFLICT.
        mockMvc.perform(
                        post("/api/v1/executions/" + executionId + "/resume")
                                .header(
                                        LocalBoundaryFilter.SESSION_TOKEN_HEADER,
                                        "test-session-token"))
                .andExpect(status().isConflict());

        // Out-of-scope filesystem grant -> 403 POLICY_DENIED.
        mockMvc.perform(
                        post("/api/v1/executions")
                                .header(
                                        LocalBoundaryFilter.SESSION_TOKEN_HEADER,
                                        "test-session-token")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "workflowId": "approval-smoke",
                                          "inputs": { "targetDirectory": "/tmp/audit-api" },
                                          "grantedScope": { "allowedPaths": [], "allowedAppBundleIds": [] },
                                          "allowVisualControl": false
                                        }
                                        """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("POLICY_DENIED"));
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
