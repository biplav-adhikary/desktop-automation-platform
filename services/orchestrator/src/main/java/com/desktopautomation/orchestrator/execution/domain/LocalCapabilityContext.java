package com.desktopautomation.orchestrator.execution.domain;

import com.desktopautomation.orchestrator.engine.domain.DesktopExecutionEngine;
import com.desktopautomation.orchestrator.engine.domain.InteractionConstraints;
import com.desktopautomation.orchestrator.execution.persistence.ActionJournalRepository;
import com.desktopautomation.orchestrator.execution.persistence.ExecutionEventRepository;
import com.desktopautomation.orchestrator.platform.nativeclient.InvocationScope;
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
