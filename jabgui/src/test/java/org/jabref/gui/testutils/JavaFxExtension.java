package org.jabref.gui.testutils;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Predicate;
import java.util.function.Supplier;

import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.ContextMenu;
import javafx.stage.Stage;
import javafx.stage.Window;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

/// Initializes the JavaFX toolkit and invokes a test's JavaFX setup method before each test.
@NullMarked
public class JavaFxExtension implements BeforeEachCallback, AfterEachCallback {

    private static final int EVENT_DRAIN_PASSES = 5;
    private static final ReentrantLock TEST_LOCK = new ReentrantLock();
    private static final ConcurrentLinkedQueue<Throwable> ASYNCHRONOUS_FAILURES = new ConcurrentLinkedQueue<>();
    private static boolean toolkitInitialized;
    private static Thread.@Nullable UncaughtExceptionHandler previousFxUncaughtExceptionHandler;

    @BeforeAll
    static void beforeAll() {
        System.setProperty("glass.platform", "Headless");
        System.setProperty("prism.order", "sw");
    }

    @Override
    public void beforeEach(ExtensionContext context) throws Exception {
        TEST_LOCK.lock();
        try {
            initializeToolkit();
            ASYNCHRONOUS_FAILURES.clear();
            installFailureHandler();

            Object testInstance = context.getRequiredTestInstance();
            Stage stage = callAndWait(Stage::new);

            if (testInstance instanceof JavaFxTest javaFxTest) {
                invokeAndWait(() -> javaFxTest.start(stage));
            }
        } catch (InterruptedException | RuntimeException | Error exception) {
            TEST_LOCK.unlock();
            throw exception;
        }
    }

    @Override
    public void afterEach(ExtensionContext context) {
        try {
            awaitEvents();
        } finally {
            try {
                invokeAndWait(() -> List.copyOf(Window.getWindows()).forEach(Window::hide));
            } finally {
                try {
                    restoreFailureHandler();
                } finally {
                    TEST_LOCK.unlock();
                }
            }
        }
    }

    public static void invokeAndWait(Runnable action) {
        callAndWait(() -> {
            action.run();
            return true;
        });
    }

    public static void awaitEvents() {
        for (int pass = 0; pass < EVENT_DRAIN_PASSES; pass++) {
            invokeAndWait(() -> {
            });
        }
        throwAsynchronousFailures();
    }

    public static <T extends Node> List<T> lookupAll(Parent root, String selector, Class<T> nodeType) {
        return lookupAll(root, selector, nodeType, _ -> true);
    }

    public static <T extends Node> T lookup(Parent root, String selector, Class<T> nodeType) {
        return lookup(root, selector, nodeType, _ -> true);
    }

    public static <T extends Node> List<T> lookupAll(Parent root, String selector, Class<T> nodeType, Predicate<T> matcher) {
        return callAndWait(() -> root.lookupAll(selector).stream()
                                     .filter(nodeType::isInstance)
                                     .map(nodeType::cast)
                                     .filter(matcher)
                                     .toList());
    }

    public static <T extends Node> T lookup(Parent root, String selector, Class<T> nodeType, Predicate<T> matcher) {
        return lookupAll(root, selector, nodeType, matcher).stream()
                                                           .findFirst()
                                                           .orElseThrow();
    }

    private static void initializeToolkit() throws InterruptedException {
        if (toolkitInitialized) {
            return;
        }

        CountDownLatch toolkitStarted = new CountDownLatch(1);
        try {
            Platform.startup(toolkitStarted::countDown);
            toolkitStarted.await();
        } catch (IllegalStateException _) {
            // The toolkit was initialized by another JavaFX consumer in this test JVM.
        }
        Platform.setImplicitExit(false);
        // Creating the first control on the test thread deadlocks: JavaFX loads the default stylesheet on the
        // JavaFX thread at the same time, and both threads wait for each other's class initialization.
        invokeAndWait(ContextMenu::new);
        toolkitInitialized = true;
    }

    private static void installFailureHandler() {
        invokeAndWait(() -> {
            Thread fxApplicationThread = Thread.currentThread();
            previousFxUncaughtExceptionHandler = fxApplicationThread.getUncaughtExceptionHandler();
            fxApplicationThread.setUncaughtExceptionHandler((_, throwable) -> ASYNCHRONOUS_FAILURES.add(throwable));
        });
    }

    private static void restoreFailureHandler() {
        invokeAndWait(() -> {
            Thread fxApplicationThread = Thread.currentThread();
            Optional.ofNullable(previousFxUncaughtExceptionHandler)
                    .ifPresent(fxApplicationThread::setUncaughtExceptionHandler);
            previousFxUncaughtExceptionHandler = null;
        });
    }

    private static void throwAsynchronousFailures() {
        Throwable failure = ASYNCHRONOUS_FAILURES.poll();
        if (failure == null) {
            return;
        }

        AssertionError assertionError = new AssertionError("JavaFX asynchronous action failed", failure);
        while ((failure = ASYNCHRONOUS_FAILURES.poll()) != null) {
            assertionError.addSuppressed(failure);
        }
        throw assertionError;
    }

    private static <T> T callAndWait(Supplier<T> action) {
        if (Platform.isFxApplicationThread()) {
            return action.get();
        }

        FutureTask<T> future = new FutureTask<>(action::get);
        Platform.runLater(future);
        try {
            return future.get();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError("JavaFX test action was interrupted", exception);
        } catch (ExecutionException exception) {
            throw new AssertionError("JavaFX test action failed", exception.getCause());
        }
    }
}
