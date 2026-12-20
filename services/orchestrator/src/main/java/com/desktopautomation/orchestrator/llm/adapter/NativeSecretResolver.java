package com.desktopautomation.orchestrator.llm.adapter;

import com.desktopautomation.orchestrator.llm.domain.SecretResolverPort;
import com.desktopautomation.orchestrator.platform.nativeclient.NativeCapabilityClient;
import com.desktopautomation.orchestrator.platform.nativeclient.NativeClientProperties;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * Resolves BYO LLM API keys on demand over the authenticated loopback native channel ({@code
 * X-Native-Token}). Never caches or logs secret material.
 */
@Service
public class NativeSecretResolver implements SecretResolverPort {

    private final NativeClientProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public NativeSecretResolver(NativeClientProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.httpClient =
                HttpClient.newBuilder()
                        .connectTimeout(Duration.ofMillis(properties.connectTimeoutMs()))
                        .build();
    }

    @Override
    public Optional<String> resolveSecret(String secretRef) {
        if (secretRef == null || secretRef.isBlank() || !properties.isConfigured()) {
            return Optional.empty();
        }
        URI uri = resolveLoopbackUri("/native/v1/secrets/resolve");
        String body = objectMapper.writeValueAsString(Map.of("secretRef", secretRef));
        HttpRequest request =
                HttpRequest.newBuilder(uri)
                        .timeout(Duration.ofMillis(properties.requestTimeoutMs()))
                        .header(NativeCapabilityClient.NATIVE_TOKEN_HEADER, properties.token())
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .build();

        HttpResponse<String> response = send(request);
        if (response.statusCode() == 403) {
            throw new com.desktopautomation.orchestrator.llm.domain.ModelGatewayException(
                    com.desktopautomation.orchestrator.llm.domain.ModelErrorCode.MODEL_AUTH_FAILED,
                    "Biometric or OS credential vault authorization was canceled or denied.",
                    true,
                    "Approve Touch ID, Windows Hello, or your device password when prompted to"
                            + " unlock your API key.");
        }
        if (response.statusCode() != 200) {
            throw new IllegalStateException(
                    "Native secret resolution failed with HTTP " + response.statusCode());
        }

        SecretResolveEnvelope envelope =
                objectMapper.readValue(response.body(), SecretResolveEnvelope.class);
        if (envelope == null || !envelope.present() || envelope.value() == null) {
            return Optional.empty();
        }
        return Optional.of(envelope.value());
    }

    @Override
    public Map<String, Boolean> checkSecretStatuses(List<String> secretRefs) {
        if (secretRefs == null || secretRefs.isEmpty() || !properties.isConfigured()) {
            return Map.of();
        }
        List<String> cleanRefs =
                secretRefs.stream().filter(r -> r != null && !r.isBlank()).distinct().toList();
        if (cleanRefs.isEmpty()) {
            return Map.of();
        }

        URI uri = resolveLoopbackUri("/native/v1/secrets/status");
        String body = objectMapper.writeValueAsString(Map.of("secretRefs", cleanRefs));
        HttpRequest request =
                HttpRequest.newBuilder(uri)
                        .timeout(Duration.ofMillis(properties.requestTimeoutMs()))
                        .header(NativeCapabilityClient.NATIVE_TOKEN_HEADER, properties.token())
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .build();

        try {
            HttpResponse<String> response = send(request);
            if (response.statusCode() != 200) {
                return Map.of();
            }
            Map<String, Object> raw =
                    objectMapper.readValue(
                            response.body(), new TypeReference<Map<String, Object>>() {});
            Object statusesObj = raw.get("statuses");
            if (!(statusesObj instanceof Map<?, ?> statusMap)) {
                return Map.of();
            }
            Map<String, Boolean> result = new LinkedHashMap<>();
            statusMap.forEach((k, v) -> result.put(String.valueOf(k), Boolean.TRUE.equals(v)));
            return Map.copyOf(result);
        } catch (RuntimeException ex) {
            return Map.of();
        }
    }

    private URI resolveLoopbackUri(String path) {
        URI base = URI.create(properties.baseUrl());
        String host = base.getHost();
        if (!"127.0.0.1".equals(host) && !"localhost".equalsIgnoreCase(host)) {
            throw new IllegalStateException(
                    "Refusing to resolve secrets from non-loopback host: " + host);
        }
        return base.resolve(path);
    }

    private HttpResponse<String> send(HttpRequest request) {
        try {
            return httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException ex) {
            throw new IllegalStateException(
                    "Unable to reach local native secret server: " + ex.getMessage(), ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while contacting native secret server.");
        }
    }

    private record SecretResolveEnvelope(boolean present, String value) {}
}
