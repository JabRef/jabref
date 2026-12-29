package org.jabref.logic.util;

import java.io.IOException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CurrentThreadTaskExecutorTest {

    private final CurrentThreadTaskExecutor taskExecutor = new CurrentThreadTaskExecutor();

    @Test
    void taskWithoutHandlersReturnsResult() throws ExecutionException, InterruptedException {
        assertEquals("result", BackgroundTask.wrap(() -> "result").executeWith(taskExecutor).get());
    }

    @Test
    void finishedHandlerRunsIfTaskWithoutFailureHandlerFails() {
        AtomicBoolean finished = new AtomicBoolean();
        Future<String> result = BackgroundTask.<String>wrap(() -> {
            throw new IOException("failure");
        }).onFinished(() -> finished.set(true)).executeWith(taskExecutor);

        assertTrue(finished.get());
        assertThrows(ExecutionException.class, result::get);
    }
}
