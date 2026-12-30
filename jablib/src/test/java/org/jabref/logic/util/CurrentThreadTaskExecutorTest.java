package org.jabref.logic.util;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CurrentThreadTaskExecutorTest {

    private final CurrentThreadTaskExecutor taskExecutor = new CurrentThreadTaskExecutor();

    @Test
    void taskWithoutHandlersReturnsResult() throws ExecutionException, InterruptedException {
        assertEquals("result", BackgroundTask.wrap(() -> "result").executeWith(taskExecutor).get());
    }

    @Test
    @ResourceLock(Resources.SYSTEM_ERR)
    void taskWithoutFailureHandlerRunsFinishedHandlerAndLogsOriginalFailure() {
        IOException failure = new IOException("Task failed without a failure handler");
        AtomicBoolean finished = new AtomicBoolean();
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        PrintStream originalError = System.err;
        Future<String> result;
        try (PrintStream capturedError = new PrintStream(output, true, StandardCharsets.UTF_8)) {
            System.setErr(capturedError);
            result = BackgroundTask.<String>wrap(() -> {
                throw failure;
            }).onFinished(() -> finished.set(true)).executeWith(taskExecutor);
        } finally {
            System.setErr(originalError);
        }

        assertTrue(finished.get());
        assertSame(failure, assertThrows(ExecutionException.class, result::get).getCause());
        String log = output.toString(StandardCharsets.UTF_8);
        assertTrue(log.contains("Unhandled exception: " + failure), log);
    }
}
