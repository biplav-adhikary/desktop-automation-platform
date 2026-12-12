package com.desktopautomation.orchestrator.engine;

import static org.assertj.core.api.Assertions.assertThat;

import com.desktopautomation.orchestrator.engine.domain.ExecutionStrategySelector;
import com.desktopautomation.orchestrator.engine.domain.ExecutionStrategySelector.CandidateCapability;
import com.desktopautomation.orchestrator.engine.domain.ExecutionStrategySelector.OsPermissionSnapshot;
import com.desktopautomation.orchestrator.engine.domain.InteractionConstraints;
import com.desktopautomation.orchestrator.platform.nativeclient.CapabilityDescriptor;
import com.desktopautomation.orchestrator.platform.nativeclient.EffectClass;
import com.desktopautomation.orchestrator.platform.nativeclient.ExecutionStrategy;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ExecutionStrategySelectorTest {

    private final ExecutionStrategySelector selector = new ExecutionStrategySelector();

    private static CapabilityDescriptor cap(
            String id, ExecutionStrategy strategy, boolean requiresLock) {
        return new CapabilityDescriptor(id, strategy, requiresLock, EffectClass.ACT, id);
    }

    @Test
    void prefersHeadlessOverAccessibilityOverVisual() {
        List<CandidateCapability> candidates =
                List.of(
                        new CandidateCapability(
                                cap("native.input.click@1", ExecutionStrategy.VISUAL, true), true),
                        new CandidateCapability(
                                cap("native.ax.press@1", ExecutionStrategy.ACCESSIBILITY, false),
                                true),
                        new CandidateCapability(
                                cap("native.fs.move@1", ExecutionStrategy.HEADLESS, false), true));

        InteractionConstraints allAllowed =
                new InteractionConstraints(
                        Set.of(
                                ExecutionStrategy.HEADLESS,
                                ExecutionStrategy.ACCESSIBILITY,
                                ExecutionStrategy.VISUAL),
                        true,
                        List.of(),
                        List.of("/tmp/work"));

        Optional<CapabilityDescriptor> selected =
                selector.selectBestCandidate(
                        candidates, allAllowed, new OsPermissionSnapshot(true, true));

        assertThat(selected).isPresent();
        assertThat(selected.get().id()).isEqualTo("native.fs.move@1");
    }

    @Test
    void fallsBackToAccessibilityWhenHeadlessUnavailableAndSkipsVisualUnlessAllowed() {
        List<CandidateCapability> candidates =
                List.of(
                        new CandidateCapability(
                                cap("native.input.click@1", ExecutionStrategy.VISUAL, true), true),
                        new CandidateCapability(
                                cap("native.ax.press@1", ExecutionStrategy.ACCESSIBILITY, false),
                                true));

        Optional<CapabilityDescriptor> selected =
                selector.selectBestCandidate(
                        candidates,
                        InteractionConstraints.permissiveNonVisual(),
                        new OsPermissionSnapshot(true, true));

        assertThat(selected).isPresent();
        assertThat(selected.get().id()).isEqualTo("native.ax.press@1");
    }

    @Test
    void refusesVisualFallbackWhenVisualControlNotPermitted() {
        List<CandidateCapability> candidates =
                List.of(
                        new CandidateCapability(
                                cap("native.input.click@1", ExecutionStrategy.VISUAL, true), true),
                        new CandidateCapability(
                                cap("native.ax.press@1", ExecutionStrategy.ACCESSIBILITY, false),
                                false));

        Optional<CapabilityDescriptor> selected =
                selector.selectBestCandidate(
                        candidates,
                        InteractionConstraints.permissiveNonVisual(),
                        new OsPermissionSnapshot(true, true));

        assertThat(selected).isEmpty();
    }

    @Test
    void allowsIndependentScreenObservationWithoutVisualControl() {
        List<CandidateCapability> candidates =
                List.of(
                        new CandidateCapability(
                                new CapabilityDescriptor(
                                        "native.screen.capture@1",
                                        ExecutionStrategy.OBSERVATION,
                                        false,
                                        EffectClass.READ,
                                        "Capture screen"),
                                true));

        Optional<CapabilityDescriptor> selected =
                selector.selectBestCandidate(
                        candidates,
                        InteractionConstraints.permissiveNonVisual(),
                        new OsPermissionSnapshot(false, true));

        assertThat(selected).isPresent();
        assertThat(selected.get().id()).isEqualTo("native.screen.capture@1");
    }
}
