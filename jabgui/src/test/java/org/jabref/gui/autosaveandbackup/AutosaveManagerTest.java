package org.jabref.gui.autosaveandbackup;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import org.jabref.logic.util.CoarseChangeFilter;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.event.FieldChangedEvent;
import org.jabref.model.entry.field.StandardField;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@NullMarked
class AutosaveManagerTest {

    private final BibDatabaseContext databaseContext = new BibDatabaseContext();

    @AfterEach
    void tearDown() {
        AutosaveManager.shutdown(databaseContext);
    }

    // [utest->req~jabgui.autosaveandbackup.autosave-listens~1]
    @Test
    void startListensToChangesAndShutdownStops() {
        CoarseChangeFilter coarseChangeFilter = mock(CoarseChangeFilter.class);

        AutosaveManager autosaveManager = AutosaveManager.start(databaseContext, coarseChangeFilter, () -> false);
        verify(coarseChangeFilter).registerListener(autosaveManager);

        AutosaveManager.shutdown(databaseContext);
        verify(coarseChangeFilter).unregisterListener(autosaveManager);
    }

    @Test
    void minorChangeMarksSavePending() {
        AutosaveManager autosaveManager = AutosaveManager.start(databaseContext, mock(CoarseChangeFilter.class), () -> false);
        assertFalse(autosaveManager.isSavePending());

        // A single typed character, which the filter marks as minor
        FieldChangedEvent keystroke = new FieldChangedEvent(new BibEntry(), StandardField.TITLE, "T", "");
        keystroke.setFiltered(true);
        autosaveManager.listen(keystroke);

        assertTrue(autosaveManager.isSavePending());
        AutosaveManager.shutdown(databaseContext);
    }

    @Test
    void requestedSaveIsPendingWithoutAChange() {
        AutosaveManager autosaveManager = AutosaveManager.start(databaseContext, mock(CoarseChangeFilter.class), () -> false);

        AutosaveManager.requestSave(databaseContext);

        assertTrue(autosaveManager.isSavePending());
    }

    @Test
    void shutdownTerminatesExecutorAndCancelsPeriodicTask() throws InterruptedException {
        try (ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(2)) {
            AutosaveManager manager = new AutosaveManager(databaseContext, mock(CoarseChangeFilter.class), () -> false, executor);
            try {
                manager.listen(new FieldChangedEvent(new BibEntry(), StandardField.TITLE, "T", ""));

                manager.shutdown();

                assertTrue(executor.isShutdown());
                assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));
                assertEquals(List.of(), List.copyOf(executor.getQueue()));
                assertFalse(manager.isSavePending());
            } finally {
                manager.shutdown();
            }
        }
    }

    /// The save waits for the JavaFX thread to apply save actions, while that thread shuts the manager down.
    // [utest->req~jabgui.autosaveandbackup.autosave-shutdown~1]
    // [utest->req~jabgui.autosaveandbackup.direct-save-callback~1]
    @Test
    void shutdownNeitherWaitsForARunningSaveNorInterruptsIt() throws Exception {
        CountDownLatch saveStarted = new CountDownLatch(1);
        CountDownLatch javaFxThreadAvailable = new CountDownLatch(1);
        CompletableFuture<Boolean> saveCompleted = new CompletableFuture<>();
        BooleanSupplier saveOperation = () -> {
            saveStarted.countDown();
            try {
                saveCompleted.complete(javaFxThreadAvailable.await(10, TimeUnit.SECONDS));
            } catch (InterruptedException e) {
                saveCompleted.completeExceptionally(e);
            }
            return false;
        };
        try (ScheduledThreadPoolExecutor executor = new ImmediateExecutor()) {
            AutosaveManager manager = new AutosaveManager(databaseContext, mock(CoarseChangeFilter.class), saveOperation, executor);
            manager.listen(new FieldChangedEvent(new BibEntry(), StandardField.TITLE, "T", ""));
            assertTrue(saveStarted.await(5, TimeUnit.SECONDS));

            assertTimeoutPreemptively(Duration.ofSeconds(5), () -> manager.shutdown());

            javaFxThreadAvailable.countDown();
            assertEquals(true, saveCompleted.get(5, TimeUnit.SECONDS));
        }
    }

    /// Runs the periodic task without the delay used in production.
    private static class ImmediateExecutor extends ScheduledThreadPoolExecutor {
        ImmediateExecutor() {
            super(1);
        }

        @Override
        public ScheduledFuture<?> scheduleAtFixedRate(Runnable command, long initialDelay, long period, TimeUnit unit) {
            return super.scheduleAtFixedRate(command, 0, 10, TimeUnit.MILLISECONDS);
        }
    }

    // [utest->req~jabgui.autosaveandbackup.preserve-external-edits~1]
    // [utest->req~jabgui.autosaveandbackup.direct-save-callback~1]
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void onlyADeferredSaveStaysPending(boolean deferred) {
        ScheduledThreadPoolExecutor executor = mock(ScheduledThreadPoolExecutor.class);
        AutosaveManager manager = new AutosaveManager(databaseContext, mock(CoarseChangeFilter.class), () -> deferred, executor);
        ArgumentCaptor<Runnable> callback = ArgumentCaptor.forClass(Runnable.class);
        verify(executor).scheduleAtFixedRate(callback.capture(), anyLong(), anyLong(), eq(TimeUnit.SECONDS));
        manager.listen(new FieldChangedEvent(new BibEntry(), StandardField.TITLE, "T", ""));

        callback.getValue().run();

        assertEquals(deferred, manager.isSavePending());
    }

    // [utest->req~jabgui.autosaveandbackup.direct-save-callback~1]
    @Test
    void callbackExceptionKeepsSavePendingForTheNextTick() {
        ScheduledThreadPoolExecutor executor = mock(ScheduledThreadPoolExecutor.class);
        BooleanSupplier saveOperation = mock();
        when(saveOperation.getAsBoolean()).thenThrow(new IllegalArgumentException("Unexpected save failure")).thenReturn(false);
        AutosaveManager manager = new AutosaveManager(databaseContext, mock(CoarseChangeFilter.class), saveOperation, executor);
        ArgumentCaptor<Runnable> callback = ArgumentCaptor.forClass(Runnable.class);
        verify(executor).scheduleAtFixedRate(callback.capture(), anyLong(), anyLong(), eq(TimeUnit.SECONDS));
        manager.listen(new FieldChangedEvent(new BibEntry(), StandardField.TITLE, "T", ""));

        callback.getValue().run();
        assertTrue(manager.isSavePending());

        callback.getValue().run();
        verify(saveOperation, times(2)).getAsBoolean();
        assertFalse(manager.isSavePending());
    }

    // [utest->req~jabgui.autosaveandbackup.direct-save-callback~1]
    @Test
    void editMadeDuringSuccessfulSaveStaysPending() {
        ScheduledThreadPoolExecutor executor = mock(ScheduledThreadPoolExecutor.class);
        BooleanSupplier saveOperation = mock();
        AutosaveManager manager = new AutosaveManager(databaseContext, mock(CoarseChangeFilter.class), saveOperation, executor);
        ArgumentCaptor<Runnable> callback = ArgumentCaptor.forClass(Runnable.class);
        verify(executor).scheduleAtFixedRate(callback.capture(), anyLong(), anyLong(), eq(TimeUnit.SECONDS));
        BibEntry entry = new BibEntry();
        when(saveOperation.getAsBoolean()).thenAnswer(_ -> {
            manager.listen(new FieldChangedEvent(entry, StandardField.TITLE, "Title", "T"));
            return false;
        }).thenReturn(false);
        manager.listen(new FieldChangedEvent(entry, StandardField.TITLE, "T", ""));

        callback.getValue().run();
        assertTrue(manager.isSavePending());

        callback.getValue().run();
        assertFalse(manager.isSavePending());
    }

    // [utest->req~jabgui.autosaveandbackup.direct-save-callback~1]
    @Test
    void queuedCallbackDoesNotSaveAfterShutdown() {
        ScheduledThreadPoolExecutor executor = mock(ScheduledThreadPoolExecutor.class);
        AtomicInteger saves = new AtomicInteger();
        AutosaveManager manager = new AutosaveManager(databaseContext, mock(CoarseChangeFilter.class), () -> {
            saves.incrementAndGet();
            return false;
        }, executor);
        ArgumentCaptor<Runnable> callback = ArgumentCaptor.forClass(Runnable.class);
        verify(executor).scheduleAtFixedRate(callback.capture(), anyLong(), anyLong(), eq(TimeUnit.SECONDS));

        try {
            manager.listen(new FieldChangedEvent(new BibEntry(), StandardField.TITLE, "T", ""));
            callback.getValue().run();
            assertEquals(1, saves.get());

            manager.listen(new FieldChangedEvent(new BibEntry(), StandardField.TITLE, "Ti", "T"));
            manager.shutdown();
            verify(executor).shutdown();
            when(executor.isShutdown()).thenReturn(true);

            // A change notification already in flight can still reach the unregistered listener.
            manager.listen(new FieldChangedEvent(new BibEntry(), StandardField.TITLE, "Tit", "Ti"));
            callback.getValue().run();

            assertEquals(1, saves.get());
        } finally {
            manager.shutdown();
        }
    }
}
