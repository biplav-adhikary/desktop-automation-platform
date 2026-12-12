package com.desktopautomation.orchestrator.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.desktopautomation.orchestrator.engine.domain.ActionVerifier;
import com.desktopautomation.orchestrator.engine.domain.CapabilityPolicyValidator;
import com.desktopautomation.orchestrator.engine.domain.CapabilityPolicyValidator.PolicyViolationException;
import com.desktopautomation.orchestrator.engine.domain.DesktopExecutionEngine;
import com.desktopautomation.orchestrator.engine.domain.ExecutionEvent;
import com.desktopautomation.orchestrator.engine.domain.ExecutionEventHub;
import com.desktopautomation.orchestrator.engine.domain.InteractionConstraints;
import com.desktopautomation.orchestrator.platform.nativeclient.CapabilityDescriptor;
import com.desktopautomation.orchestrator.platform.nativeclient.CapabilityInvokeResponse;
import com.desktopautomation.orchestrator.platform.nativeclient.EffectClass;
import com.desktopautomation.orchestrator.platform.nativeclient.ExecutionStrategy;
import com.desktopautomation.orchestrator.platform.nativeclient.InvocationScope;
import com.desktopautomation.orchestrator.platform.nativeclient.NativeCapabilityClient;
import com.desktopautomation.orchestrator.platform.nativeclient.NativeClientProperties;
import com.desktopautomation.orchestrator.platform.nativeclient.ResponseStatus;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class DesktopExecutionEngineTest {

    private HttpServer server;
    private List<String> invokedCapabilities;
    private AtomicInteger findAttempts;
    private DesktopExecutionEngine engine;
    private ExecutionEventHub eventHub;

    @BeforeEach
    void setUp() throws IOException {
        invokedCapabilities = new ArrayList<>();
        findAttempts = new AtomicInteger(0);
        ObjectMapper objectMapper = new ObjectMapper();
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext(
                "/native/v1/capabilities/invoke",
                exchange -> {
                    String token =
                            exchange.getRequestHeaders()
                                    .getFirst(NativeCapabilityClient.NATIVE_TOKEN_HEADER);
                    if (!"test-native-token".equals(token)) {
                        exchange.sendResponseHeaders(401, -1);
                        exchange.close();
                        return;
                    }
                    String body =
                            new String(
                                    exchange.getRequestBody().readAllBytes(),
                                    StandardCharsets.UTF_8);
                    Map<?, ?> reqMap = objectMapper.readValue(body, Map.class);
                    String capId = String.valueOf(reqMap.get("capabilityId"));
                    invokedCapabilities.add(capId);

                    String respJson =
                            switch (capId) {
                                case "native.control_lock.acquire@1" ->
                                        """
                                        {"requestId":"r1","status":"OK","strategy":"VISUAL","durationMs":1,"untrustedData":false,"result":{"leaseId":"lease_123"}}
                                        """;
                                case "native.control_lock.release@1" ->
                                        """
                                        {"requestId":"r3","status":"OK","strategy":"VISUAL","durationMs":1,"untrustedData":false,"result":{"released":true}}
                                        """;
                                case "native.ax.find@1" -> {
                                    if (findAttempts.incrementAndGet() == 1) {
                                        yield """
                                        {"requestId":"r-find-1","status":"ERROR","strategy":"ACCESSIBILITY","durationMs":1,"untrustedData":false,"error":{"code":"ELEMENT_NOT_FOUND","message":"Not yet rendered","retryable":true}}
                                        """;
                                    }
                                    yield """
                                    {"requestId":"r-find-2","status":"OK","strategy":"ACCESSIBILITY","durationMs":1,"untrustedData":true,"result":{"elements":[{"role":"AXButton"}]}}
                                    """;
                                }
                                default ->
                                        """
                                        {"requestId":"r2","status":"OK","strategy":"VISUAL","durationMs":2,"untrustedData":false,"result":{"performed":true},"evidence":{"verified":true}}
                                        """;
                            };
                    byte[] bytes = respJson.getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().add("Content-Type", "application/json");
                    exchange.sendResponseHeaders(200, bytes.length);
                    try (OutputStream os = exchange.getResponseBody()) {
                        os.write(bytes);
                    }
                });
        server.start();

        String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
        NativeCapabilityClient client =
                new NativeCapabilityClient(
                        new NativeClientProperties(baseUrl, "test-native-token", 1000, 3000),
                        objectMapper);
        eventHub = new ExecutionEventHub();
        engine =
                new DesktopExecutionEngine(
                        client, new CapabilityPolicyValidator(), new ActionVerifier(), eventHub);
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void acquiresAndAlwaysReleasesControlLockForVisualStep() {
        CapabilityDescriptor clickDescriptor =
                new CapabilityDescriptor(
                        "native.input.click@1",
                        ExecutionStrategy.VISUAL,
                        true,
                        EffectClass.ACT,
                        "Click");

        InteractionConstraints constraints =
                new InteractionConstraints(
                        Set.of(ExecutionStrategy.VISUAL), true, List.of(), List.of());

        CapabilityInvokeResponse response =
                engine.executeStep(
                        "exec-1",
                        clickDescriptor,
                        Set.of("native.input.click@1"),
                        constraints,
                        InvocationScope.empty(),
                        Map.of("x", 100.0, "y", 200.0),
                        "Click save button",
                        ev -> Boolean.TRUE.equals(ev.get("verified")));

        assertThat(response.status()).isEqualTo(ResponseStatus.OK);
        assertThat(invokedCapabilities)
                .containsExactly(
                        "native.control_lock.acquire@1",
                        "native.input.click@1",
                        "native.control_lock.release@1");
        assertThat(eventHub.recentEvents(0))
                .extracting(ExecutionEvent::type)
                .containsExactly(
                        "CONTROL_LOCK_ACQUIRED",
                        "STEP_STARTED",
                        "STEP_SUCCEEDED",
                        "CONTROL_LOCK_RELEASED");
    }

    @Test
    void retriesTransientRetryableReadFailureOnceAndSucceeds() {
        CapabilityDescriptor findDescriptor =
                new CapabilityDescriptor(
                        "native.ax.find@1",
                        ExecutionStrategy.ACCESSIBILITY,
                        false,
                        EffectClass.READ,
                        "Find element");

        CapabilityInvokeResponse response =
                engine.executeStep(
                        "exec-retry",
                        findDescriptor,
                        Set.of("native.ax.find@1"),
                        InteractionConstraints.permissiveNonVisual(),
                        InvocationScope.empty(),
                        Map.of("role", "AXButton"),
                        null,
                        null);

        assertThat(response.status()).isEqualTo(ResponseStatus.OK);
        assertThat(findAttempts.get()).isEqualTo(2);
        assertThat(eventHub.recentEvents(0))
                .extracting(ExecutionEvent::type)
                .containsExactly("STEP_STARTED", "STEP_RETRYING", "STEP_SUCCEEDED");
    }

    @Test
    void rejectsUndeclaredCapabilityBeforeInvokingNativeServer() {
        CapabilityDescriptor clickDescriptor =
                new CapabilityDescriptor(
                        "native.input.click@1",
                        ExecutionStrategy.VISUAL,
                        true,
                        EffectClass.ACT,
                        "Click");

        assertThatThrownBy(() ->
                        engine.executeStep(
                                "exec-2",
                                clickDescriptor,
                                Set.of("native.ax.press@1"),
                                new InteractionConstraints(
                                        Set.of(ExecutionStrategy.VISUAL),
                                        true,
                                        List.of(),
                                        List.of()),
                                InvocationScope.empty(),
                                Map.of(),
                                "Should fail policy",
                                null))
                .isInstanceOf(PolicyViolationException.class);
        assertThat(invokedCapabilities).isEmpty();
    }
}
