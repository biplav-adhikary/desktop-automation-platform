package com.desktopautomation.orchestrator.capabilities.organizer;

import com.desktopautomation.orchestrator.execution.domain.LocalCapabilityContext;
import com.desktopautomation.orchestrator.execution.domain.LocalCapabilityHandler;
import com.desktopautomation.orchestrator.platform.nativeclient.CapabilityDescriptor;
import com.desktopautomation.orchestrator.platform.nativeclient.EffectClass;
import com.desktopautomation.orchestrator.platform.nativeclient.ExecutionStrategy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Stage-1 helper capability that groups scanned files by byte size so SHA-256 hashing is invoked
 * only on exact size collisions.
 */
@Component
public class HashCandidateSelectorHandler implements LocalCapabilityHandler {

    public static final String CAPABILITY_ID =
            "compute.workspace_organizer.select_hash_candidates@1";

    private static final CapabilityDescriptor DESCRIPTOR =
            new CapabilityDescriptor(
                    CAPABILITY_ID,
                    ExecutionStrategy.HEADLESS,
                    false,
                    EffectClass.READ,
                    "Select size-colliding duplicate candidates and inspectable file paths.");

    @Override
    public CapabilityDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    @SuppressWarnings("unchecked")
    public Map<String, Object> execute(
            LocalCapabilityContext context, Map<String, Object> arguments) {
        boolean deduplicate = !Boolean.FALSE.equals(arguments.get("deduplicateByContent"));
        Object rawEntries = arguments.get("entries");
        List<Map<String, Object>> entries =
                rawEntries instanceof List<?> list ? (List<Map<String, Object>>) list : List.of();

        List<String> inspectPaths = new ArrayList<>();
        Map<Long, List<String>> pathsBySize = new LinkedHashMap<>();

        for (Map<String, Object> entry : entries) {
            boolean isDir = Boolean.TRUE.equals(entry.get("isDir"));
            boolean isPartial = Boolean.TRUE.equals(entry.get("isPartialDownload"));
            if (isDir || isPartial) {
                continue;
            }
            Object pathObj = entry.get("path");
            if (!(pathObj instanceof String path) || path.isBlank()) {
                continue;
            }
            if (inspectPaths.size() < 500) {
                inspectPaths.add(path);
            }

            long sizeBytes = asLong(entry.get("sizeBytes"));
            if (deduplicate && sizeBytes > 0) {
                pathsBySize.computeIfAbsent(sizeBytes, ignored -> new ArrayList<>()).add(path);
            }
        }

        // Prioritize largest size collisions first so the 500-path native hash batch maximizes
        // reclaimable space discovery on very large directories.
        List<Map.Entry<Long, List<String>>> collisionGroups =
                pathsBySize.entrySet().stream()
                        .filter(e -> e.getValue().size() >= 2)
                        .sorted((a, b) -> Long.compare(b.getKey(), a.getKey()))
                        .toList();

        List<String> candidatePaths = new ArrayList<>();
        for (Map.Entry<Long, List<String>> groupEntry : collisionGroups) {
            List<String> group = groupEntry.getValue();
            if (candidatePaths.size() + group.size() <= 500) {
                candidatePaths.addAll(group);
            } else if (candidatePaths.size() + 2 <= 500) {
                int remaining = 500 - candidatePaths.size();
                candidatePaths.addAll(group.subList(0, remaining));
                break;
            } else {
                break;
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("inspectPaths", List.copyOf(inspectPaths));
        result.put("candidatePaths", List.copyOf(candidatePaths));
        result.put("totalRegularFiles", inspectPaths.size());
        result.put("hashCandidateCount", candidatePaths.size());
        return result;
    }

    private static long asLong(Object val) {
        return val instanceof Number n ? n.longValue() : 0L;
    }
}
