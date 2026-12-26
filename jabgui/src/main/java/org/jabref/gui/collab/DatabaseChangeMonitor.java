package org.jabref.gui.collab;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.stream.IntStream;

import javafx.beans.value.ChangeListener;

import org.jabref.gui.DialogService;
import org.jabref.gui.LibraryTab;
import org.jabref.gui.Notifications;
import org.jabref.gui.StateManager;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.shared.DatabaseLocation;
import org.jabref.logic.sync.LibraryBaseline;
import org.jabref.logic.undo.UndoManager;
import org.jabref.logic.util.BackgroundTask;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.logic.util.io.ConflictedCopies;
import org.jabref.logic.util.io.FileSnapshot;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntryTypesManager;
import org.jabref.model.groups.GroupTreeNode;
import org.jabref.model.metadata.event.MetaDataChangedEvent;
import org.jabref.model.util.FileUpdateListener;
import org.jabref.model.util.FileUpdateMonitor;

import com.dlsc.gemsfx.infocenter.NotificationAction;
import com.google.common.eventbus.Subscribe;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class DatabaseChangeMonitor implements FileUpdateListener {

    private static final Logger LOGGER = LoggerFactory.getLogger(DatabaseChangeMonitor.class);
    private static final int STABLE_FILE_ATTEMPTS = 20;
    private static final long STABLE_FILE_INTERVAL_MILLIS = 250;
    /// A writer pausing between two chunks must not pass as finished: the file has to look the same this many times in a row
    private static final int STABLE_FILE_CONFIRMATIONS = 2;

    /// What became of the accepted changes, see [#applyResolvedChanges].
    enum ApplyOutcome {
        /// Library and file match: the library was marked clean and its baseline refreshed
        MATCHES_DISK,
        /// All accepted changes were applied, but the library differs from the file and needs saving
        NEEDS_SAVING,
        /// At least one change was refused; the file is scanned again
        REFUSED
    }

    private final BibDatabaseContext database;
    private final FileUpdateMonitor fileMonitor;
    private final List<DatabaseChangeListener> listeners;
    private final TaskExecutor taskExecutor;
    private final DialogService dialogService;
    private final GuiPreferences preferences;
    private final BibEntryTypesManager entryTypesManager;
    private final NativeDesktop nativeDesktop;
    private final UndoManager undoManager;
    private final StateManager stateManager;
    private final LibraryTab libraryTab;
    private final Optional<Path> monitoredPath;

    /// Guards the state of this monitor. Deliberately not the [BibDatabaseContext]: a background save holds that lock
    /// while it waits for the JavaFX thread to apply save actions, so the JavaFX thread must never wait for it.
    /// For the same reason, no thread may wait for the JavaFX thread while holding this lock.
    private final Object lock = new Object();

    /// Whether a save is running. Guarded by [#lock]; the library must not be merged into meanwhile.
    private boolean changeDetectionSuspended;

    @Nullable private ExternalLibraryChangeNotification activeNotification;

    /// State of the monitored file as of the last scan or the last point where the in-memory library was known to
    /// match the disk (library load, successful save, all external changes merged). Guarded by
    /// [#lock]; `null` when unknown, in which case the next event triggers a full scan.
    @Nullable private FileSnapshot knownDiskState;

    /// The library as of the last point where it was known to match the disk, for telling external changes apart
    /// from unsaved in-memory edits. Guarded like [#knownDiskState]; `null` while synchronizing is off, in which case
    /// every external change is offered for review.
    @Nullable private LibraryBaseline baseline;

    /// The last known value of [#isSynchronizing], for telling a change of this setting from other metadata changes.
    /// Guarded like [#knownDiskState].
    private boolean synchronizing;

    /// Counts started scans and invalidations, so that a scan overtaken by a later one (whose result reflects the
    /// newer file state), by a save, by switching synchronization off, or by closing the tab discards its result
    /// instead of applying stale content.
    private volatile int scanGeneration;

    private final ChangeListener<Boolean> synchronizingListener = (_, _, _) -> updateSynchronizing();
    private final ChangeListener<Boolean> mergingCopiesListener = (_, _, _) -> mergeConflictedCopies(baseline);

    /// Conflicted copies already merged, with the state they had at that time; a copy is written once by the sync
    /// client, so the same file is not merged again on every scan.
    private final Map<Path, FileSnapshot> mergedConflictedCopies = new HashMap<>();

    public DatabaseChangeMonitor(BibDatabaseContext database,
                                 FileUpdateMonitor fileMonitor,
                                 TaskExecutor taskExecutor,
                                 DialogService dialogService,
                                 GuiPreferences preferences,
                                 BibEntryTypesManager entryTypesManager,
                                 UndoManager undoManager,
                                 StateManager stateManager,
                                 LibraryTab libraryTab,
                                 NativeDesktop nativeDesktop) {
        this.database = database;
        this.fileMonitor = fileMonitor;
        this.taskExecutor = taskExecutor;
        this.dialogService = dialogService;
        this.preferences = preferences;
        this.entryTypesManager = entryTypesManager;
        this.nativeDesktop = nativeDesktop;
        this.undoManager = undoManager;
        this.stateManager = stateManager;
        this.libraryTab = libraryTab;
        this.monitoredPath = this.database.getDatabasePath();

        this.listeners = new ArrayList<>();

        monitoredPath.ifPresent(path -> {
            knownDiskState = FileSnapshot.read(path);
            synchronizing = isSynchronizing();
            baseline = captureBaseline();
            try {
                fileMonitor.addListenerForFile(path, this);
            } catch (IOException e) {
                LOGGER.error("Error while trying to monitor {}", path, e);
            }
            // Registered once per monitor; a tab replacing its monitor calls unregister() on the old one first, which
            // removes this listener again, so the preference never accumulates listeners
            if (database.getLocation() == DatabaseLocation.LOCAL) {
                preferences.getLibraryPreferences().synchronizeWithFileProperty().addListener(synchronizingListener);
                preferences.getLibraryPreferences().mergeConflictedCopiesProperty().addListener(mergingCopiesListener);
                database.getMetaData().registerListener(this);
            }
        });

        addListener(this::notifyExternalChanges);
        mergeConflictedCopies(baseline);
    }

    void notifyExternalChanges(List<DatabaseChange> changes) {
        withdrawActiveNotification();

        ExternalLibraryChangeNotification notification = new ExternalLibraryChangeNotification(changes,
                (changes.isEmpty()
                 ? Localization.lang("Another program changed the library file, and it cannot be read anymore, for example because of merge conflict markers. Saving overwrites it.")
                 : Localization.lang("The library has been modified by another program.")) + "\n" +
                        database.getDatabasePath().map(Path::toString).orElse(""),
                null);
        dialogService.notify(notification);
        activeNotification = notification;
    }

    private void clearActiveNotification(ExternalLibraryChangeNotification notification) {
        if (activeNotification == notification) {
            activeNotification = null;
        }
    }

    private class ExternalLibraryChangeNotification extends Notifications.FileNotification {
        /// The scan the changes stem from, which may be overtaken while the notification or the dialog is open
        private final int generation = scanGeneration;
        private final List<DatabaseChange> changes;
        @Nullable private final Path conflictedCopy;
        /// Whether the review is over, so that the notification has to go
        private boolean closed;

        /// @param changes        the changes to review; empty when the file cannot be read, so that there is nothing to compare
        /// @param conflictedCopy the file the changes come from when it is a conflicted copy rather than the library file itself
        public ExternalLibraryChangeNotification(List<DatabaseChange> changes, String description, @Nullable Path conflictedCopy) {
            super(Localization.lang("External changes detected"), description);
            this.changes = changes;
            this.conflictedCopy = conflictedCopy;
            setOnClick(_ -> OnClickBehaviour.NONE);

            NotificationAction<Path> dismissAction = new NotificationAction<>(Localization.lang("Dismiss changes"), _ -> {
                clearActiveNotification(this);
                return OnClickBehaviour.REMOVE;
            });

            NotificationAction<Path> reviewAction = new NotificationAction<>(Localization.lang("Review changes"), _ -> {
                review();
                // The review of a conflicted copy is shown next to the active notification, and never is the active one
                boolean stays = conflictedCopy == null ? activeNotification == this : !closed;
                return stays ? OnClickBehaviour.NONE : OnClickBehaviour.REMOVE;
            });

            getActions().add(dismissAction);
            if (!changes.isEmpty()) {
                getActions().add(reviewAction);
            }
        }

        /// @return whether the user decided on all changes and the decisions were applied
        private boolean review() {
            // The changes of a conflicted copy do not depend on the state of the library file
            if (changes.isEmpty() || (conflictedCopy == null && generation != scanGeneration)) {
                LOGGER.debug("Not opening a review overtaken by a newer state of the library file");
                clearActiveNotification(this);
                scanForChanges();
                return false;
            }
            DatabaseChangesResolverDialog databaseChangesResolverDialog = new DatabaseChangesResolverDialog(
                    changes,
                    database,
                    Localization.lang("External Changes Resolver"));
            Optional<Boolean> areAllChangesResolved = dialogService.showCustomDialogAndWait(databaseChangesResolverDialog);
            if (!areAllChangesResolved.orElse(false)) {
                return false;
            }
            // Before applying, which may offer a new review
            clearActiveNotification(this);
            closed = true;
            if (conflictedCopy != null) {
                return applyCopyReview(conflictedCopy, databaseChangesResolverDialog.getResolvedChanges());
            }
            return applyReview(generation, changes, databaseChangesResolverDialog.getResolvedChanges(), databaseChangesResolverDialog.resolvedChangesMatchDisk());
        }
    }

    @Override
    public void fileUpdated() {
        synchronized (lock) {
            if (changeDetectionSuspended) {
                return;
            }
            scanIfFileChanged();
        }
    }

    /// Defers handling of file events while keeping the watcher registered, so that events arriving during JabRef's
    /// own save are neither acted upon (the file may be half-written) nor lost.
    public void suspendChangeDetection() {
        synchronized (lock) {
            changeDetectionSuspended = true;
        }
    }

    // [impl->req~ux.external-library-changes.after-save~1]
    public void resumeChangeDetection() {
        synchronized (lock) {
            changeDetectionSuspended = false;
            scanIfFileChanged();
        }
    }

    /// Records the given file state as consistent with the in-memory library. To be called whenever the two are known
    /// to match (successful save, all external changes merged), so that watcher events reflecting that very state do
    /// not trigger a scan.
    ///
    /// @param diskState the matching on-disk state, ideally as reported by the writer that committed it (captured right after the commit, this leaves no window in which a concurrent write could be mistaken for the consistent state); `null` to read the current state from the file instead, which is subject to such a window — its worst case is a delayed notification, never a lost update, since lost-update protection lives in [org.jabref.logic.exporter.AtomicFileOutputStream]
    public void markConsistentWithDisk(@Nullable FileSnapshot diskState) {
        synchronized (lock) {
            if (diskState != null) {
                knownDiskState = diskState;
            } else {
                monitoredPath.ifPresent(path -> knownDiskState = FileSnapshot.read(path));
            }
            baseline = captureBaseline();
            scanGeneration++;
        }
    }

    /// To be called when the library was changed while loading, for example by a migration. The baseline was taken from
    /// memory, so it would make the file's older form look like an external change, which would be merged silently.
    /// Without a baseline, external changes are offered for review until the library is saved or reviewed.
    public void forgetBaseline() {
        synchronized (lock) {
            baseline = null;
        }
    }

    /// Whether external changes were offered for a review that the user has neither completed nor dismissed. Saving
    /// now would overwrite the external version of these changes before the user has seen it.
    ///
    /// Waits for a merge in progress, which changes the library before it offers the review.
    public boolean isReviewPending() {
        synchronized (lock) {
            return activeNotification != null
                    && activeNotification.getGroup() != null
                    && activeNotification.getGroup().getNotifications().contains(activeNotification);
        }
    }

    /// Opens the pending review, as the notification offering it does.
    ///
    /// @return whether nothing is left to review: the user decided on all changes, and the decisions were applied
    public boolean reviewPendingChanges() {
        ExternalLibraryChangeNotification notification = activeNotification;
        if (notification == null) {
            return true;
        }
        boolean completed = notification.review();
        if (activeNotification != notification && notification.getGroup() != null) {
            notification.remove();
        }
        return completed;
    }

    /// To be called when the user chose to overwrite the external changes: afterward, there is nothing left to review.
    public void withdrawReview() {
        withdrawActiveNotification();
    }

    /// Synchronizing (silently merging external changes) is decided by the library itself, or, if it does not, by the
    /// global preference.
    private boolean isSynchronizing() {
        return database.getLocation() == DatabaseLocation.LOCAL
                && database.getMetaData().getSynchronizeWithFile().orElseGet(() -> preferences.getLibraryPreferences().shouldSynchronizeWithFile());
    }

    /// Merging conflicted copies is decided the same way, and only while synchronizing at all.
    private boolean isMergingConflictedCopies() {
        return isSynchronizing()
                && database.getMetaData().getMergeConflictedCopies().orElseGet(() -> preferences.getLibraryPreferences().shouldMergeConflictedCopies());
    }

    /// The library's own setting is part of its metadata, which the library properties dialog changes.
    @Subscribe
    public void listen(MetaDataChangedEvent event) {
        updateSynchronizing();
    }

    /// Most metadata changes do not concern the synchronization setting, and must neither withdraw a pending review
    /// nor start a scan.
    private void updateSynchronizing() {
        boolean enabled = isSynchronizing();
        synchronized (lock) {
            if (enabled == synchronizing) {
                return;
            }
            synchronizing = enabled;
        }
        onSynchronizingChanged(enabled);
    }

    /// Synchronization switched on for an open library needs a baseline right away. An unmodified library still
    /// matches its file. A modified one is compared with the file first, and the file becomes the baseline: what the
    /// library holds beyond it are unsaved edits, which are kept and not reported. Only a review that was still
    /// pending is offered again, since its external changes cannot be told from unsaved edits without a baseline.
    /// Whether the library is modified says nothing about the undo journal: a declined external change, a migration
    /// on load, or an undone edit after a save leave it modified without a step.
    private void onSynchronizingChanged(boolean enabled) {
        boolean reviewWasPending = isReviewPending();
        boolean captured = false;
        boolean verify = false;
        synchronized (lock) {
            if (!enabled) {
                if (baseline != null) {
                    baseline = null;
                    scanGeneration++;
                }
            } else if (baseline == null) {
                if (libraryTab.isModified()) {
                    verify = true;
                } else {
                    baseline = captureBaseline();
                    captured = baseline != null;
                }
            }
        }
        if (captured || verify) {
            // A review offered while synchronization was off holds changes computed against an older state; from now
            // on the scan decides, so the pending review is withdrawn and the file is looked at again
            withdrawActiveNotification();
            synchronized (lock) {
                if (verify) {
                    scanToAdoptFile(reviewWasPending);
                } else {
                    scanForChanges();
                }
            }
        }
    }

    /// Compares the modified library with its file and takes the file as the baseline: every difference then counts
    /// as an unsaved edit, as after a review in which all changes were declined ([ChangeTriage#advance]).
    ///
    /// @param reviewWasPending whether the user had not yet decided on external changes; those are offered again
    // [impl->req~ux.external-library-changes.automatic-merge~1]
    private void scanToAdoptFile(boolean reviewWasPending) {
        ChangeScanner scanner = new ChangeScanner(database, dialogService, preferences, entryTypesManager, stateManager, nativeDesktop);
        int generation = ++scanGeneration;
        BackgroundTask.wrap(() -> scanner.scanForChanges(() -> awaitStableLibraryFile(generation)))
                      .onSuccess(changes -> changes.ifPresent(scanned -> {
                          if (reviewWasPending && !ChangeTriage.matchesFile(scanned, preferences.getCitationKeyPatternPreferences().getKeyPatterns())) {
                              offerReview(generation, scanned);
                          } else {
                              adoptFileAsBaseline(generation, scanned);
                          }
                      }))
                      .onFailure(e -> onScanFailed(generation, "Error while comparing with the library file", e))
                      .executeWith(taskExecutor);
    }

    private void adoptFileAsBaseline(int generation, List<DatabaseChange> scanned) {
        synchronized (lock) {
            if (isOvertaken(generation) || baseline != null) {
                return;
            }
            LibraryBaseline adopted = captureBaseline();
            if (adopted != null) {
                ChangeTriage.advance(adopted, scanned, scanned);
            }
            baseline = adopted;
        }
        mergeConflictedCopies(baseline);
    }

    private @Nullable LibraryBaseline captureBaseline() {
        if (!isSynchronizing()) {
            return null;
        }
        return LibraryBaseline.of(database, preferences.getCitationKeyPatternPreferences().getKeyPatterns());
    }

    /// A full scan parses the whole library file, so it is skipped when size and modification time show that the file
    /// has not actually changed since the last known-consistent state — e.g. for events caused by JabRef's own save.
    private void scanIfFileChanged() {
        FileSnapshot currentState = monitoredPath.map(FileSnapshot::read).orElse(null);
        if (currentState != null && currentState.equals(knownDiskState)) {
            return;
        }
        knownDiskState = currentState;
        scanForChanges();
    }

    /// Looks for notable changes of the file on disk compared to the in-memory library and notifies listeners in case
    /// there are such changes.
    private void scanForChanges() {
        ChangeScanner scanner = new ChangeScanner(database, dialogService, preferences, entryTypesManager, stateManager, nativeDesktop);
        LibraryBaseline scannedBaseline = baseline;
        int generation = ++scanGeneration;
        if (scannedBaseline != null && isSynchronizing()) {
            // [impl->req~ux.external-library-changes.automatic-merge~1]
            BackgroundTask.wrap(() -> scanner.scanForChanges(() -> awaitStableLibraryFile(generation)))
                          .onSuccess(changes -> changes.ifPresent(scanned -> onScannedForSynchronization(generation, scanner, scannedBaseline, scanned)))
                          .onFailure(e -> onScanFailed(generation, "Error while synchronizing with the library file", e))
                          .executeWith(taskExecutor);
            return;
        }
        BackgroundTask.wrap(() -> scanner.scanForChanges(() -> awaitStableLibraryFile(generation)))
                      .onSuccess(changes -> changes.ifPresent(scanned -> offerReview(generation, scanned)))
                      .onFailure(e -> onScanFailed(generation, "Error while watching for changes", e))
                      .executeWith(taskExecutor);
    }

    /// Whether the result of a scan must not be used anymore, because of a later scan or a save. A running save is
    /// writing the library, so nothing may be merged into it: the disk state is forgotten instead, which makes
    /// [#resumeChangeDetection] look at the file again unless the save succeeds. To be called while holding [#lock].
    // [impl->req~ux.external-library-changes.after-save~1]
    private boolean isOvertaken(int generation) {
        if (changeDetectionSuspended) {
            knownDiskState = null;
            return true;
        }
        return generation != scanGeneration;
    }

    /// A file that cannot be parsed is an external change the user has not seen: it is reported, and saving asks
    /// first, as for a pending review.
    // [impl->req~ux.external-library-changes.save-with-pending-review~1]
    private void onScanFailed(int generation, String message, Exception exception) {
        forgetDiskState(message, exception);
        if (!(exception instanceof ChangeScanner.UnreadableLibraryFileException)) {
            return;
        }
        synchronized (lock) {
            if (!isOvertaken(generation)) {
                notifyExternalChanges(List.of());
            }
        }
    }

    /// A scan that failed to read the file must not leave its state recorded as handled: forgetting it makes the next
    /// file event scan again.
    private void forgetDiskState(String message, Exception exception) {
        LOGGER.error(message, exception);
        synchronized (lock) {
            knownDiskState = null;
        }
    }

    /// A notification that was never shown (no dialog service showed it) has no group to be removed from.
    private void withdrawActiveNotification() {
        if (activeNotification != null && activeNotification.getGroup() != null) {
            activeNotification.remove();
        }
        activeNotification = null;
    }

    @Nullable ExternalLibraryChangeNotification getActiveNotification() {
        return activeNotification;
    }

    /// A scan overtaken by a newer file change, a save, or the tab closing must not replace the current review either.
    /// A current one replaces it even without any changes: then the file was reverted, and there is nothing to review.
    private void offerReview(int generation, List<DatabaseChange> changes) {
        synchronized (lock) {
            if (isOvertaken(generation)) {
                LOGGER.debug("Discarding review of a scan overtaken by a newer file change");
                return;
            }
            withdrawActiveNotification();
            if (!changes.isEmpty()) {
                ChangeTriage.keepSynchronizationSetting(changes, database.getMetaData());
                listeners.forEach(listener -> listener.databaseChanged(changes));
            }
        }
    }

    /// Sorting the changes on the FX thread right before applying them leaves no window for a user edit to slip in
    /// between classification and application.
    private void onScannedForSynchronization(int generation, ChangeScanner scanner, LibraryBaseline scannedBaseline, List<DatabaseChange> changes) {
        // The lock keeps a file event from starting a newer scan between the check and the application
        synchronized (lock) {
            if (isOvertaken(generation)) {
                LOGGER.debug("Discarding result of a scan overtaken by a newer file change");
                return;
            }
            // A pending review holds an older disk version; what is still in conflict is offered again
            withdrawActiveNotification();
            synchronize(scannedBaseline, scanner, scanner.triage(scannedBaseline, changes));
            mergeConflictedCopies(scannedBaseline);
        }
    }

    /// Sync clients and editors may write a file in several steps. A file that is still growing must not be parsed:
    /// half of a library parses fine and would look like every later entry had been deleted. Waits (bounded) until
    /// size and modification time have stopped changing for a while.
    ///
    /// @param isAbandoned consulted between the samples; `true` ends the wait
    /// @return the settled file, or empty when the wait was abandoned or the file kept changing for the whole wait;
    /// it must not be parsed then. The writer's next events start a fresh scan.
    /// @throws InterruptedException when the wait was interrupted; the file may still be incomplete, so the caller must not parse it
    private static Optional<SettledFile> awaitStableFile(Path path, BooleanSupplier isAbandoned) throws InterruptedException {
        FileSnapshot last = FileSnapshot.read(path);
        int unchanged = 0;
        for (int attempt = 0; attempt < STABLE_FILE_ATTEMPTS && unchanged < STABLE_FILE_CONFIRMATIONS; attempt++) {
            Thread.sleep(STABLE_FILE_INTERVAL_MILLIS);
            if (isAbandoned.getAsBoolean()) {
                LOGGER.debug("Abandoning a scan of {} overtaken by a later one", path);
                return Optional.empty();
            }
            FileSnapshot current = FileSnapshot.read(path);
            unchanged = Objects.equals(current, last) ? unchanged + 1 : 0;
            last = current;
        }
        if (unchanged < STABLE_FILE_CONFIRMATIONS) {
            // Still being written when the budget ran out
            LOGGER.debug("{} kept changing; the scan is abandoned", path);
            return Optional.empty();
        }
        return Optional.of(new SettledFile(last));
    }

    /// @param state `null` when the attributes of the file cannot be read
    private record SettledFile(@Nullable FileSnapshot state) {
    }

    /// The state seen becomes the known disk state, so that the events of the write just waited for do not trigger
    /// another scan; only for the current scan, since a scan already overtaken will not apply what it sees, and
    /// recording it would make the next event look handled.
    ///
    /// @return `false` when the wait was interrupted, the file did not settle and may still be incomplete, or a later scan has taken over; the scan must not go on then
    private boolean awaitStableLibraryFile(int generation) {
        Path path = monitoredPath.orElse(null);
        if (path == null) {
            return true;
        }
        Optional<SettledFile> settled;
        try {
            settled = awaitStableFile(path, () -> generation != scanGeneration);
        } catch (InterruptedException e) {
            LOGGER.debug("Interrupted while waiting for {} to stop changing; the scan is abandoned", path, e);
            Thread.currentThread().interrupt();
            return false;
        }
        if (settled.isEmpty()) {
            return false;
        }
        synchronized (lock) {
            if (generation != scanGeneration) {
                return false;
            }
            // Unreadable attributes do not end the scan: reading the file reports what is wrong with it
            knownDiskState = settled.get().state();
        }
        return true;
    }

    /// Applies what changed on disk only, and offers the review for what changed on both sides.
    private void synchronize(LibraryBaseline scannedBaseline, ChangeScanner scanner, ChangeTriage.Triage triage) {
        if (!triage.diskOnly().isEmpty()) {
            ApplyOutcome outcome = applyResolvedChanges(triage.diskOnly(), triage.bothSides().isEmpty() && triage.memoryOnly().isEmpty());
            if (outcome == ApplyOutcome.REFUSED) {
                // The baseline must not advance past a change that was not applied; the scan just started sorts it out
                return;
            }
            dialogService.notify(Localization.lang("Merged %0 change(s) from the library file", String.valueOf(triage.diskOnly().size())));
            if (outcome == ApplyOutcome.MATCHES_DISK) {
                // Resetting the changed properties already captured the baseline for the matching library.
                return;
            }
        }
        List<DatabaseChange> toReview = scanner.changesToReview(triage);
        List<DatabaseChange> unresolved = new ArrayList<>(toReview);
        unresolved.addAll(triage.memoryOnly());
        synchronized (lock) {
            LibraryBaseline updated = captureBaseline();
            if (updated != null) {
                ChangeTriage.keepUnresolved(updated, scannedBaseline, unresolved, triage.deletedOrigins());
                // A merged entry holds more than the file: what it holds beyond is an unsaved edit, not the ancestor
                triage.ancestors().forEach((change, ancestor) -> updated.recordEntry(change.getEntryAfterApplying().getId(), ancestor));
            }
            baseline = updated;
        }
        if (!toReview.isEmpty()) {
            listeners.forEach(listener -> listener.databaseChanged(toReview));
        }
    }

    /// Merges the copies a sync client left next to the library file (see [ConflictedCopies]) the same way as the
    /// library file itself: against the baseline, with a review only for real conflicts. Runs after each scan, since
    /// a client writes the copy together with the library file, when the library is opened, and when synchronization
    /// is switched on.
    ///
    /// Copies are merged one after the other, but all against the same baseline: like the library file, every copy is
    /// a complete snapshot taken from that baseline, so an entry one copy added is not deleted in the next copy, it
    /// merely is not there yet.
    /// [impl->req~ux.external-library-changes.conflicted-copies~1]
    private void mergeConflictedCopies(@Nullable LibraryBaseline scannedBaseline) {
        Path path = monitoredPath.orElse(null);
        if (path == null || scannedBaseline == null || !isMergingConflictedCopies()) {
            return;
        }
        Optional<Path> next = ConflictedCopies.find(path).stream()
                                              .filter(copy -> !Objects.equals(FileSnapshot.read(copy), mergedConflictedCopies.get(copy)))
                                              .findFirst();
        if (next.isEmpty()) {
            return;
        }
        Path copy = next.get();
        // Claimed before the scan so that a scan triggered in the meantime does not merge the same copy twice;
        // released again if the merge does not go through, so that a later attempt can retry
        FileSnapshot claimed = FileSnapshot.read(copy);
        mergedConflictedCopies.put(copy, claimed);
        ChangeScanner scanner = new ChangeScanner(database, dialogService, preferences, entryTypesManager, stateManager, nativeDesktop);
        // No new generation: merging a copy must not cancel the library scan it may run alongside
        int generation = scanGeneration;
        BackgroundTask.wrap(() -> scanCopy(scanner, copy))
                      .onSuccess(scanned -> {
                          synchronized (lock) {
                              if (scanned.isEmpty() || isOvertaken(generation) || !isMergingConflictedCopies()) {
                                  mergedConflictedCopies.remove(copy);
                                  return;
                              }
                              // The state that was parsed, so that the copy is neither merged again nor deleted in another state
                              mergedConflictedCopies.put(copy, scanned.get().state());
                              mergeCopy(scannedBaseline, scanner, scanner.triage(scannedBaseline, scanned.get().changes()), copy);
                          }
                      })
                      .onFailure(e -> {
                          LOGGER.error("Error while merging conflicted copy {}", copy, e);
                          mergedConflictedCopies.remove(copy);
                          dialogService.notify(Localization.lang("Could not read the conflicted copy '%0'.", copy.getFileName().toString()));
                      })
                      .executeWith(taskExecutor);
    }

    /// Applies what changed in the conflicted copy only, and offers the review for what changed on both sides; the
    /// copy is offered for deletion once nothing of it is left to review.
    ///
    /// A conflicted copy is never the file the library must match, so the library stays marked as changed. Nor does
    /// it move the baseline: relative to the library file, what was taken over from the copy is an unsaved edit until
    /// the library is saved, and the next scan of the file must see it as such.
    private void mergeCopy(LibraryBaseline scannedBaseline, ChangeScanner scanner, ChangeTriage.Triage triage, Path copy) {
        if (!triage.diskOnly().isEmpty()) {
            if (applyResolvedChanges(triage.diskOnly(), false) == ApplyOutcome.REFUSED) {
                // What is left of the copy is merged again after the scan just started
                mergedConflictedCopies.remove(copy);
                return;
            }
            dialogService.notify(Localization.lang("Merged %0 change(s) from the conflicted copy '%1'", String.valueOf(triage.diskOnly().size()), copy.getFileName().toString()));
        }
        List<DatabaseChange> toReview = scanner.changesToReview(triage);
        if (toReview.isEmpty()) {
            dialogService.notify(new ConflictedCopyMergedNotification(copy, true));
        } else {
            // Shown next to, not instead of, a pending review of the library file itself
            dialogService.notify(new ExternalLibraryChangeNotification(toReview,
                    Localization.lang("The conflicted copy '%0' contains changes that need review.", copy.getFileName().toString()),
                    copy));
        }
        mergeConflictedCopies(scannedBaseline);
    }

    private record ScannedCopy(FileSnapshot state, List<DatabaseChange> changes) {
    }

    /// Parses the copy once it has settled and only if it is still in that state afterwards; empty when it kept
    /// changing or was interrupted, in which case the sync client's next write starts over.
    private static Optional<ScannedCopy> scanCopy(ChangeScanner scanner, Path copy) throws IOException {
        Optional<FileSnapshot> settled;
        try {
            // A copy whose attributes cannot be read is not merged
            settled = awaitStableFile(copy, () -> false).map(SettledFile::state);
        } catch (InterruptedException e) {
            LOGGER.debug("Interrupted while waiting for {} to stop changing; the merge is abandoned", copy, e);
            Thread.currentThread().interrupt();
            return Optional.empty();
        }
        if (settled.isEmpty()) {
            return Optional.empty();
        }
        List<DatabaseChange> changes = scanner.scanFile(copy);
        if (!settled.get().matches(copy)) {
            LOGGER.debug("{} changed while being parsed; the merge is abandoned", copy);
            return Optional.empty();
        }
        return Optional.of(new ScannedCopy(settled.get(), changes));
    }

    /// Nothing of the copy is left to look at, so it only clutters the folder; deleting stays the user's call, and a
    /// change the user rejected in the review lives on in the copy only.
    @NullMarked
    private class ConflictedCopyMergedNotification extends Notifications.FileNotification {
        ConflictedCopyMergedNotification(Path copy, boolean everythingApplied) {
            super(Localization.lang("Conflicted copy merged"),
                    everythingApplied
                    ? Localization.lang("All changes of '%0' are in the library.", copy.getFileName().toString())
                    : Localization.lang("Review of '%0' is complete. The changes you rejected exist only in the copy.", copy.getFileName().toString()));
            setOnClick(_ -> OnClickBehaviour.REMOVE);
            // The sync client may replace the copy while the notification is showing; only the merged state is deleted
            FileSnapshot mergedState = mergedConflictedCopies.get(copy);
            getActions().add(new NotificationAction<>(Localization.lang("Delete copy"), _ -> {
                if (mergedState == null || !mergedState.matches(copy)) {
                    dialogService.notify(Localization.lang("'%0' has changed since it was merged and was not deleted.", copy.getFileName().toString()));
                    return OnClickBehaviour.REMOVE;
                }
                try {
                    Files.deleteIfExists(copy);
                } catch (IOException e) {
                    LOGGER.error("Could not delete conflicted copy {}", copy, e);
                    dialogService.notify(Localization.lang("Could not delete '%0'.", copy.getFileName().toString()));
                }
                return OnClickBehaviour.REMOVE;
            }));
        }
    }

    @Nullable LibraryBaseline getBaseline() {
        return baseline;
    }

    /// Applies the decisions of the review of a conflicted copy and offers the copy for deletion. As in [#mergeCopy],
    /// the library is not marked clean, and the baseline stays.
    ///
    /// @param resolved the reviewed changes, accepted or not
    /// @return whether the decisions were applied
    boolean applyCopyReview(Path copy, List<DatabaseChange> resolved) {
        synchronized (lock) {
            if (applyResolvedChanges(resolved, false) == ApplyOutcome.REFUSED) {
                // What is left of the copy is merged again after the scan just started
                mergedConflictedCopies.remove(copy);
                return false;
            }
        }
        dialogService.notify(new ConflictedCopyMergedNotification(copy, resolved.stream().allMatch(DatabaseChange::isAccepted)));
        return true;
    }

    /// Applies the decisions of a review, unless the file was scanned or saved since: they were made about an older
    /// disk version then, so the file is looked at again instead.
    ///
    /// @param generation the scan the reviewed changes stem from
    /// @return whether the decisions were applied
    boolean applyReview(int generation, List<DatabaseChange> scanned, List<DatabaseChange> resolved, boolean resolvedChangesMatchDisk) {
        synchronized (lock) {
            if (isOvertaken(generation)) {
                LOGGER.debug("Discarding a review overtaken by a newer state of the library file");
                dialogService.notify(Localization.lang("Some changes could not be applied because the library was changed in the meantime."));
                if (!changeDetectionSuspended) {
                    scanForChanges();
                }
                return false;
            }
            if (applyResolvedChanges(resolved, resolvedChangesMatchDisk) == ApplyOutcome.REFUSED) {
                return false;
            }
            rebaseAfterReview(scanned, resolved);
            return true;
        }
    }

    /// After a review, every judged item has the disk version as its ancestor ([ChangeTriage#advance]); everything
    /// else, unsaved edits made since the scan included, keeps the ancestor it had. Without a baseline so far
    /// (synchronization switched on while the library was modified, the review settling the difference), the library
    /// is taken as the ancestor first.
    private void rebaseAfterReview(List<DatabaseChange> scanned, List<DatabaseChange> resolved) {
        synchronized (lock) {
            LibraryBaseline updated = baseline == null ? captureBaseline() : baseline.copy();
            if (updated != null) {
                ChangeTriage.advance(updated, scanned, resolved);
            }
            baseline = updated;
        }
    }

    /// Applies the accepted external changes and updates the library's dirty state.
    /// If a change is refused, the library stays dirty and the remaining differences are offered for review again.
    ///
    /// @param resolvedChanges          the externally resolved changes to apply to the in-memory database
    /// @param resolvedChangesMatchDisk `true` if the accepted result now matches the file on disk for the resolved items, so the library can be marked clean unless it was modified elsewhere; `false` if the resolved result differs from disk and still needs saving
    // [impl->req~ux.external-library-changes.refused-changes~1]
    ApplyOutcome applyResolvedChanges(List<DatabaseChange> resolvedChanges, boolean resolvedChangesMatchDisk) {
        boolean matchesDisk = resolvedChangesMatchDisk && !libraryTab.isModified();
        boolean allApplied;
        List<SelectedGroup> selectedGroups = stateManager.getSelectedGroups(database).stream()
                                                         .map(node -> new SelectedGroup(node, node.getPath(), node.getIndexedPathFromRoot()))
                                                         .toList();
        Set<GroupTreeNode> groupNodes = Collections.newSetFromMap(new IdentityHashMap<>());
        database.getMetaData().getGroups().ifPresent(root -> root.iterateOverTree().forEach(groupNodes::add));
        libraryTab.suspendSelectionUpdates();
        try {
            allApplied = DatabaseChange.applyAcceptedChanges(resolvedChanges, undoManager);
        } finally {
            libraryTab.resumeSelectionUpdates();
            restoreGroupSelection(selectedGroups, groupNodes);
        }
        if (!allApplied) {
            undoManager.markChanged();
            dialogService.notify(Localization.lang("Some changes could not be applied because the library was changed in the meantime."));
            scanForChanges();
            return ApplyOutcome.REFUSED;
        }

        if (matchesDisk) {
            libraryTab.resetChangedProperties();
            return ApplyOutcome.MATCHES_DISK;
        }
        // Nothing on the stack describes a denied change - denying one records nothing - but the
        // file no longer matches what the user chose to keep, so the library still needs saving.
        undoManager.markChanged();
        return ApplyOutcome.NEEDS_SAVING;
    }

    /// A group selected in the group panel: its node, its path of names, and its position in the tree.
    private record SelectedGroup(GroupTreeNode node, String path, List<Integer> position) {
    }

    /// The group panel drops or moves its selection when the group tree is rearranged underneath it, and a group
    /// changed in the file gets a new node. The groups selected before are selected again: a replaced one by its
    /// path, a renamed one by the new node at its position. The group panel follows the selection stored here.
    ///
    /// @param nodesBefore all nodes of the group tree before the changes were applied, by identity
    private void restoreGroupSelection(List<SelectedGroup> selectedBefore, Set<GroupTreeNode> nodesBefore) {
        Optional<GroupTreeNode> root = database.getMetaData().getGroups();
        if (root.isEmpty() || selectedBefore.isEmpty()) {
            return;
        }
        List<GroupTreeNode> restored = new ArrayList<>();
        for (SelectedGroup selected : selectedBefore) {
            if (selected.node().getRoot() == root.get()) {
                restored.add(selected.node());
            } else {
                root.get().getChildByPath(selected.path())
                    .or(() -> root.get().getDescendant(selected.position()).filter(node -> !nodesBefore.contains(node)))
                    .ifPresent(restored::add);
            }
        }
        if (restored.isEmpty()) {
            // All selected groups were removed: all entries are shown, not those of the group that happens to be next
            restored.add(root.get());
        }
        List<GroupTreeNode> current = stateManager.getSelectedGroups(database);
        boolean unchanged = (restored.size() == current.size())
                && IntStream.range(0, restored.size()).allMatch(i -> restored.get(i) == current.get(i));
        if (!unchanged) {
            stateManager.setSelectedGroups(database, restored);
        }
    }

    public void addListener(DatabaseChangeListener listener) {
        listeners.add(listener);
    }

    public void unregister() {
        synchronized (lock) {
            scanGeneration++;
        }
        // A review offered by this monitor must not outlive it: its changes belong to the file it watched
        withdrawActiveNotification();
        monitoredPath.ifPresent(path -> {
            fileMonitor.removeListener(path, this);
            // Unconditionally: the library may have been converted to a shared one since the listener was added,
            // and removing a listener that was never added is a no-op
            preferences.getLibraryPreferences().synchronizeWithFileProperty().removeListener(synchronizingListener);
            preferences.getLibraryPreferences().mergeConflictedCopiesProperty().removeListener(mergingCopiesListener);
            database.getMetaData().unregisterListener(this);
        });
    }
}
