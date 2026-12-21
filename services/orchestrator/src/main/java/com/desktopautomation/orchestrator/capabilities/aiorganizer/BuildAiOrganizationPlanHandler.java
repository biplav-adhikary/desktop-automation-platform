package com.desktopautomation.orchestrator.capabilities.aiorganizer;

import com.desktopautomation.orchestrator.capabilities.aiorganizer.model.PlanConversationTurn;
import com.desktopautomation.orchestrator.execution.domain.LocalCapabilityContext;
import com.desktopautomation.orchestrator.execution.domain.LocalCapabilityHandler;
import com.desktopautomation.orchestrator.platform.nativeclient.CapabilityDescriptor;
import com.desktopautomation.orchestrator.platform.nativeclient.EffectClass;
import com.desktopautomation.orchestrator.platform.nativeclient.ExecutionStrategy;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * Deterministic Stage-3 compiler for {@code ai-folder-organizer}: turns the initial {@code
 * StepType.LLM} proposal into a verified {@code OrganizationPlan} with initial conversation turn
 * and follow-up refinement chips.
 */
@Component
public class BuildAiOrganizationPlanHandler implements LocalCapabilityHandler {

    public static final String CAPABILITY_ID = "compute.ai_organizer.build_plan@1";
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private static final CapabilityDescriptor DESCRIPTOR =
            new CapabilityDescriptor(
                    CAPABILITY_ID,
                    ExecutionStrategy.HEADLESS,
                    false,
                    EffectClass.READ,
                    "Compile and validate AI folder structure proposal into a safe"
                            + " OrganizationPlan.");

    private final AiOrganizationPlanCompiler compiler;
    private final ObjectMapper objectMapper;

    public BuildAiOrganizationPlanHandler(
            AiOrganizationPlanCompiler compiler, ObjectMapper objectMapper) {
        this.compiler = compiler;
        this.objectMapper = objectMapper;
    }

    @Override
    public CapabilityDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    @SuppressWarnings("unchecked")
    public Map<String, Object> execute(
            LocalCapabilityContext context, Map<String, Object> arguments) {
        Map<String, Object> prepared =
                arguments.get("prepared") instanceof Map<?, ?> m
                        ? (Map<String, Object>) m
                        : Map.of();
        Map<String, Object> rawLlmResult =
                arguments.get("llmResult") instanceof Map<?, ?> m
                        ? (Map<String, Object>) m
                        : Map.of();
        Map<String, Object> llmResult =
                rawLlmResult.get("structured") instanceof Map<?, ?> structured
                        ? (Map<String, Object>) structured
                        : rawLlmResult;

        String rootDirectory = stringVal(prepared.get("rootDirectory"), "");
        Map<String, Map<String, Object>> fileIndex =
                prepared.get("fileIndex") instanceof Map<?, ?> m
                        ? (Map<String, Map<String, Object>>) m
                        : Map.of();
        List<String> existingPaths =
                prepared.get("existingPaths") instanceof List<?> l ? (List<String>) l : List.of();
        List<Map<String, Object>> ignoredFiles =
                prepared.get("ignoredFiles") instanceof List<?> l
                        ? (List<Map<String, Object>>) l
                        : List.of();
        List<Map<String, Object>> skippedDownloads =
                prepared.get("skippedDownloads") instanceof List<?> l
                        ? (List<Map<String, Object>>) l
                        : List.of();
        List<Map<String, Object>> skippedUnreadable =
                prepared.get("skippedUnreadable") instanceof List<?> l
                        ? (List<Map<String, Object>>) l
                        : List.of();
        List<Map<String, Object>> extractionWarnings =
                prepared.get("extractionWarnings") instanceof List<?> l
                        ? (List<Map<String, Object>>) l
                        : List.of();
        Map<String, Object> privacySummary =
                prepared.get("privacySummary") instanceof Map<?, ?> m
                        ? (Map<String, Object>) m
                        : Map.of();

        int maxDepth = AiOrganizationPlanCompiler.parseMaxDepth(arguments.get("folderDepth"));
        boolean allowAiRenaming = Boolean.TRUE.equals(arguments.get("allowAiRenaming"));
        boolean deduplicate = !Boolean.FALSE.equals(arguments.get("deduplicateByContent"));

        AiOrganizationPlanCompiler.CompilationResult compiled =
                compiler.compile(
                        rootDirectory,
                        fileIndex,
                        existingPaths,
                        ignoredFiles,
                        skippedDownloads,
                        skippedUnreadable,
                        extractionWarnings,
                        privacySummary,
                        llmResult,
                        maxDepth,
                        allowAiRenaming,
                        deduplicate,
                        null);

        PlanConversationTurn initialTurn =
                new PlanConversationTurn(
                        "turn_1",
                        "assistant",
                        compiled.assistantMessage(),
                        Instant.now(),
                        null,
                        compiled.suggestions());

        Map<String, Object> planMap = objectMapper.convertValue(compiled.plan(), MAP_TYPE);
        Map<String, Object> mutableSummary =
                new LinkedHashMap<>(
                        planMap.get("summary") instanceof Map<?, ?> s
                                ? (Map<String, Object>) s
                                : Map.of());
        mutableSummary.put(
                "initialConversation", List.of(objectMapper.convertValue(initialTurn, MAP_TYPE)));
        mutableSummary.put("initialSuggestions", compiled.suggestions());
        planMap.put("summary", mutableSummary);
        return planMap;
    }

    private static String stringVal(Object raw, String fallback) {
        return raw instanceof String s ? s : fallback;
    }
}
