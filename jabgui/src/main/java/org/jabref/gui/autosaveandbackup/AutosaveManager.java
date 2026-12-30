package org.jabref.gui.autosaveandbackup;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

import org.jabref.logic.util.CoarseChangeFilter;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.database.event.BibDatabaseContextChangedEvent;

import com.google.common.eventbus.Subscribe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/// Coalesces library changes and calls the save operation on the next scheduled tick.
/// A deferred save remains pending for a later tick.
public class AutosaveManager {

    private static final Logger LOGGER = LoggerFactory.getLogger(AutosaveManager.class);

    private static final int DELAY_BETWEEN_AUTOSAVE_ATTEMPTS_IN_SECONDS = 31;

    private static Set<AutosaveManager> runningInstances = new HashSet<>();

    private final BibDatabaseContext bibDatabaseContext;

    private final ScheduledThreadPoolExecutor executor;
    private final CoarseChangeFilter coarseChangeFilter;
    private final BooleanSupplier saveOperation;
    private final AtomicBoolean needsSave = new AtomicBoolean(false);

    private AutosaveManager(BibDatabaseContext bibDatabaseContext, CoarseChangeFilter coarseChangeFilter, BooleanSupplier saveOperation) {
        this(bibDatabaseContext, coarseChangeFilter, saveOperation, new ScheduledThreadPoolExecutor(2));
    }

    // [impl->req~jabgui.autosaveandbackup.direct-save-callback~1]
    AutosaveManager(BibDatabaseContext bibDatabaseContext, CoarseChangeFilter coarseChangeFilter, BooleanSupplier saveOperation, ScheduledThreadPoolExecutor executor) {
        this.bibDatabaseContext = bibDatabaseContext;
        this.coarseChangeFilter = coarseChangeFilter;
        this.saveOperation = saveOperation;

        this.executor = executor;
        this.executor.scheduleAtFixedRate(
                this::saveIfPending,
                DELAY_BETWEEN_AUTOSAVE_ATTEMPTS_IN_SECONDS,
                DELAY_BETWEEN_AUTOSAVE_ATTEMPTS_IN_SECONDS,
                TimeUnit.SECONDS);
    }

    /// Runs on the scheduler thread. The callback can wait for JavaFX, so invoke it after releasing the scheduler lock.
    private void saveIfPending() {
        if (!shouldSaveNow()) {
            return;
        }

        boolean retry;
        try {
            retry = saveOperation.getAsBoolean();
        } catch (RuntimeException e) {
            LOGGER.error("Autosave callback failed", e);
            retry = true;
        }

        if (retry) {
            needsSave.set(true);
        }
    }

    /// Every change counts, including the keystrokes the filter marks as minor: the filter exists to spare listeners
    /// expensive work per keystroke, but a flag is cheap and the timer throttles the saves anyway. Ignoring minor
    /// changes would leave a field the user only types in unsaved until the user moves to another field.
    @Subscribe
    public void listen(@SuppressWarnings("unused") BibDatabaseContextChangedEvent event) {
        needsSave.set(true);
    }

    boolean isSavePending() {
        return needsSave.get();
    }

    /// Serialized with [#shutdown]. A shutdown right after this returned `true` cannot stop the save anymore; the
    /// save operation refuses to save a library whose tab is being closed.
    private synchronized boolean shouldSaveNow() {
        // Clear before saving, so a change arriving while the save runs is not lost
        return !executor.isShutdown() && needsSave.getAndSet(false);
    }

    /// Neither waits for a running save nor interrupts it: the save may itself be waiting for the calling JavaFX thread.
    // [impl->req~jabgui.autosaveandbackup.autosave-shutdown~1]
    synchronized void shutdown() {
        executor.shutdown();
        needsSave.set(false);
        try {
            coarseChangeFilter.unregisterListener(this);
        } catch (IllegalArgumentException _) {
            // ignore exception if the listener was not registered before
        }
        runningInstances.remove(this);
    }

    /// Starts periodic autosave for the library.
    /// [impl->req~jabgui.autosaveandbackup.autosave-listens~1]
    ///
    /// @param bibDatabaseContext library to autosave
    /// @param coarseChangeFilter source of library change notifications
    /// @param saveOperation      save callback invoked on the scheduler thread, outside the scheduler lock.
    ///        Returns `true` if the save was deferred and should be retried on the next eligible tick.
    ///        If the callback throws a [RuntimeException], the scheduler logs it and retries the save.
    /// @return the autosave manager for the library
    public static AutosaveManager start(BibDatabaseContext bibDatabaseContext, CoarseChangeFilter coarseChangeFilter, BooleanSupplier saveOperation) {
        AutosaveManager autosaveManager = new AutosaveManager(bibDatabaseContext, coarseChangeFilter, saveOperation);
        coarseChangeFilter.registerListener(autosaveManager);
        runningInstances.add(autosaveManager);
        return autosaveManager;
    }

    /// Shuts down the Autosaver which is associated with the given [BibDatabaseContext].
    ///
    /// @param bibDatabaseContext Associated [BibDatabaseContext]
    public static void shutdown(BibDatabaseContext bibDatabaseContext) {
        runningInstances.stream().filter(instance -> instance.bibDatabaseContext == bibDatabaseContext).findAny()
                        .ifPresent(AutosaveManager::shutdown);
    }

    /// Saves the library at the next occasion, although it did not change since the last attempt.
    ///
    /// @param bibDatabaseContext Associated [BibDatabaseContext]
    public static void requestSave(BibDatabaseContext bibDatabaseContext) {
        runningInstances.stream().filter(instance -> instance.bibDatabaseContext == bibDatabaseContext).findAny()
                        .ifPresent(instance -> instance.needsSave.set(true));
    }
}
