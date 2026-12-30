package org.jabref.logic.util;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

class DelayTaskThrottlerTest {

    @Test
    void cancelWithoutScheduledTaskDoesNotThrow() {
        DelayTaskThrottler throttler = new DelayTaskThrottler(200);
        try {
            assertDoesNotThrow(throttler::cancel);
        } finally {
            throttler.shutdown();
        }
    }

    @Test
    void cancelPreventsScheduledTaskExecution() throws InterruptedException {
        DelayTaskThrottler throttler = new DelayTaskThrottler(200);
        AtomicInteger executionCount = new AtomicInteger();
        try {
            throttler.schedule(executionCount::incrementAndGet);
            throttler.cancel();

            Thread.sleep(300);
            assertEquals(0, executionCount.get());
        } finally {
            throttler.shutdown();
        }
    }

    @Test
    void scheduleAfterCancelRunsNewTask() throws Exception {
        DelayTaskThrottler throttler = new DelayTaskThrottler(100);
        try {
            throttler.schedule(() -> {
            });
            throttler.cancel();

            CompletableFuture<String> result = new CompletableFuture<>();
            throttler.schedule(() -> result.complete("replacement"));

            assertEquals("replacement", result.get(5, TimeUnit.SECONDS));
        } finally {
            throttler.shutdown();
        }
    }

    @Test
    void scheduleAfterShutdownDoesNotThrow() {
        DelayTaskThrottler throttler = new DelayTaskThrottler(200);
        throttler.shutdown();

        assertDoesNotThrow(() -> throttler.schedule(() -> {
        }));
    }
}
