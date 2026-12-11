package com.desktopautomation.orchestrator.runtime;

import com.desktopautomation.orchestrator.engine.DesktopExecutionEngine;
import com.desktopautomation.orchestrator.engine.InteractionConstraints;
import com.desktopautomation.orchestrator.nativeclient.InvocationScope;
import com.desktopautomation.orchestrator.workflow.model.WorkflowPackage;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/** Execution context supplied to {@link LocalCapabilityHandler} implementations. */
public record LocalCapabilityContext(
        String profileId,
        String executionId,
        String stepId,
        WorkflowPackage workflow,
        InteractionConstraints constraints,
        InvocationScope scope,
        Map<String, Object> inputs,
        Map<String, Object> checkpoint,
        DesktopExecutionEngine executionEngine,
        ActionJournalRepository journalRepository,
        ExecutionEventRepository eventRepository,
        AtomicBoolean pauseRequested,
        AtomicBoolean cancelRequested) {

    public boolean isPausedOrCancelled() {
        return (pauseRequested != null && pauseRequested.get())
                || (cancelRequested != null && cancelRequested.get());
    }
}
