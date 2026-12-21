package com.desktopautomation.orchestrator.platform.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class ParentProcessWatchdogTest {

    @Test
    void triggersShutdownOnceWhenParentStdinPipeCloses() throws Exception {
        PipedOutputStream parentWriteEnd = new PipedOutputStream();
        PipedInputStream childReadEnd = new PipedInputStream(parentWriteEnd);
        CountDownLatch shutdownLatch = new CountDownLatch(1);
        AtomicInteger shutdownCount = new AtomicInteger();

        ParentProcessWatchdog watchdog =
                new ParentProcessWatchdog(
                        -1,
                        true,
                        childReadEnd,
                        pid -> true,
                        Duration.ofMillis(25),
                        () -> {
                            shutdownCount.incrementAndGet();
                            shutdownLatch.countDown();
                        });

        watchdog.start();
        assertThat(shutdownLatch.await(60, TimeUnit.MILLISECONDS)).isFalse();

        // Simulate abrupt parent crash closing the OS pipe descriptor.
        parentWriteEnd.close();

        assertThat(shutdownLatch.await(2, TimeUnit.SECONDS)).isTrue();
        assertThat(shutdownCount.get()).isEqualTo(1);
        watchdog.stop();
    }

    @Test
    void triggersShutdownWhenParentPidDisappearsDuringPolling() throws Exception {
        long currentPid = ProcessHandle.current().pid();
        AtomicBoolean alive = new AtomicBoolean(true);
        CountDownLatch shutdownLatch = new CountDownLatch(1);
        AtomicInteger shutdownCount = new AtomicInteger();

        ParentProcessWatchdog watchdog =
                new ParentProcessWatchdog(
                        currentPid,
                        false,
                        new ByteArrayInputStream(new byte[0]),
                        pid -> alive.get(),
                        Duration.ofMillis(25),
                        () -> {
                            shutdownCount.incrementAndGet();
                            shutdownLatch.countDown();
                        });

        watchdog.start();
        assertThat(shutdownLatch.await(60, TimeUnit.MILLISECONDS)).isFalse();

        alive.set(false);

        assertThat(shutdownLatch.await(2, TimeUnit.SECONDS)).isTrue();
        assertThat(shutdownCount.get()).isEqualTo(1);
        watchdog.stop();
    }

    @Test
    void staysIdleWhenStandaloneWithoutParentPidOrStdinWatch() throws Exception {
        CountDownLatch shutdownLatch = new CountDownLatch(1);

        ParentProcessWatchdog watchdog =
                new ParentProcessWatchdog(
                        -1,
                        false,
                        new ByteArrayInputStream(new byte[0]),
                        pid -> false,
                        Duration.ofMillis(20),
                        shutdownLatch::countDown);

        watchdog.start();
        assertThat(shutdownLatch.await(80, TimeUnit.MILLISECONDS)).isFalse();
        watchdog.stop();
    }
}
