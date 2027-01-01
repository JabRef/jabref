package org.jabref.gui.util;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import javafx.application.Platform;
import javafx.concurrent.Task;

import org.jabref.gui.StateManager;
import org.jabref.logic.util.BackgroundTask;
import org.jabref.logic.util.DelayTaskThrottler;
import org.jabref.logic.util.TaskExecutor;

import com.airhacks.afterburner.injection.Injector;
import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/// A very simple implementation of the [TaskExecutor] interface.
/// Every submitted task is invoked in a separate thread.
///
/// In case something does not interact well with JavaFX, you can use the [org.jabref.logic.util.HeadlessExecutorService]
public class UiTaskExecutor implements TaskExecutor {

    private static final Logger LOGGER = LoggerFactory.getLogger(UiTaskExecutor.class);

    private final ExecutorService executor = Executors.newFixedThreadPool(5);
    private final ScheduledExecutorService scheduledExecutor = Executors.newScheduledThreadPool(2);
    private final Set<DelayTaskThrottler> throttlers = Collections.newSetFromMap(new WeakHashMap<>());

    public static <V> V runInJavaFXThread(Callable<V> callable) {
        if (Platform.isFxApplicationThread()) {
            try {
                return callable.call();
            } catch (Exception e) {
                LOGGER.error("Problem executing call", e);
                return null;
            }
        }

        FutureTask<V> task = new FutureTask<>(callable);

        Platform.runLater(task);

        try {
            return task.get();
        } catch (InterruptedException | ExecutionException e) {
            LOGGER.error("Problem running in fx thread", e);
            return null;
        }
    }

    /// Runs a callable on the JavaFX application thread and returns its result.
    /// Runs it immediately if the caller is already on that thread.
    ///
    /// [#runAndWaitInJavaFXThread(Runnable)] is for actions with no return value.
    /// [#runInJavaFXThread(Callable)] logs failures and interruptions and returns `null` in either case.
    /// This method propagates both exceptions to the caller.
    ///
    /// @param callable the operation to run
    /// @param <V>      the type of the result
    /// @return the result of the callable
    /// @throws ExecutionException   if the callable fails
    /// @throws InterruptedException if the caller is interrupted while waiting. A queued callable is
    /// canceled before it starts. A callable already running on the JavaFX thread can finish.
    public static <V> V callAndWaitInJavaFXThread(Callable<V> callable) throws ExecutionException, InterruptedException {
        FutureTask<V> task = new FutureTask<>(callable);
        if (Platform.isFxApplicationThread()) {
            task.run();
        } else {
            Platform.runLater(task);
        }
        try {
            return task.get();
        } catch (InterruptedException e) {
            task.cancel(false);
            throw e;
        }
    }

    /// Runs the specified [Runnable] on the JavaFX application thread and waits for completion.
    ///
    /// @param action the [Runnable] to run
    /// @throws NullPointerException if `action` is `null`
    public static void runAndWaitInJavaFXThread(@NonNull Runnable action) {
        // Run synchronously on JavaFX thread
        if (Platform.isFxApplicationThread()) {
            action.run();
            return;
        }

        // Queue on JavaFX thread and wait for completion
        final CountDownLatch doneLatch = new CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                action.run();
            } finally {
                doneLatch.countDown();
            }
        });

        try {
            doneLatch.await();
        } catch (InterruptedException e) {
            LOGGER.error("Problem running action on JavaFX thread", e);
        }
    }

    /// Runs the specified [Runnable] on the JavaFX application thread and waits for completion.
    ///
    /// Unlike [#runAndWaitInJavaFXThread(Runnable)], this method propagates an exception raised
    /// by the action to the waiting thread.
    ///
    /// @param action the [Runnable] to run
    /// @throws ExecutionException if the action fails
    public static void runAndWaitInJavaFXThreadWithFailurePropagation(@NonNull Runnable action) throws ExecutionException {
        FutureTask<Void> task = new FutureTask<>(action, null);
        if (Platform.isFxApplicationThread()) {
            task.run();
        } else {
            try {
                Platform.runLater(task);
            } catch (RuntimeException exception) {
                throw new ExecutionException(exception);
            }
        }

        boolean interrupted = false;
        try {
            while (true) {
                try {
                    task.get();
                    return;
                } catch (InterruptedException _) {
                    interrupted = true;
                }
            }
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /// Runs the runnable later. This will guarantee that it runs on the FX UI Thread.
    ///
    /// @param runnable runnable BackgroundTask to run
    public static void runInJavaFXThread(Runnable runnable) {
        Platform.runLater(runnable);
    }

    /// Runs the runnable now, when we are already on the FX UI Thread, or later if we are not.
    ///
    /// @param runnable runnable BackgroundTask to run
    public static void runNowOrInJavaFXThread(Runnable runnable) {
        if (Platform.isFxApplicationThread()) {
            runnable.run();
            return;
        }
        Platform.runLater(runnable);
    }

    /// This will convert the given [BackgroundTask] to a JavaFX [Task]
    /// The JavaFX task executes the call method a background thread and the onFailed onSucceed on the FX UI thread
    ///
    /// @param task the BackgroundTask to run
    /// @param <V>  The background task type
    /// @return Future of a JavaFX Task which will execute the call method a background thread
    @Override
    public <V> Future<V> execute(BackgroundTask<V> task) {
        Task<V> javafxTask = getJavaFXTask(task);

        StateManager stateManager = Injector.instantiateModelOrService(StateManager.class);
        task.showToUserProperty().subscribe(showToUser -> {
            if (showToUser) {
                if (stateManager != null) {
                    runInJavaFXThread(() -> stateManager.addBackgroundTask(task, javafxTask));
                } else {
                    LOGGER.info("Background task visible without GUI");
                }
            }
        });
        return execute(javafxTask);
    }

    /// Runs the given task and returns a Future representing that task. Usually, you want to use the other method [#execute(BackgroundTask)].
    ///
    /// @param <V>  type of return value of the task
    /// @param task the task to run
    public <V> Future<V> execute(Task<V> task) {
        executor.submit(task);
        return task;
    }

    @Override
    public <V> Future<?> schedule(BackgroundTask<V> task, long delay, TimeUnit unit) {
        return scheduledExecutor.schedule(getJavaFXTask(task), delay, unit);
    }

    /// Shuts everything down. After termination, this method returns.
    @Override
    public void shutdown() {
        StateManager stateManager = Injector.instantiateModelOrService(StateManager.class);
        if (stateManager != null) {
            stateManager.getBackgroundTasks().stream().filter(task -> !task.isDone()).forEach(Task::cancel);
        }
        executor.shutdownNow();
        scheduledExecutor.shutdownNow();
        throttlers.forEach(DelayTaskThrottler::shutdown);
    }

    @Override
    public DelayTaskThrottler createThrottler(int delay) {
        DelayTaskThrottler throttler = new DelayTaskThrottler(delay);
        throttlers.add(throttler);
        return throttler;
    }

    /// Generates a wrapper with a JavaFX [Task] for our BackgroundTask monitoring the progress based on the data given from the task.
    /// `call` is routed to the given task object.
    ///
    /// @param task the BackgroundTask to wrap
    /// @return a new Javafx Task object
    public static <V> Task<V> getJavaFXTask(BackgroundTask<V> task) {
        Task<V> javaTask = new Task<>() {
            {
                this.updateMessage(task.messageProperty().get());
                this.updateTitle(java.util.Objects.toString(task.titleProperty().get(), ""));
                BindingsHelper.subscribeFuture(task.progressProperty(), progress -> updateProgress(progress.workDone(), progress.max()));
                BindingsHelper.subscribeFuture(task.messageProperty(), this::updateMessage);
                BindingsHelper.subscribeFuture(task.titleProperty(), this::updateTitle);
                BindingsHelper.subscribeFuture(task.isCancelledProperty(), cancelled -> {
                    if (cancelled) {
                        cancel(task.mayInterruptIfRunningProperty().get());
                    }
                });
                setOnCancelled(_ -> task.cancel());
            }

            @Override
            protected V call() throws Exception {
                // this requires that background task call is public as it's in another package
                return task.call();
            }
        };
        Runnable onRunning = task.getOnRunning();
        javaTask.setOnRunning(_ -> onRunning.run());
        Consumer<V> onSuccess = task.getOnSuccess();
        javaTask.setOnSucceeded(_ -> {
            // Set to 100% completed on completion
            task.updateProgress(1, 1);

            if (!javaTask.isCancelled()) {
                onSuccess.accept(javaTask.getValue());
            }
        });
        Consumer<Exception> onException = task.getOnException();
        boolean hasCustomFailureHandler = task.hasCustomFailureHandler();
        javaTask.setOnFailed(_ -> {
            // [impl->req~ux.background-tasks.default-failure-logging~1]
            // [impl->req~ux.background-tasks.custom-failure-logging~1]
            Throwable failure = javaTask.getException();
            if (hasCustomFailureHandler) {
                // A custom handler may only report the error in the UI.
                LOGGER.warn("Background task failed", failure);
            }
            onException.accept(convertToException(failure));
        });
        return javaTask;
    }

    private static Exception convertToException(Throwable throwable) {
        if (throwable instanceof Exception exception) {
            return exception;
        } else {
            return new Exception(throwable);
        }
    }
}
