package com.desktopautomation.orchestrator.llm.adapter;

import com.desktopautomation.orchestrator.llm.domain.ModelCatalog;
import com.desktopautomation.orchestrator.llm.domain.ModelConfigService;
import com.desktopautomation.orchestrator.llm.domain.ModelConnectionTestResult;
import com.desktopautomation.orchestrator.llm.domain.ModelErrorCode;
import com.desktopautomation.orchestrator.llm.domain.ModelGateway;
import com.desktopautomation.orchestrator.llm.domain.ModelGatewayException;
import com.desktopautomation.orchestrator.llm.domain.ModelLocality;
import com.desktopautomation.orchestrator.llm.domain.ModelRequest;
import com.desktopautomation.orchestrator.llm.domain.ModelResponse;
import com.desktopautomation.orchestrator.llm.domain.ProviderDescriptor;
import com.desktopautomation.orchestrator.llm.domain.SecretResolverPort;
import com.desktopautomation.orchestrator.llm.persistence.ModelProviderConfigRecord;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.request.ResponseFormat;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.googleai.GoogleAiGeminiChatModel;
import dev.langchain4j.model.ollama.OllamaChatModel;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.model.output.TokenUsage;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * LangChain4j adapter implementing the framework-neutral {@link ModelGateway} contract.
 *
 * <p>All {@code dev.langchain4j.*} imports remain isolated inside this adapter package so core
 * orchestration, persistence, and workflow definitions stay provider- and framework-independent.
 */
@Service
public class LangChain4jModelGateway implements ModelGateway {

    private static final Logger log = LoggerFactory.getLogger(LangChain4jModelGateway.class);

    private final ModelCatalog catalog;
    private final ModelConfigService configService;
    private final SecretResolverPort secretResolver;
    private final ObjectMapper objectMapper;

    public LangChain4jModelGateway(
            ModelCatalog catalog,
            ModelConfigService configService,
            SecretResolverPort secretResolver,
            ObjectMapper objectMapper) {
        this.catalog = catalog;
        this.configService = configService;
        this.secretResolver = secretResolver;
        this.objectMapper = objectMapper;
    }

    @Override
    public ModelResponse generateStructured(String profileId, ModelRequest request) {
        ModelProviderConfigRecord config =
                configService
                        .findActiveRecord(profileId)
                        .orElseThrow(() ->
                                new ModelGatewayException(
                                        ModelErrorCode.MODEL_NOT_CONFIGURED,
                                        "No active AI model provider is configured.",
                                        false,
                                        "Open Settings -> AI Model Providers to configure"
                                                + " Google Gemini, OpenAI, or Ollama."));

        ProviderDescriptor provider =
                catalog.findProvider(config.providerId())
                        .orElseThrow(() ->
                                new ModelGatewayException(
                                        ModelErrorCode.MODEL_NOT_CONFIGURED,
                                        "Configured provider '"
                                                + config.providerId()
                                                + "' is not supported.",
                                        false,
                                        "Select a supported provider in Settings."));

        if (provider.locality() == ModelLocality.CLOUD && config.privacyAcknowledgedAt() == null) {
            throw new ModelGatewayException(
                    ModelErrorCode.PRIVACY_CONSENT_REQUIRED,
                    "Outbound cloud privacy consent has not been recorded for '"
                            + provider.displayName()
                            + "'.",
                    false,
                    "Review and accept the outbound data disclosure in Settings -> AI Model"
                            + " Providers.");
        }

        String apiKey = resolveApiKeyIfRequired(provider, config.secretRef());
        ChatModel chatModel =
                buildChatModel(
                        provider,
                        config.modelId(),
                        config.baseUrl(),
                        apiKey,
                        request.temperature(),
                        request.maxOutputTokens(),
                        request.timeoutSeconds());

        List<ChatMessage> messages = new ArrayList<>();
        if (request.systemPrompt() != null && !request.systemPrompt().isBlank()) {
            messages.add(SystemMessage.from(request.systemPrompt()));
        }
        messages.add(UserMessage.from(request.userPrompt()));

        long started = System.nanoTime();
        ChatResponse response = invokeWithRateLimitHandling(chatModel, messages, provider, true);
        String rawText =
                response.aiMessage() == null || response.aiMessage().text() == null
                        ? ""
                        : response.aiMessage().text();

        Map<String, Object> parsed = tryParseJsonObject(rawText);
        if (parsed == null) {
            // Bounded single repair attempt when model emits non-JSON prose or malformed JSON.
            List<ChatMessage> repairMessages = new ArrayList<>(messages);
            repairMessages.add(
                    UserMessage.from(
                            "Your previous response was not valid JSON. Return ONLY a single valid"
                                    + " JSON object matching the requested schema, with no markdown"
                                    + " fences or extra commentary."));
            response = invokeWithRateLimitHandling(chatModel, repairMessages, provider, false);
            rawText =
                    response.aiMessage() == null || response.aiMessage().text() == null
                            ? ""
                            : response.aiMessage().text();
            parsed = tryParseJsonObject(rawText);
        }

        if (parsed == null) {
            throw new ModelGatewayException(
                    ModelErrorCode.MODEL_INVALID_OUTPUT,
                    "The model returned an invalid structured JSON response.",
                    true,
                    "Retry the workflow or switch to a recommended model with strong structured"
                            + " output support.");
        }

        long latencyMs = (System.nanoTime() - started) / 1_000_000L;
        TokenUsage usage = response.tokenUsage();
        Integer inputTokens = usage == null ? null : usage.inputTokenCount();
        Integer outputTokens = usage == null ? null : usage.outputTokenCount();

        log.info(
                "LLM structured call succeeded: provider={}, model={}, locality={}, latencyMs={},"
                        + " inputTokens={}, outputTokens={}",
                provider.providerId(),
                config.modelId(),
                provider.locality(),
                latencyMs,
                inputTokens,
                outputTokens);

        return new ModelResponse(
                provider.providerId(),
                config.modelId(),
                provider.locality(),
                rawText,
                parsed,
                inputTokens,
                outputTokens,
                latencyMs);
    }

    @Override
    public ModelConnectionTestResult testConnection(
            String profileId, String providerId, String modelId, String baseUrl) {
        String normalizedProvider = providerId.trim().toLowerCase(Locale.ROOT);
        Optional<ProviderDescriptor> providerOpt = catalog.findProvider(normalizedProvider);
        if (providerOpt.isEmpty()) {
            return new ModelConnectionTestResult(
                    false,
                    normalizedProvider,
                    modelId,
                    ModelLocality.CLOUD,
                    0L,
                    ModelErrorCode.MODEL_NOT_CONFIGURED.name(),
                    "Unsupported provider: '" + normalizedProvider + "'.",
                    "Choose Google Gemini, OpenAI, or Ollama.");
        }

        ProviderDescriptor provider = providerOpt.get();
        Optional<ModelProviderConfigRecord> saved =
                configService.findProviderRecord(profileId, normalizedProvider);

        String effectiveModel =
                modelId != null && !modelId.isBlank()
                        ? modelId.trim()
                        : saved.map(ModelProviderConfigRecord::modelId)
                                .orElseGet(() ->
                                        provider.models().isEmpty()
                                                ? ""
                                                : provider.models().getFirst().modelId());
        String effectiveBaseUrl =
                baseUrl != null && !baseUrl.isBlank()
                        ? baseUrl.trim()
                        : saved.map(ModelProviderConfigRecord::baseUrl)
                                .orElse(provider.defaultBaseUrl());
        String secretRef =
                provider.requiresApiKey()
                        ? saved.map(ModelProviderConfigRecord::secretRef)
                                .orElse(
                                        ModelConfigService.canonicalSecretRef(
                                                profileId, normalizedProvider))
                        : null;

        long started = System.nanoTime();
        try {
            String apiKey = resolveApiKeyIfRequired(provider, secretRef);
            ChatModel chatModel =
                    buildChatModel(provider, effectiveModel, effectiveBaseUrl, apiKey, 0.0, 64, 20);
            List<ChatMessage> ping =
                    List.of(
                            SystemMessage.from("Return only compact JSON."),
                            UserMessage.from("Reply with exactly: {\"ok\":true}"));
            invokeWithRateLimitHandling(chatModel, ping, provider, false);
            long latencyMs = (System.nanoTime() - started) / 1_000_000L;
            return new ModelConnectionTestResult(
                    true,
                    provider.providerId(),
                    effectiveModel,
                    provider.locality(),
                    latencyMs,
                    null,
                    "Connected to " + provider.displayName() + " (" + effectiveModel + ").",
                    null);
        } catch (ModelGatewayException ex) {
            long latencyMs = (System.nanoTime() - started) / 1_000_000L;
            return new ModelConnectionTestResult(
                    false,
                    provider.providerId(),
                    effectiveModel,
                    provider.locality(),
                    latencyMs,
                    ex.errorCode().name(),
                    ex.getMessage(),
                    ex.recoveryHint());
        }
    }

    private String resolveApiKeyIfRequired(ProviderDescriptor provider, String secretRef) {
        if (!provider.requiresApiKey()) {
            return null;
        }
        Optional<String> secret = secretResolver.resolveSecret(secretRef);
        if (secret.isEmpty() || secret.get().isBlank()) {
            throw new ModelGatewayException(
                    ModelErrorCode.MODEL_AUTH_FAILED,
                    "No API key found in the OS keychain for " + provider.displayName() + ".",
                    false,
                    "Open Settings -> AI Model Providers and save your "
                            + provider.displayName()
                            + " API key.");
        }
        return secret.get();
    }

    private ChatModel buildChatModel(
            ProviderDescriptor provider,
            String modelId,
            String baseUrl,
            String apiKey,
            double temperature,
            int maxOutputTokens,
            int timeoutSeconds) {
        Duration timeout = Duration.ofSeconds(timeoutSeconds);
        return switch (provider.providerId()) {
            case ModelCatalog.PROVIDER_GEMINI ->
                    GoogleAiGeminiChatModel.builder()
                            .apiKey(apiKey)
                            .modelName(modelId)
                            .temperature(temperature)
                            .maxOutputTokens(maxOutputTokens)
                            .timeout(timeout)
                            .responseFormat(ResponseFormat.JSON)
                            .build();
            case ModelCatalog.PROVIDER_OPENAI -> {
                OpenAiChatModel.OpenAiChatModelBuilder builder =
                        OpenAiChatModel.builder()
                                .apiKey(apiKey)
                                .modelName(modelId)
                                .temperature(temperature)
                                .maxCompletionTokens(maxOutputTokens)
                                .timeout(timeout)
                                .responseFormat("json_object");
                if (baseUrl != null && !baseUrl.isBlank()) {
                    builder.baseUrl(baseUrl);
                }
                yield builder.build();
            }
            case ModelCatalog.PROVIDER_OLLAMA ->
                    OllamaChatModel.builder()
                            .baseUrl(
                                    baseUrl == null || baseUrl.isBlank()
                                            ? provider.defaultBaseUrl()
                                            : baseUrl)
                            .modelName(modelId)
                            .temperature(temperature)
                            .timeout(timeout)
                            .responseFormat(ResponseFormat.JSON)
                            .build();
            default ->
                    throw new ModelGatewayException(
                            ModelErrorCode.MODEL_NOT_CONFIGURED,
                            "Unsupported model provider: '" + provider.providerId() + "'.",
                            false,
                            "Select Google Gemini, OpenAI, or Ollama in Settings.");
        };
    }

    private ChatResponse invokeWithRateLimitHandling(
            ChatModel chatModel,
            List<ChatMessage> messages,
            ProviderDescriptor provider,
            boolean allowSingleBackoffRetry) {
        ChatRequest chatRequest =
                ChatRequest.builder()
                        .messages(messages)
                        .responseFormat(ResponseFormat.JSON)
                        .build();

        try {
            return chatModel.chat(chatRequest);
        } catch (RuntimeException ex) {
            ModelGatewayException mapped = mapProviderException(provider, ex);
            if (allowSingleBackoffRetry
                    && mapped.errorCode() == ModelErrorCode.MODEL_RATE_LIMITED) {
                log.warn(
                        "Provider {} returned rate limit; backing off 2s before single retry.",
                        provider.providerId());
                try {
                    Thread.sleep(2_000L);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw mapped;
                }
                try {
                    return chatModel.chat(chatRequest);
                } catch (RuntimeException retryEx) {
                    throw mapProviderException(provider, retryEx);
                }
            }
            throw mapped;
        }
    }

    private ModelGatewayException mapProviderException(
            ProviderDescriptor provider, RuntimeException ex) {
        String combined = collectErrorMessages(ex).toLowerCase(Locale.ROOT);
        if (combined.contains("429")
                || combined.contains("resource_exhausted")
                || combined.contains("rate limit")
                || combined.contains("rate_limit")
                || combined.contains("quota")) {
            return new ModelGatewayException(
                    ModelErrorCode.MODEL_RATE_LIMITED,
                    provider.displayName() + " rate limit or free-tier quota was reached.",
                    true,
                    "Wait a few seconds and retry, or switch to a higher-RPM model such as"
                            + " gemini-2.5-flash-lite in Settings.",
                    ex);
        }
        if (combined.contains("401")
                || combined.contains("403")
                || combined.contains("api_key_invalid")
                || combined.contains("invalid api key")
                || combined.contains("invalid_api_key")
                || combined.contains("unauthorized")
                || combined.contains("permission_denied")) {
            return new ModelGatewayException(
                    ModelErrorCode.MODEL_AUTH_FAILED,
                    "Authentication failed with " + provider.displayName() + ".",
                    false,
                    "Verify your API key in Settings -> AI Model Providers and click Test"
                            + " Connection.",
                    ex);
        }
        if (provider.locality() == ModelLocality.LOCAL
                && (combined.contains("connection refused")
                        || combined.contains("connect timed out")
                        || combined.contains("failed to connect"))) {
            return new ModelGatewayException(
                    ModelErrorCode.MODEL_UNAVAILABLE,
                    "Could not reach local Ollama server.",
                    true,
                    "Start Ollama locally (default http://127.0.0.1:11434) and verify the selected"
                            + " model is pulled.",
                    ex);
        }
        return new ModelGatewayException(
                ModelErrorCode.MODEL_UNAVAILABLE,
                provider.displayName() + " request failed: " + safeShortReason(ex),
                true,
                "Check network connectivity, model ID, and provider status, then retry.",
                ex);
    }

    Map<String, Object> tryParseJsonObject(String rawText) {
        if (rawText == null || rawText.isBlank()) {
            return null;
        }
        String candidate = rawText.trim();
        if (candidate.startsWith("```")) {
            int firstNewline = candidate.indexOf('\n');
            if (firstNewline > 0) {
                candidate = candidate.substring(firstNewline + 1);
            }
            if (candidate.endsWith("```")) {
                candidate = candidate.substring(0, candidate.length() - 3);
            }
            candidate = candidate.trim();
        }
        int start = candidate.indexOf('{');
        int end = candidate.lastIndexOf('}');
        if (start >= 0 && end > start) {
            candidate = candidate.substring(start, end + 1);
        }
        try {
            return objectMapper.readValue(candidate, new TypeReference<Map<String, Object>>() {});
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static String collectErrorMessages(Throwable t) {
        StringBuilder sb = new StringBuilder();
        Throwable current = t;
        int depth = 0;
        while (current != null && depth < 6) {
            if (current.getMessage() != null) {
                sb.append(current.getMessage()).append(' ');
            }
            current = current.getCause();
            depth++;
        }
        return sb.toString();
    }

    private static String safeShortReason(Throwable t) {
        String msg = t.getMessage();
        if (msg == null || msg.isBlank()) {
            return t.getClass().getSimpleName();
        }
        // Strip anything resembling an API key token before surfacing error messages.
        String redacted =
                msg.replaceAll("(?i)(AIza[0-9A-Za-z_-]{10,}|sk-[0-9A-Za-z_-]{10,})", "[REDACTED]");
        return redacted.length() > 220 ? redacted.substring(0, 220) + "..." : redacted;
    }
}
