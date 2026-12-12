package com.desktopautomation.orchestrator.engine.domain;

import com.desktopautomation.orchestrator.platform.nativeclient.CapabilityDescriptor;
import com.desktopautomation.orchestrator.platform.nativeclient.ExecutionStrategy;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * Selects the least intrusive, most reliable execution strategy available for a step: {@code
 * HEADLESS} -> {@code ACCESSIBILITY} -> {@code VISUAL} (with {@code OBSERVATION} always available
 * independently when permitted).
 */
@Service
public class ExecutionStrategySelector {

    public record OsPermissionSnapshot(
            boolean accessibilityGranted, boolean screenRecordingGranted) {}

    public record CandidateCapability(CapabilityDescriptor descriptor, boolean reliableForTarget) {}

    public Optional<CapabilityDescriptor> selectBestCandidate(
            List<CandidateCapability> candidates,
            InteractionConstraints constraints,
            OsPermissionSnapshot permissions) {
        return candidates.stream()
                .filter(CandidateCapability::reliableForTarget)
                .map(CandidateCapability::descriptor)
                .filter(cap -> isEligible(cap, constraints, permissions))
                .min(Comparator.comparingInt(cap -> preferenceRank(cap.strategy())));
    }

    private boolean isEligible(
            CapabilityDescriptor cap,
            InteractionConstraints constraints,
            OsPermissionSnapshot permissions) {
        if (!constraints.allowedStrategies().contains(cap.strategy())) {
            return false;
        }
        return switch (cap.strategy()) {
            case HEADLESS -> true;
            case ACCESSIBILITY -> permissions.accessibilityGranted();
            case VISUAL ->
                    constraints.allowVisualControl()
                            && permissions.accessibilityGranted()
                            && permissions.screenRecordingGranted();
            case OBSERVATION -> {
                if ("native.screen.capture@1".equals(cap.id())) {
                    yield permissions.screenRecordingGranted();
                }
                yield true;
            }
        };
    }

    private static int preferenceRank(ExecutionStrategy strategy) {
        return switch (strategy) {
            case HEADLESS -> 0;
            case OBSERVATION -> 1;
            case ACCESSIBILITY -> 2;
            case VISUAL -> 3;
        };
    }
}
