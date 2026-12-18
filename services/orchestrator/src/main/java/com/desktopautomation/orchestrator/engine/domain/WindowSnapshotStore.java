package com.desktopautomation.orchestrator.engine.domain;

import com.desktopautomation.orchestrator.engine.api.WindowSnapshotSummary;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Profile-scoped, bounded, TTL-expiring in-memory store for captured Accessibility window/tab
 * snapshots. Keeps raw captured window content strictly ephemeral in RAM until comparison runs or
 * TTL expires.
 */
@Component
public class WindowSnapshotStore {

    public static final int MAX_SNAPSHOTS = 32;
    public static final Duration SNAPSHOT_TTL = Duration.ofMinutes(30);

    private final Map<String, StoredSnapshot> snapshots = new LinkedHashMap<>();

    public synchronized StoredSnapshot save(
            String profileId,
            String appName,
            String bundleId,
            String windowTitle,
            String redactedContext,
            int redactedItemCount,
            boolean sparseTextWarning,
            boolean sensitiveWarning,
            String sensitiveReason) {
        Instant now = Instant.now();
        evictExpired(now);
        while (snapshots.size() >= MAX_SNAPSHOTS) {
            String oldestKey =
                    snapshots.values().stream()
                            .min(Comparator.comparing(s -> s.summary().capturedAt()))
                            .map(s -> s.summary().snapshotId())
                            .orElse(null);
            if (oldestKey == null) {
                break;
            }
            snapshots.remove(oldestKey);
        }

        String id = "snap_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        WindowSnapshotSummary summary =
                new WindowSnapshotSummary(
                        id,
                        appName,
                        bundleId,
                        windowTitle,
                        redactedContext.length(),
                        redactedItemCount,
                        sparseTextWarning,
                        sensitiveWarning,
                        sensitiveReason,
                        now);
        StoredSnapshot stored = new StoredSnapshot(profileId, summary, redactedContext);
        snapshots.put(id, stored);
        return stored;
    }

    public synchronized Optional<StoredSnapshot> get(String profileId, String snapshotId) {
        if (snapshotId == null || snapshotId.isBlank()) {
            return Optional.empty();
        }
        evictExpired(Instant.now());
        StoredSnapshot found = snapshots.get(snapshotId.trim());
        if (found == null || !found.profileId().equals(profileId)) {
            return Optional.empty();
        }
        return Optional.of(found);
    }

    public synchronized boolean delete(String profileId, String snapshotId) {
        if (snapshotId == null || snapshotId.isBlank()) {
            return false;
        }
        StoredSnapshot found = snapshots.get(snapshotId.trim());
        if (found == null || !found.profileId().equals(profileId)) {
            return false;
        }
        snapshots.remove(snapshotId.trim());
        return true;
    }

    public synchronized void clearAll() {
        snapshots.clear();
    }

    private void evictExpired(Instant now) {
        Instant cutoff = now.minus(SNAPSHOT_TTL);
        Iterator<Map.Entry<String, StoredSnapshot>> it = snapshots.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, StoredSnapshot> entry = it.next();
            if (entry.getValue().summary().capturedAt().isBefore(cutoff)) {
                it.remove();
            }
        }
    }

    public record StoredSnapshot(
            String profileId, WindowSnapshotSummary summary, String redactedContext) {}
}
