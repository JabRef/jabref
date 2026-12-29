package org.jabref.logic.util;

import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/// This class allows to throttle a list of tasks.
/// Use case: you have an event that occurs often, and every time you want to invoke the same task.
/// However, if a lot of events happen in a relatively short time span, then only one task should be invoked.
///
/// @implNote Once [#schedule(Runnable)] is called, the task is delayed for a given time span.
/// If during this time, [#schedule(Runnable)] is called again, then the original task is canceled and the new one scheduled.
public class DelayTaskThrottler {

    private static final Logger LOGGER = LoggerFactory.getLogger(DelayTaskThrottler.class);

    private final ScheduledThreadPoolExecutor executor;

    private int delay;

    private Future<?> scheduledTask = CompletableFuture.completedFuture(null);

    /// @param delay delay in milliseconds
    public DelayTaskThrottler(int delay) {
        this.delay = delay;
        this.executor = new ScheduledThreadPoolExecutor(1);
        this.executor.setRemoveOnCancelPolicy(true);
        this.executor.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
    }

    /// @return the scheduled task, empty if the throttler does not accept tasks anymore
    public Optional<ScheduledFuture<?>> schedule(Runnable command) {
        cancel();
        try {
            ScheduledFuture<?> future = executor.schedule(command, delay, TimeUnit.MILLISECONDS);
            scheduledTask = future;
            return Optional.of(future);
        } catch (RejectedExecutionException _) {
            LOGGER.debug("Rejecting while another process is already running.");
            return Optional.empty();
        }
    }

    /// @return the scheduled task, empty if the throttler does not accept tasks anymore
    public <T> Optional<ScheduledFuture<?>> scheduleTask(Callable<?> command) {
        cancel();
        try {
            ScheduledFuture<?> future = executor.schedule(command, delay, TimeUnit.MILLISECONDS);
            scheduledTask = future;
            return Optional.of(future);
        } catch (RejectedExecutionException _) {
            LOGGER.debug("Rejecting while another process is already running.");
            return Optional.empty();
        }
    }

    /// Execute scheduled Runnable early
    public void execute(Runnable command) {
        delay = 0;
        schedule(command);
    }

    /// Cancel scheduled Runnable gracefully
    public void cancel() {
        scheduledTask.cancel(false);
    }

    /// Shuts everything down. Upon termination, this method returns.
    public void shutdown() {
        LOGGER.trace("Gracefully shutting down DelayTaskThrottler");
        HeadlessExecutorService.gracefullyShutdown("ScheduledThreadPoolExecutor of DelayTaskThrottler", executor, 15);
    }
}
