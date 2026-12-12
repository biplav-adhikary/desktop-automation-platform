package com.desktopautomation.orchestrator.llm.domain;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Curated, transparent registry of supported AI model providers and models.
 *
 * <p>Users can always select a custom model ID for any supported provider; these recommendations
 * guide everyday setup (including free-tier Gemini models with rate-limit guidance).
 */
@Component
public class ModelCatalog {

    public static final String PROVIDER_GEMINI = "gemini";
    public static final String PROVIDER_OPENAI = "openai";
    public static final String PROVIDER_OLLAMA = "ollama";

    private static final List<ProviderDescriptor> PROVIDERS =
            List.of(
                    new ProviderDescriptor(
                            PROVIDER_GEMINI,
                            "Google Gemini",
                            "Fast, long-context models with a generous free tier for personal"
                                    + " workflows.",
                            ModelLocality.CLOUD,
                            true,
                            null,
                            "When you run an AI workflow with Google Gemini, relevant filenames"
                                    + " and bounded text excerpts from the folder you select are"
                                    + " sent to Google's Gemini API for analysis. Your API key"
                                    + " stays in the OS keychain and unrelated files are never"
                                    + " read.",
                            List.of(
                                    new ModelDescriptor(
                                            PROVIDER_GEMINI,
                                            "gemini-3.5-flash-lite",
                                            "Gemini 3.5 Flash-Lite",
                                            Set.of(
                                                    ModelCapability.TEXT,
                                                    ModelCapability.STRUCTURED_OUTPUT,
                                                    ModelCapability.VISION,
                                                    ModelCapability.TOOL_CALLING,
                                                    ModelCapability.LONG_CONTEXT),
                                            1_000_000,
                                            ModelLocality.CLOUD,
                                            ModelTier.RECOMMENDED,
                                            "Fastest free tier / minimal thinking / highest RPM",
                                            "Cloud API — disclosure consent required"),
                                    new ModelDescriptor(
                                            PROVIDER_GEMINI,
                                            "gemini-2.5-flash",
                                            "Gemini 2.5 Flash",
                                            Set.of(
                                                    ModelCapability.TEXT,
                                                    ModelCapability.STRUCTURED_OUTPUT,
                                                    ModelCapability.VISION,
                                                    ModelCapability.TOOL_CALLING,
                                                    ModelCapability.LONG_CONTEXT),
                                            1_000_000,
                                            ModelLocality.CLOUD,
                                            ModelTier.RECOMMENDED,
                                            "Balanced workhorse (free tier / rate-limited)",
                                            "Cloud API — disclosure consent required"),
                                    new ModelDescriptor(
                                            PROVIDER_GEMINI,
                                            "gemini-4-hydrogen",
                                            "Gemini 4 Hydrogen",
                                            Set.of(
                                                    ModelCapability.TEXT,
                                                    ModelCapability.STRUCTURED_OUTPUT,
                                                    ModelCapability.VISION,
                                                    ModelCapability.TOOL_CALLING,
                                                    ModelCapability.LONG_CONTEXT),
                                            1_000_000,
                                            ModelLocality.CLOUD,
                                            ModelTier.SUPPORTED,
                                            "Flagship reasoning (preview — may see high-demand 503s)",
                                            "Cloud API — disclosure consent required"),
                                    new ModelDescriptor(
                                            PROVIDER_GEMINI,
                                            "gemini-2.5-pro",
                                            "Gemini 2.5 Pro",
                                            Set.of(
                                                    ModelCapability.TEXT,
                                                    ModelCapability.STRUCTURED_OUTPUT,
                                                    ModelCapability.VISION,
                                                    ModelCapability.TOOL_CALLING,
                                                    ModelCapability.LONG_CONTEXT),
                                            1_000_000,
                                            ModelLocality.CLOUD,
                                            ModelTier.SUPPORTED,
                                            "Higher reasoning quality (tighter free quota)",
                                            "Cloud API — disclosure consent required"))),
                    new ProviderDescriptor(
                            PROVIDER_OPENAI,
                            "OpenAI",
                            "Strong structured-output reliability across general document tasks.",
                            ModelLocality.CLOUD,
                            true,
                            "https://api.openai.com/v1",
                            "When you run an AI workflow with OpenAI, relevant filenames and"
                                    + " bounded text excerpts from the folder you select are sent"
                                    + " to OpenAI's API for analysis. Your API key stays in the OS"
                                    + " keychain and unrelated files are never read.",
                            List.of(
                                    new ModelDescriptor(
                                            PROVIDER_OPENAI,
                                            "gpt-4o-mini",
                                            "GPT-4o mini",
                                            Set.of(
                                                    ModelCapability.TEXT,
                                                    ModelCapability.STRUCTURED_OUTPUT,
                                                    ModelCapability.VISION,
                                                    ModelCapability.TOOL_CALLING),
                                            128_000,
                                            ModelLocality.CLOUD,
                                            ModelTier.RECOMMENDED,
                                            "Low cost, fast structured JSON",
                                            "Cloud API — disclosure consent required"),
                                    new ModelDescriptor(
                                            PROVIDER_OPENAI,
                                            "gpt-4.1-mini",
                                            "GPT-4.1 mini",
                                            Set.of(
                                                    ModelCapability.TEXT,
                                                    ModelCapability.STRUCTURED_OUTPUT,
                                                    ModelCapability.VISION,
                                                    ModelCapability.TOOL_CALLING,
                                                    ModelCapability.LONG_CONTEXT),
                                            1_000_000,
                                            ModelLocality.CLOUD,
                                            ModelTier.SUPPORTED,
                                            "Balanced cost and long context",
                                            "Cloud API — disclosure consent required"),
                                    new ModelDescriptor(
                                            PROVIDER_OPENAI,
                                            "gpt-4o",
                                            "GPT-4o",
                                            Set.of(
                                                    ModelCapability.TEXT,
                                                    ModelCapability.STRUCTURED_OUTPUT,
                                                    ModelCapability.VISION,
                                                    ModelCapability.TOOL_CALLING),
                                            128_000,
                                            ModelLocality.CLOUD,
                                            ModelTier.SUPPORTED,
                                            "Higher reasoning & vision fidelity",
                                            "Cloud API — disclosure consent required"))),
                    new ProviderDescriptor(
                            PROVIDER_OLLAMA,
                            "Ollama (Local)",
                            "Run local open-weights models on your own machine with zero cloud"
                                    + " transfer.",
                            ModelLocality.LOCAL,
                            false,
                            "http://127.0.0.1:11434",
                            "Runs 100% locally via your local Ollama server. No document data"
                                    + " leaves this device.",
                            List.of(
                                    new ModelDescriptor(
                                            PROVIDER_OLLAMA,
                                            "qwen2.5:7b",
                                            "Qwen 2.5 (7B)",
                                            Set.of(
                                                    ModelCapability.TEXT,
                                                    ModelCapability.STRUCTURED_OUTPUT),
                                            32_768,
                                            ModelLocality.LOCAL,
                                            ModelTier.SUPPORTED,
                                            "Local / offline (requires Ollama installed)",
                                            "On-device — no external data sent"),
                                    new ModelDescriptor(
                                            PROVIDER_OLLAMA,
                                            "llama3.2",
                                            "Llama 3.2",
                                            Set.of(
                                                    ModelCapability.TEXT,
                                                    ModelCapability.STRUCTURED_OUTPUT),
                                            128_000,
                                            ModelLocality.LOCAL,
                                            ModelTier.EXPERIMENTAL,
                                            "Local / lightweight (requires Ollama installed)",
                                            "On-device — no external data sent"))));

    public List<ProviderDescriptor> listProviders() {
        return PROVIDERS;
    }

    public Optional<ProviderDescriptor> findProvider(String providerId) {
        if (providerId == null) {
            return Optional.empty();
        }
        return PROVIDERS.stream().filter(p -> p.providerId().equals(providerId)).findFirst();
    }

    public Optional<ModelDescriptor> findModel(String providerId, String modelId) {
        return findProvider(providerId)
                .flatMap(provider ->
                        provider.models().stream()
                                .filter(m -> m.modelId().equals(modelId))
                                .findFirst());
    }
}
