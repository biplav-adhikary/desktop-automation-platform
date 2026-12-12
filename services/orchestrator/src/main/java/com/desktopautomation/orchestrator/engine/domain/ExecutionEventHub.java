package com.desktopautomation.orchestrator.engine.domain;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.stereotype.Service;

/** Thread-safe ordered execution event hub for UI timelines and audit diagnostics. */
@Service
public class ExecutionEventHub {

    private static final int MAX_RETAINED_EVENTS = 500;

    private final AtomicLong sequenceGenerator = new AtomicLong(0);
    private final Deque<ExecutionEvent> events = new ArrayDeque<>();

    public ExecutionEvent emit(
            String executionId, String type, String message, Map<String, Object> metadata) {
        long seq = sequenceGenerator.incrementAndGet();
        ExecutionEvent event =
                new ExecutionEvent(
                        seq,
                        executionId,
                        type,
                        message,
                        Instant.now(),
                        metadata == null ? Map.of() : Map.copyOf(metadata));
        synchronized (events) {
            events.addLast(event);
            while (events.size() > MAX_RETAINED_EVENTS) {
                events.removeFirst();
            }
        }
        return event;
    }

    public List<ExecutionEvent> recentEvents(long afterSequence) {
        synchronized (events) {
            return events.stream().filter(e -> e.sequence() > afterSequence).toList();
        }
    }
}
