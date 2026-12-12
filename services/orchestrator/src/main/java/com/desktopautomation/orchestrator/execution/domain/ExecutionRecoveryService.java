package com.desktopautomation.orchestrator.execution.domain;

import com.desktopautomation.orchestrator.execution.persistence.ExecutionEventRepository;
import com.desktopautomation.orchestrator.execution.persistence.ExecutionRecord;
import com.desktopautomation.orchestrator.execution.persistence.ExecutionRepository;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Reconciles interrupted executions left in {@code RUNNING} or {@code VALIDATING} after an abrupt
 * JVM shutdown into {@code PAUSED} at their last committed checkpoint without silently re-running
 * side effects.
 */
@Service
public class ExecutionRecoveryService {

    private static final Logger log = LoggerFactory.getLogger(ExecutionRecoveryService.class);

    private final ExecutionRepository executionRepository;
    private final ExecutionEventRepository eventRepository;
    private final TransactionTemplate transactionTemplate;

    public ExecutionRecoveryService(
            ExecutionRepository executionRepository,
            ExecutionEventRepository eventRepository,
            TransactionTemplate transactionTemplate) {
        this.executionRepository = executionRepository;
        this.eventRepository = eventRepository;
        this.transactionTemplate = transactionTemplate;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        int recovered = recoverInterruptedExecutions();
        if (recovered > 0) {
            log.warn(
                    "Recovered {} interrupted workflow execution(s) into PAUSED state.", recovered);
        }
    }

    public int recoverInterruptedExecutions() {
        List<ExecutionRecord> interrupted = executionRepository.findInterruptedExecutions();
        int count = 0;
        for (ExecutionRecord record : interrupted) {
            transactionTemplate.executeWithoutResult(status -> {
                executionRepository.updateStateAndCheckpoint(
                        record.profileId(),
                        record.id(),
                        ExecutionState.PAUSED,
                        record.currentStepId(),
                        record.inputs(),
                        record.scope(),
                        record.checkpoint(),
                        record.summary(),
                        record.error(),
                        null);
                eventRepository.append(
                        record.profileId(),
                        record.id(),
                        ExecutionState.PAUSED,
                        "EXECUTION_RECOVERED_PAUSED",
                        "Execution was interrupted by a process restart and safely paused"
                                + " at its last checkpoint.",
                        record.currentStepId(),
                        Map.of("previousState", record.state().name()));
            });
            count++;
        }
        return count;
    }
}
