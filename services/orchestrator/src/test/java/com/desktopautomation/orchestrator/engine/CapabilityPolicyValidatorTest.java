package com.desktopautomation.orchestrator.engine;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.desktopautomation.orchestrator.engine.domain.CapabilityPolicyValidator;
import com.desktopautomation.orchestrator.engine.domain.CapabilityPolicyValidator.PolicyViolationException;
import com.desktopautomation.orchestrator.engine.domain.InteractionConstraints;
import com.desktopautomation.orchestrator.platform.nativeclient.CapabilityDescriptor;
import com.desktopautomation.orchestrator.platform.nativeclient.EffectClass;
import com.desktopautomation.orchestrator.platform.nativeclient.ExecutionStrategy;
import com.desktopautomation.orchestrator.platform.nativeclient.InvocationScope;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class CapabilityPolicyValidatorTest {

    private final CapabilityPolicyValidator validator = new CapabilityPolicyValidator();

    @Test
    void enforcesAppBundleSubsetWithinWorkflowConstraints() {
        CapabilityDescriptor press =
                new CapabilityDescriptor(
                        "native.ax.press@1",
                        ExecutionStrategy.ACCESSIBILITY,
                        false,
                        EffectClass.ACT,
                        "Press");
        InteractionConstraints constraints =
                new InteractionConstraints(
                        Set.of(ExecutionStrategy.ACCESSIBILITY),
                        false,
                        List.of("com.apple.TextEdit"),
                        List.of());

        assertThatCode(() ->
                        validator.validateInvocation(
                                press,
                                Set.of("native.ax.press@1"),
                                constraints,
                                new InvocationScope(List.of("com.apple.TextEdit"), List.of())))
                .doesNotThrowAnyException();

        assertThatThrownBy(() ->
                        validator.validateInvocation(
                                press,
                                Set.of("native.ax.press@1"),
                                constraints,
                                new InvocationScope(List.of("com.apple.Safari"), List.of())))
                .isInstanceOf(PolicyViolationException.class);

        assertThatThrownBy(() ->
                        validator.validateInvocation(
                                press,
                                Set.of("native.ax.press@1"),
                                constraints,
                                InvocationScope.empty()))
                .isInstanceOf(PolicyViolationException.class);
    }

    @Test
    void enforcesFilesystemPathSubsetAndRejectsTraversalOutsideConstraints() {
        CapabilityDescriptor fsList =
                new CapabilityDescriptor(
                        "native.fs.list@1",
                        ExecutionStrategy.HEADLESS,
                        false,
                        EffectClass.READ,
                        "List files");
        InteractionConstraints constraints =
                new InteractionConstraints(
                        Set.of(ExecutionStrategy.HEADLESS),
                        false,
                        List.of(),
                        List.of("/tmp/dap-allowed"));

        assertThatCode(() ->
                        validator.validateInvocation(
                                fsList,
                                Set.of("native.fs.list@1"),
                                constraints,
                                new InvocationScope(List.of(), List.of("/tmp/dap-allowed/sub"))))
                .doesNotThrowAnyException();

        assertThatThrownBy(() ->
                        validator.validateInvocation(
                                fsList,
                                Set.of("native.fs.list@1"),
                                constraints,
                                new InvocationScope(
                                        List.of(), List.of("/tmp/dap-allowed/../dap-secret"))))
                .isInstanceOf(PolicyViolationException.class);
    }
}
