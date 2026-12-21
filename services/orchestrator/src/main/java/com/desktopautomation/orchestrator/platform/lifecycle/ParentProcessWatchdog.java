package com.desktopautomation.orchestrator.platform.lifecycle;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongPredicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.stereotype.Component;

/**
 * Ensures the managed local orchestrator never remains orphaned if the Deskflow desktop host
 * crashes or is force-terminated.
 *
 * <p>Combines two zero-dependency, GraalVM AOT-compatible mechanisms:
 *
 * <ol>
 *   <li>Parent-bound stdin pipe EOF watcher ({@code ORCHESTRATOR_WATCH_PARENT_STDIN=true}): wakes
 *       immediately when the OS kernel closes the parent's pipe handle on exit or crash.
 *   <li>Parent PID liveness monitor ({@code ORCHESTRATOR_PARENT_PID}): uses {@link ProcessHandle}
 *       exit notification plus a lightweight fallback check.
 * </ol>
 *
 * <p>Disabled by default when running standalone (e.g., {@code mvn spring-boot:run} or tests).
 */
@Component
public class ParentProcessWatchdog {

    private static final Logger log = LoggerFactory.getLogger(ParentProcessWatchdog.class);
    private static final Duration DEFAULT_POLL_INTERVAL = Duration.ofSeconds(2);
    private static final Duration HARD_HALT_GRACE_PERIOD = Duration.ofSeconds(3);

    private final long parentPid;
    private final boolean watchStdin;
    private final InputStream stdinStream;
    private final LongPredicate parentAliveCheck;
    private final Duration pollInterval;
    private final Runnable shutdownAction;

    private final AtomicBoolean stopped = new AtomicBoolean(false);
    private final AtomicBoolean shutdownTriggered = new AtomicBoolean(false);

    @Autowired
    public ParentProcessWatchdog(
            ConfigurableApplicationContext applicationContext,
            @Value("${orchestrator.lifecycle.parent-pid:-1}") long parentPid,
            @Value("${orchestrator.lifecycle.watch-stdin:false}") boolean watchStdin) {
        this(
                parentPid,
                watchStdin,
                System.in,
                ParentProcessWatchdog::isProcessAlive,
                DEFAULT_POLL_INTERVAL,
                () -> shutdownApplication(applicationContext));
    }

    ParentProcessWatchdog(
            long parentPid,
            boolean watchStdin,
            InputStream stdinStream,
            LongPredicate parentAliveCheck,
            Duration pollInterval,
            Runnable shutdownAction) {
        this.parentPid = parentPid;
        this.watchStdin = watchStdin;
        this.stdinStream = stdinStream;
        this.parentAliveCheck = parentAliveCheck;
        this.pollInterval = pollInterval;
        this.shutdownAction = shutdownAction;
    }

    @PostConstruct
    public void start() {
        if (watchStdin) {
            Thread stdinWatcher = new Thread(this::watchStdinUntilEof, "parent-stdin-watchdog");
            stdinWatcher.setDaemon(true);
            stdinWatcher.start();
        }

        if (parentPid > 0) {
            if (!parentAliveCheck.test(parentPid)) {
                triggerShutdown(
                        "Parent desktop process (pid=" + parentPid + ") is no longer alive.");
                return;
            }

            if (parentPid != ProcessHandle.current().pid()) {
                try {
                    Optional<ProcessHandle> parentHandle = ProcessHandle.of(parentPid);
                    parentHandle.ifPresent(handle ->
                            handle.onExit()
                                    .thenRun(() ->
                                            triggerShutdown(
                                                    "Parent desktop process (pid="
                                                            + parentPid
                                                            + ") exited.")));
                } catch (RuntimeException ex) {
                    log.debug(
                            "ProcessHandle.onExit unavailable for parent pid={}, relying on liveness polling: {}",
                            parentPid,
                            ex.getMessage());
                }
            }

            Thread pidWatcher = new Thread(this::pollParentLiveness, "parent-pid-watchdog");
            pidWatcher.setDaemon(true);
            pidWatcher.start();
        }
    }

    @PreDestroy
    public void stop() {
        stopped.set(true);
    }

    private void watchStdinUntilEof() {
        byte[] buffer = new byte[64];
        try {
            while (!stopped.get()) {
                int read = stdinStream.read(buffer);
                if (read == -1) {
                    triggerShutdown("Parent desktop stdin pipe closed (EOF).");
                    return;
                }
            }
        } catch (IOException ex) {
            if (!stopped.get()) {
                triggerShutdown("Parent desktop stdin pipe closed (" + ex.getMessage() + ").");
            }
        }
    }

    private void pollParentLiveness() {
        while (!stopped.get() && !shutdownTriggered.get()) {
            try {
                Thread.sleep(pollInterval.toMillis());
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return;
            }
            if (!stopped.get() && !parentAliveCheck.test(parentPid)) {
                triggerShutdown(
                        "Parent desktop process (pid=" + parentPid + ") is no longer running.");
                return;
            }
        }
    }

    private void triggerShutdown(String reason) {
        if (stopped.get() || !shutdownTriggered.compareAndSet(false, true)) {
            return;
        }
        log.warn("{} Shutting down local orchestrator to prevent orphaned process.", reason);
        shutdownAction.run();
    }

    private static boolean isProcessAlive(long pid) {
        return ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false);
    }

    private static void shutdownApplication(ConfigurableApplicationContext context) {
        // Failsafe timer guarantees termination even if a background request stalls Spring
        // shutdown.
        Thread haltFailsafe =
                new Thread(
                        () -> {
                            try {
                                Thread.sleep(HARD_HALT_GRACE_PERIOD.toMillis());
                            } catch (InterruptedException ignored) {
                                Thread.currentThread().interrupt();
                                return;
                            }
                            Runtime.getRuntime().halt(0);
                        },
                        "orchestrator-halt-failsafe");
        haltFailsafe.setDaemon(true);
        haltFailsafe.start();

        Thread exitThread =
                new Thread(
                        () -> {
                            int exitCode = 0;
                            try {
                                exitCode = SpringApplication.exit(context, () -> 0);
                            } catch (Exception ex) {
                                log.warn(
                                        "Graceful Spring shutdown threw an error: {}",
                                        ex.getMessage());
                            }
                            System.exit(exitCode);
                        },
                        "orchestrator-parent-exit");
        exitThread.setDaemon(true);
        exitThread.start();
    }
}
