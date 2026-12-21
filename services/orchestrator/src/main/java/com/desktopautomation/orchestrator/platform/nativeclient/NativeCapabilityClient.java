package com.desktopautomation.orchestrator.platform.nativeclient;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/** Authenticated loopback HTTP/JSON client for invoking the Rust native capability server. */
@Service
public class NativeCapabilityClient {

    public static final String NATIVE_TOKEN_HEADER = "X-Native-Token";

    private final NativeClientProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    @Autowired
    public NativeCapabilityClient(NativeClientProperties properties, ObjectMapper objectMapper) {
        this(
                properties,
                objectMapper,
                HttpClient.newBuilder()
                        .connectTimeout(Duration.ofMillis(properties.connectTimeoutMs()))
                        .build());
    }

    NativeCapabilityClient(
            NativeClientProperties properties, ObjectMapper objectMapper, HttpClient httpClient) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.httpClient = httpClient;
    }

    public boolean isConfigured() {
        return properties.isConfigured();
    }

    public List<CapabilityDescriptor> listCapabilities() {
        if (!properties.isConfigured()) {
            return List.of();
        }
        URI uri = resolveLoopbackUri("/native/v1/capabilities");
        HttpRequest request =
                HttpRequest.newBuilder(uri)
                        .timeout(Duration.ofMillis(properties.requestTimeoutMs()))
                        .header(NATIVE_TOKEN_HEADER, properties.token())
                        .GET()
                        .build();

        HttpResponse<String> response = send(request);
        if (response.statusCode() != 200) {
            throw new IllegalStateException(
                    "Native capability catalog request failed with HTTP " + response.statusCode());
        }
        CapabilityCatalogEnvelope envelope =
                objectMapper.readValue(
                        response.body(), new TypeReference<CapabilityCatalogEnvelope>() {});
        return envelope.capabilities() == null ? List.of() : envelope.capabilities();
    }

    public CapabilityInvokeResponse invoke(CapabilityInvokeRequest payload) {
        if (!properties.isConfigured()) {
            return new CapabilityInvokeResponse(
                    payload.requestId(),
                    ResponseStatus.ERROR,
                    ExecutionStrategy.OBSERVATION,
                    0L,
                    false,
                    null,
                    null,
                    new CapabilityError(
                            CapabilityErrorCode.INTERNAL_ERROR,
                            "Native capability server connection is not configured.",
                            false,
                            "Launch the orchestrator via Tauri or set ORCHESTRATOR_NATIVE_URL and"
                                    + " ORCHESTRATOR_NATIVE_TOKEN."));
        }

        URI uri = resolveLoopbackUri("/native/v1/capabilities/invoke");
        String jsonBody = objectMapper.writeValueAsString(payload);
        long effectiveTimeoutMs =
                payload.timeoutMs() == null
                        ? properties.requestTimeoutMs()
                        : Math.max(properties.requestTimeoutMs(), payload.timeoutMs() + 5_000L);
        HttpRequest request =
                HttpRequest.newBuilder(uri)
                        .timeout(Duration.ofMillis(effectiveTimeoutMs))
                        .header("Content-Type", "application/json")
                        .header(NATIVE_TOKEN_HEADER, properties.token())
                        .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                        .build();

        HttpResponse<String> response = send(request);
        if (response.statusCode() == 401 || response.statusCode() == 403) {
            return new CapabilityInvokeResponse(
                    payload.requestId(),
                    ResponseStatus.ERROR,
                    ExecutionStrategy.OBSERVATION,
                    0L,
                    false,
                    null,
                    null,
                    new CapabilityError(
                            CapabilityErrorCode.UNAUTHORIZED,
                            "Native capability server rejected authentication.",
                            false,
                            null));
        }

        if (response.statusCode() >= 400) {
            CapabilityError err =
                    tryParseError(response.body())
                            .orElse(
                                    new CapabilityError(
                                            CapabilityErrorCode.INTERNAL_ERROR,
                                            "Native server returned HTTP " + response.statusCode(),
                                            false,
                                            null));
            return new CapabilityInvokeResponse(
                    payload.requestId(),
                    ResponseStatus.ERROR,
                    ExecutionStrategy.OBSERVATION,
                    0L,
                    false,
                    null,
                    null,
                    err);
        }

        return objectMapper.readValue(response.body(), CapabilityInvokeResponse.class);
    }

    private URI resolveLoopbackUri(String path) {
        URI base = URI.create(properties.baseUrl().trim());
        if (!"http".equalsIgnoreCase(base.getScheme())) {
            throw new IllegalStateException(
                    "ORCHESTRATOR_NATIVE_URL must use http:// on loopback.");
        }
        String host = base.getHost();
        if (host == null
                || (!host.equals("127.0.0.1")
                        && !host.equals("localhost")
                        && !host.equals("::1"))) {
            throw new IllegalStateException(
                    "ORCHESTRATOR_NATIVE_URL must target a loopback address.");
        }
        return base.resolve(path);
    }

    private HttpResponse<String> send(HttpRequest request) {
        try {
            return httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(
                    "Interrupted while calling native capability server.", ex);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to contact native capability server.", ex);
        }
    }

    private java.util.Optional<CapabilityError> tryParseError(String body) {
        if (body == null || body.isBlank()) {
            return java.util.Optional.empty();
        }
        try {
            return java.util.Optional.ofNullable(
                    objectMapper.readValue(body, CapabilityError.class));
        } catch (RuntimeException ex) {
            return java.util.Optional.empty();
        }
    }

    private record CapabilityCatalogEnvelope(List<CapabilityDescriptor> capabilities) {}
}
