package org.jabref.logic.util;

import java.util.concurrent.Callable;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;

import javafx.beans.property.BooleanProperty;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;

import com.tobiasdiez.easybind.EasyBind;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/// This class is essentially a wrapper around [javafx.concurrent.Task].
///
/// A task created here is to be submitted to `#execute(BackgroundTask)` to submit.
/// BackgroundTask class is mostly injected by `@Inject TaskExecutor` or provided during class initialization.
///
/// We take the opportunity and implement a fluid interface.
///
/// Example (for using the fluent interface)
///
///     BackgroundTask.wrap(() -> ...).showToUser(true).onRunning(() -> ...).onSuccess(() -> ...).onFailure(() -> ...).executeWith(taskExecutor);
///
/// Background: The task executor one takes care to show it in the UI. See `org.jabref.gui.StateManager#addBackgroundTask(BackgroundTask, Task)` for details.
///
/// We cannot use [javafx.concurrent.Task] directly since it runs certain update notifications on the JavaFX thread,
/// and so makes testing harder.
///
/// TODO: Think of migrating to <a href="https://github.com/ReactiveX/RxJava#simple-background-computation">RxJava</a>;
///       <a href="https://www.baeldung.com/java-completablefuture">CompletableFuture</a> do not seem to support everything.
///       If this is not possible, add an @implNote why.
///
/// @param <V> type of the return value of the task
public abstract class BackgroundTask<V> {

    private static final Logger LOGGER = LoggerFactory.getLogger(BackgroundTask.class);
    private static final Consumer<Exception> DEFAULT_FAILURE_HANDLER = exception -> LOGGER.error("Unhandled exception", exception);

    private Runnable onRunning = () -> {
    };
    private Consumer<V> onSuccess = _ -> {
    };
    private Consumer<Exception> onException = DEFAULT_FAILURE_HANDLER;
    private Runnable onFinished = () -> {
    };
    private final BooleanProperty isCancelled = new SimpleBooleanProperty(false);
    private final BooleanProperty mayInterruptIfRunning = new SimpleBooleanProperty(true);
    private final ObjectProperty<BackgroundProgress> progress = new SimpleObjectProperty<>(new BackgroundProgress(0, 0));
    private final StringProperty message = new SimpleStringProperty("");
    private final StringProperty title = new SimpleStringProperty(this.getClass().getSimpleName());
    private final DoubleProperty workDonePercentage = new SimpleDoubleProperty(0);
    private final BooleanProperty showToUser = new SimpleBooleanProperty(false);
    private final BooleanProperty willBeRecoveredAutomatically = new SimpleBooleanProperty(false);
    private boolean failureShownByCaller;

    public BackgroundTask() {
        workDonePercentage.bind(EasyBind.map(progress, BackgroundTask.BackgroundProgress::getWorkDonePercentage));
    }

    public static <V> BackgroundTask<V> wrap(Callable<V> callable) {
        return new BackgroundTask<>() {
            @Override
            public V call() throws Exception {
                return callable.call();
            }
        };
    }

    public static BackgroundTask<Void> wrap(Runnable runnable) {
        return new BackgroundTask<>() {
            @Override
            public Void call() {
                runnable.run();
                return null;
            }
        };
    }

    private static <T> Consumer<T> chain(Runnable first, Consumer<T> second) {
        return result -> {
            first.run();
            second.accept(result);
        };
    }

    public boolean isCancelled() {
        return isCancelled.get();
    }

    public void cancel() {
        this.cancel(true);
    }

    public void cancel(boolean mayInterruptIfRunning) {
        LOGGER.debug("Canceling task (mayInterruptIfRunning: {})", mayInterruptIfRunning);
        this.mayInterruptIfRunning.set(mayInterruptIfRunning);
        this.isCancelled.set(true);
    }

    public BooleanProperty mayInterruptIfRunningProperty() {
        return mayInterruptIfRunning;
    }

    public BooleanProperty isCancelledProperty() {
        return isCancelled;
    }

    public StringProperty messageProperty() {
        return message;
    }

    public StringProperty titleProperty() {
        return title;
    }

    public BackgroundTask<V> setTitle(String title) {
        this.title.set(title);
        return this;
    }

    public double getWorkDonePercentage() {
        return workDonePercentage.get();
    }

    public DoubleProperty workDonePercentageProperty() {
        return workDonePercentage;
    }

    protected BackgroundProgress getProgress() {
        return progress.get();
    }

    public ObjectProperty<BackgroundProgress> progressProperty() {
        return progress;
    }

    public boolean showToUser() {
        return showToUser.get();
    }

    public BooleanProperty showToUserProperty() {
        return showToUser;
    }

    public BackgroundTask<V> showToUser(boolean show) {
        showToUser.set(show);
        return this;
    }

    public boolean willBeRecoveredAutomatically() {
        return willBeRecoveredAutomatically.get();
    }

    public BackgroundTask<V> willBeRecoveredAutomatically(boolean willBeRecoveredAutomatically) {
        this.willBeRecoveredAutomatically.set(willBeRecoveredAutomatically);
        return this;
    }

    /// Tells whether the caller shows a failure of this task to the user itself.
    ///
    /// The notification center uses this for visible tasks (see [#showToUser(boolean)]):
    /// if `true`, the notification of a failed task is removed, because the error already reaches the user through the [#onFailure(Consumer)] consumer;
    /// if `false`, the notification turns into an error notification, so the failure is not lost.
    ///
    /// @return `true` if the [#onFailure(Consumer)] consumer shows the error to the user
    public boolean failureShownByCaller() {
        return failureShownByCaller;
    }

    /// Declares whether the [#onFailure(Consumer)] consumer shows the error to the user, for example in a dialog.
    ///
    /// Set it to `true` only if the consumer really shows the error.
    /// Otherwise, keep the default `false`, so that a failed visible task shows an error notification instead of failing silently.
    ///
    /// @param failureShownByCaller `true` if the [#onFailure(Consumer)] consumer shows the error to the user
    /// @see #failureShownByCaller()
    public BackgroundTask<V> failureShownByCaller(boolean failureShownByCaller) {
        this.failureShownByCaller = failureShownByCaller;
        return this;
    }

    /// Sets the [Runnable] that is invoked after the task is started.
    public BackgroundTask<V> onRunning(Runnable onRunning) {
        this.onRunning = onRunning;
        return this;
    }

    /// Carry a consumer to a running runnable and invoke it after the task is started.
    public BackgroundTask<V> consumeOnRunning(Consumer<BackgroundTask<V>> onRunningConsumer) {
        return this.onRunning(() -> onRunningConsumer.accept(this));
    }

    /// Sets the [Consumer] that is invoked after the task is successfully finished.
    /// The consumer always runs on the JavaFX thread.
    public BackgroundTask<V> onSuccess(Consumer<V> onSuccess) {
        this.onSuccess = onSuccess;
        return this;
    }

    public abstract V call() throws Exception;

    public Runnable getOnRunning() {
        return onRunning;
    }

    public Consumer<V> getOnSuccess() {
        return chain(onFinished, onSuccess);
    }

    public Consumer<Exception> getOnException() {
        return chain(onFinished, onException);
    }

    public boolean hasCustomFailureHandler() {
        return onException != DEFAULT_FAILURE_HANDLER;
    }

    /// Sets the [Consumer] that is invoked after the task has failed with an exception.
    /// The consumer always runs on the JavaFX thread.
    public BackgroundTask<V> onFailure(Consumer<Exception> onException) {
        this.onException = onException;
        return this;
    }

    public Future<V> executeWith(TaskExecutor taskExecutor) {
        return taskExecutor.execute(this);
    }

    public Future<?> scheduleWith(TaskExecutor taskExecutor, long delay, TimeUnit unit) {
        return taskExecutor.schedule(this, delay, unit);
    }

    /// Sets the [Runnable] that is invoked after the task is finished, irrespectively if it was successful or
    /// failed with an error.
    public BackgroundTask<V> onFinished(Runnable onFinished) {
        this.onFinished = onFinished;
        return this;
    }

    /// Creates a [BackgroundTask] that first runs this task and based on the result runs a second task.
    ///
    /// @param nextTaskFactory the function that creates the new task
    /// @param <T>             type of the return value of the second task
    public <T> BackgroundTask<T> then(Function<V, BackgroundTask<T>> nextTaskFactory) {
        return new BackgroundTask<>() {
            @Override
            public T call() throws Exception {
                V result = BackgroundTask.this.call();
                BackgroundTask<T> nextTask = nextTaskFactory.apply(result);
                EasyBind.subscribe(nextTask.progressProperty(), this::updateProgress);
                return nextTask.call();
            }
        };
    }

    /// Creates a [BackgroundTask] that first runs this task and based on the result runs a second task.
    ///
    /// @param nextOperation the function that performs the next operation
    /// @param <T>           type of the return value of the second task
    public <T> BackgroundTask<T> thenRun(Function<V, T> nextOperation) {
        return new BackgroundTask<>() {
            @Override
            public T call() throws Exception {
                V result = BackgroundTask.this.call();
                BackgroundTask<T> nextTask = BackgroundTask.wrap(() -> nextOperation.apply(result));
                EasyBind.subscribe(nextTask.progressProperty(), this::updateProgress);
                return nextTask.call();
            }
        };
    }

    /// Creates a [BackgroundTask] that first runs this task and based on the result runs a second task.
    ///
    /// @param nextOperation the function that performs the next operation
    public BackgroundTask<Void> thenRun(Consumer<V> nextOperation) {
        return new BackgroundTask<>() {
            @Override
            public Void call() throws Exception {
                V result = BackgroundTask.this.call();
                BackgroundTask<Void> nextTask = BackgroundTask.wrap(() -> nextOperation.accept(result));
                EasyBind.subscribe(nextTask.progressProperty(), this::updateProgress);
                return nextTask.call();
            }
        };
    }

    protected void updateProgress(BackgroundProgress newProgress) {
        progress.setValue(newProgress);
    }

    public void updateProgress(double workDone, double max) {
        updateProgress(new BackgroundProgress(workDone, max));
    }

    public void updateMessage(String newMessage) {
        message.setValue(newMessage);
    }

    public BackgroundTask<V> withInitialMessage(String message) {
        updateMessage(message);
        return this;
    }

    public record BackgroundProgress(
            double workDone,
            double max) {

        public double getWorkDonePercentage() {
            if (max == 0) {
                return 0;
            } else {
                return workDone / max;
            }
        }
    }
}
