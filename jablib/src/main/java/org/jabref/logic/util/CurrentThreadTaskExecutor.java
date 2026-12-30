package org.jabref.logic.util;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/// Implementation of [TaskExecutor] that runs every task on the current thread, i.e. in a sequential order. This
/// class is not designed to be used in production but should make code involving asynchronous operations deterministic
/// and testable.
public class CurrentThreadTaskExecutor implements TaskExecutor {

    private final Set<DelayTaskThrottler> throttlers = Collections.newSetFromMap(new WeakHashMap<>());

    /// Executes the task on the current thread. The code is essentially taken from [javafx.concurrent.Task.TaskCallable#call()], but adapted to run sequentially.
    @Override
    public <V> Future<V> execute(BackgroundTask<V> task) {
        task.getOnRunning().run();
        try {
            final V result = task.call();
            if (!task.isCancelled()) {
                task.getOnSuccess().accept(result);
            }
            return CompletableFuture.completedFuture(result);
        } catch (Exception exception) {
            task.getOnException().accept(exception);
            return new FailedFuture<>(exception);
        }
    }

    @Override
    public <V> Future<?> schedule(BackgroundTask<V> task, long delay, TimeUnit unit) {
        return execute(task);
    }

    @Override
    public void shutdown() {
        throttlers.forEach(DelayTaskThrottler::shutdown);
    }

    @Override
    public DelayTaskThrottler createThrottler(int delay) {
        DelayTaskThrottler throttler = new DelayTaskThrottler(delay);
        throttlers.add(throttler);
        return throttler;
    }

    private record FailedFuture<T>(Throwable exception) implements Future<T> {

        @Override
        public T get() throws ExecutionException {
            throw new ExecutionException(exception);
        }

        @Override
        public T get(long timeout, TimeUnit unit) throws ExecutionException {
            return get();
        }

        @Override
        public boolean cancel(boolean mayInterruptIfRunning) {
            return false;
        }

        @Override
        public boolean isCancelled() {
            return false;
        }

        @Override
        public boolean isDone() {
            return true;
        }
    }
}
