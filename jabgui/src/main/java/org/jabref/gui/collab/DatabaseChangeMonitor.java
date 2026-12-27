package org.jabref.gui.collab;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;

import org.jabref.gui.DialogService;
import org.jabref.gui.LibraryTab;
import org.jabref.gui.Notifications;
import org.jabref.gui.StateManager;
import org.jabref.gui.collab.entrychange.EntryChange;
import org.jabref.gui.collab.entrydelete.EntryDelete;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.util.UiTaskExecutor;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.undo.UndoManager;
import org.jabref.logic.util.BackgroundTask;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.logic.util.io.FileSnapshot;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntryTypesManager;
import org.jabref.model.util.FileUpdateListener;
import org.jabref.model.util.FileUpdateMonitor;

import com.dlsc.gemsfx.infocenter.NotificationAction;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class DatabaseChangeMonitor implements FileUpdateListener {

    private static final Logger LOGGER = LoggerFactory.getLogger(DatabaseChangeMonitor.class);
    private static final long FILE_RECHECK_DELAY_MILLIS = 250;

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
    // A background save can hold the database context lock while waiting for JavaFX.
    private final Object lock = new Object();
    private boolean changeDetectionSuspended;
    @Nullable private ExternalLibraryChangeNotification activeNotification;
    @Nullable private ExternalLibraryChangeNotification reviewAtSaveStart;
    private Notifications.@Nullable FileNotification scanFailureNotification;

    /// Guarded by [#lock].
    // [impl->req~ux.external-library-changes.comparison-state~1]
    private FileComparison comparison = new FileComparison.Due();

    /// The file version that was last [FileComparison.Settled]. It stays while a newer version is being compared or
    /// reviewed, so that autosave recognizes the newer version. Guarded by [#lock].
    @Nullable private FileSnapshot autosaveFileState;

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
        this(database, fileMonitor, taskExecutor, dialogService, preferences, entryTypesManager,
                undoManager, stateManager, libraryTab, nativeDesktop, FileSnapshot::read);
    }

    /// Starts monitoring a loaded library using the snapshot captured during parsing as its baseline.
    ///
    /// The baseline is set before registering the file watcher. The file is then checked again to catch
    /// edits made before the watcher could report them.
    ///
    /// @param loadedState the snapshot captured during parsing, or `null` to require a comparison before autosave
    // [impl->req~jabgui.autosaveandbackup.preserve-external-edits~1]
    public DatabaseChangeMonitor(BibDatabaseContext database,
                                 FileUpdateMonitor fileMonitor,
                                 TaskExecutor taskExecutor,
                                 DialogService dialogService,
                                 GuiPreferences preferences,
                                 BibEntryTypesManager entryTypesManager,
                                 UndoManager undoManager,
                                 StateManager stateManager,
                                 LibraryTab libraryTab,
                                 NativeDesktop nativeDesktop,
                                 @Nullable FileSnapshot loadedState) {
        this(database, fileMonitor, taskExecutor, dialogService, preferences, entryTypesManager,
                undoManager, stateManager, libraryTab, nativeDesktop, _ -> loadedState);
    }

    private DatabaseChangeMonitor(BibDatabaseContext database,
                                  FileUpdateMonitor fileMonitor,
                                  TaskExecutor taskExecutor,
                                  DialogService dialogService,
                                  GuiPreferences preferences,
                                  BibEntryTypesManager entryTypesManager,
                                  UndoManager undoManager,
                                  StateManager stateManager,
                                  LibraryTab libraryTab,
                                  NativeDesktop nativeDesktop,
                                  Function<Path, @Nullable FileSnapshot> initialFileState) {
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
            settle(initialFileState.apply(path));
            try {
                fileMonitor.addListenerForFile(path, this);
            } catch (IOException e) {
                LOGGER.error("Error while trying to monitor {}", path, e);
            }
            // An edit between parsing and watcher registration may never generate an event.
            synchronized (lock) {
                scanIfFileChanged();
            }
        });
    }

    /// @param fileState the file version the library accounts for, or `null` when unknown
    private void settle(@Nullable FileSnapshot fileState) {
        autosaveFileState = fileState;
        comparison = fileState == null ? new FileComparison.Due() : new FileComparison.Settled(fileState);
    }

    private boolean isReviewPendingFor(FileSnapshot scannedState) {
        return comparison instanceof FileComparison.ReviewPending(
                FileSnapshot file,
                _
        ) && file.equals(scannedState);
    }

    private boolean isClosed() {
        return comparison instanceof FileComparison.Closed;
    }

    void notifyExternalChanges(List<DatabaseChange> changes, FileSnapshot scannedState) {
        withdrawActiveNotification();

        ExternalLibraryChangeNotification notification = new ExternalLibraryChangeNotification(changes, scannedState);
        activeNotification = notification;
        dialogService.notify(notification);
        notification.watchForRemoval(scannedState);
    }

    private void withdrawActiveNotification() {
        ExternalLibraryChangeNotification notification = activeNotification;
        activeNotification = null;
        if (notification != null && notification.getGroup() != null) {
            notification.remove();
        }
    }

    private void notificationRemoved(ExternalLibraryChangeNotification notification, FileSnapshot scannedState) {
        synchronized (lock) {
            if (activeNotification == notification) {
                activeNotification = null;
                // The Info Center can close a notification without a review decision. Offer it again on the next save attempt.
                if (isReviewPendingFor(scannedState)) {
                    comparison = new FileComparison.Due();
                }
            }
        }
    }

    class ExternalLibraryChangeNotification extends Notifications.FileNotification {
        private final FileSnapshot scannedState;
        private List<DatabaseChange> pendingChanges;
        @Nullable private FileSnapshot replacementState;

        public ExternalLibraryChangeNotification(List<DatabaseChange> changes, FileSnapshot scannedState) {
            super(Localization.lang("External changes detected"),
                    Localization.lang("The library has been modified by another program.") + "\n" +
                            monitoredPath.map(Path::toString).orElse(""));
            this.scannedState = scannedState;
            this.pendingChanges = List.copyOf(changes);
            setOnClick(_ -> OnClickBehaviour.NONE);

            NotificationAction<Path> dismissAction = new NotificationAction<>(Localization.lang("Dismiss changes"), _ -> {
                synchronized (lock) {
                    if (isReviewPendingFor(scannedState)) {
                        settle(scannedState);
                    }
                    notificationRemoved(this, scannedState);
                }
                return OnClickBehaviour.REMOVE;
            });

            NotificationAction<Path> reviewAction = new NotificationAction<>(Localization.lang("Review changes"), _ -> {
                DatabaseChangesResolverDialog databaseChangesResolverDialog = new DatabaseChangesResolverDialog(
                        getPendingChanges(),
                        database,
                        Localization.lang("External Changes Resolver"));
                Optional<Boolean> areAllChangesResolved = dialogService.showCustomDialogAndWait(databaseChangesResolverDialog);
                if (areAllChangesResolved.orElse(false)) {
                    return completeReview(databaseChangesResolverDialog.getResolvedChanges(),
                            databaseChangesResolverDialog.resolvedChangesMatchDisk(),
                            scannedState);
                }

                return OnClickBehaviour.NONE;
            });

            getActions().addAll(dismissAction, reviewAction);
        }

        OnClickBehaviour completeReview(List<DatabaseChange> resolvedChanges, boolean resolvedChangesMatchDisk, FileSnapshot scannedState) {
            if (!applyReview(resolvedChanges, resolvedChangesMatchDisk, scannedState)) {
                return OnClickBehaviour.NONE;
            }
            synchronized (lock) {
                // The user decided, so removing the notification must not discard the comparison of refused changes
                if (activeNotification == this) {
                    activeNotification = null;
                }
            }
            return OnClickBehaviour.REMOVE;
        }

        List<DatabaseChange> getPendingChanges() {
            return pendingChanges;
        }

        private void keepUnappliedChanges(List<DatabaseChange> unappliedChanges) {
            DatabaseChangeResolverFactory resolverFactory =
                    new DatabaseChangeResolverFactory(dialogService, database, preferences, stateManager, nativeDesktop);
            pendingChanges = unappliedChanges.stream()
                                             .map(change -> refreshChangeForReview(change, resolverFactory))
                                             .toList();
            pendingChanges.forEach(change -> change.setAccepted(false));
        }

        private void watchForRemoval(FileSnapshot scannedState) {
            if (getGroup() == null) {
                return;
            }
            ObservableList<?> notifications = getGroup().getNotifications();
            notifications.addListener(new ListChangeListener<Object>() {
                @Override
                public void onChanged(Change<?> change) {
                    if (!notifications.contains(ExternalLibraryChangeNotification.this)) {
                        notifications.removeListener(this);
                        notificationRemoved(ExternalLibraryChangeNotification.this, scannedState);
                    }
                }
            });
        }
    }

    /// Updates the comparison against the live entry so the next review shows any edits made since the original scan.
    private DatabaseChange refreshChangeForReview(DatabaseChange change, DatabaseChangeResolverFactory resolverFactory) {
        if (change instanceof EntryChange entryChange) {
            return database.getDatabase().getEntryById(entryChange.getOldEntry().getId())
                           .<DatabaseChange>map(current -> new EntryChange(current, entryChange.getNewEntry(), database, resolverFactory))
                           .orElse(change);
        }
        if (change instanceof EntryDelete entryDelete) {
            return database.getDatabase().getEntryById(entryDelete.getDeletedEntry().getId())
                           .<DatabaseChange>map(current -> new EntryDelete(current, database, resolverFactory))
                           .orElse(change);
        }
        return change;
    }

    /// Applies a review if its file version is still current or if a manual save replaced that version.
    /// When the review is applied after such a save, the notification retains only the accepted changes
    /// that could not be applied.
    /// The next review compares pending entry edits and deletions with the live library when the entry still exists.
    ///
    /// @param resolvedChanges          the changes with the user's review decisions
    /// @param resolvedChangesMatchDisk whether applying the review makes the library match the reviewed file
    /// @param scannedState             the file snapshot the review was based on
    /// @return `true` to remove the notification, or `false` to keep it available for retry
    // [impl->req~ux.external-library-changes.current-review~1]
    boolean applyReview(List<DatabaseChange> resolvedChanges, boolean resolvedChangesMatchDisk, FileSnapshot scannedState) {
        synchronized (lock) {
            if (isClosed()) {
                return true;
            }
            if (changeDetectionSuspended) {
                dialogService.notify(Localization.lang("The library is currently being saved. Please try again."));
                return false;
            }
            if (activeNotification != null && activeNotification.scannedState.equals(scannedState)) {
                FileSnapshot replacementState = activeNotification.replacementState;
                if (replacementState != null
                        && comparison instanceof FileComparison.Settled(
                        FileSnapshot file
                )
                        && replacementState.equals(file)
                        && monitoredPath.stream().anyMatch(replacementState::matches)) {
                    // The save replaced the reviewed version, so the review holds the remaining copy of those edits.
                    List<DatabaseChange> unappliedChanges = DatabaseChange.applyAcceptedChangesAndGetUnapplied(resolvedChanges, undoManager);
                    if (unappliedChanges.isEmpty()) {
                        return true;
                    }
                    activeNotification.keepUnappliedChanges(unappliedChanges);
                    dialogService.notify(Localization.lang("Some changes could not be applied because the library was changed in the meantime."));
                    return false;
                }
            }
            if (!isReviewPendingFor(scannedState) || monitoredPath.stream().noneMatch(scannedState::matches)) {
                dialogService.notify(Localization.lang("No changes were applied because the file was changed again in the meantime."));
                scanIfFileChanged();
                return true;
            }
            applyResolvedChanges(resolvedChanges, resolvedChangesMatchDisk, scannedState);
            return true;
        }
    }

    @Override
    public void fileUpdated() {
        synchronized (lock) {
            if (isClosed() || changeDetectionSuspended) {
                return;
            }
            if (comparison instanceof FileComparison.Failed) {
                comparison = new FileComparison.Due();
            }
            scanIfFileChanged();
        }
    }

    /// Defers file comparisons during a save. [#resumeChangeDetection()] checks for writes received during the pause.
    /// A pending review can survive a save only while its reviewed version or a replacement written by JabRef is current.
    ///
    /// @return the expected file snapshot to pass to the writer when preserving a pending review
    public Optional<FileSnapshot> suspendChangeDetection() {
        synchronized (lock) {
            changeDetectionSuspended = true;
            reviewAtSaveStart = null;
            if (isClosed() || activeNotification == null) {
                return Optional.empty();
            }
            if (isReviewPendingFor(activeNotification.scannedState)
                    && monitoredPath.stream().anyMatch(activeNotification.scannedState::matches)) {
                reviewAtSaveStart = activeNotification;
                return Optional.of(activeNotification.scannedState);
            }
            if (comparison instanceof FileComparison.Settled(
                    FileSnapshot file
            )
                    && file.equals(activeNotification.replacementState)
                    && monitoredPath.stream().anyMatch(file::matches)) {
                reviewAtSaveStart = activeNotification;
                return Optional.of(file);
            }
            return Optional.empty();
        }
    }

    // [impl->req~ux.external-library-changes.after-save~1]
    public void resumeChangeDetection() {
        synchronized (lock) {
            changeDetectionSuspended = false;
            reviewAtSaveStart = null;
            scanIfFileChanged();
        }
    }

    /// Records a committed save or a completed comparison using the snapshot associated with that operation.
    /// An unknown snapshot forces the next file event or save attempt to check the file again.
    public void markConsistentWithDisk(@Nullable FileSnapshot diskState) {
        synchronized (lock) {
            if (isClosed()) {
                // The save outlived the monitor
                return;
            }
            if (changeDetectionSuspended && activeNotification != null) {
                activeNotification.replacementState = activeNotification == reviewAtSaveStart ? diskState : null;
            }
            settle(diskState);
            clearScanFailure();
        }
    }

    public Optional<FileSnapshot> getAutosaveFileState() {
        synchronized (lock) {
            return Optional.ofNullable(autosaveFileState);
        }
    }

    private void scanIfFileChanged() {
        if (isClosed()) {
            return;
        }
        monitoredPath.ifPresent(path -> {
            FileSnapshot currentState = FileSnapshot.read(path);
            if (currentState == null) {
                scheduleFileRecheck(path);
            } else {
                scanIfNewSnapshot(path, currentState);
            }
        });
    }

    private void scanIfNewSnapshot(Path path, FileSnapshot currentState) {
        if (!comparison.covers(currentState)) {
            FileComparison.Running scan = new FileComparison.Running(currentState, undoManager.getHistoryRevision());
            comparison = scan;
            scanForChanges(path, scan);
        }
    }

    private void scanForChanges(Path path, FileComparison.Running scan) {
        ChangeScanner scanner = new ChangeScanner(database, dialogService, preferences, entryTypesManager, stateManager, nativeDesktop);
        BackgroundTask.wrap(() -> scanner.scanFile(path))
                      .onSuccess(result -> result.ifPresentOrElse(
                              changes -> processScan(path, scan, changes),
                              () -> scanFailed(path, scan)))
                      .onFailure(e -> {
                          LOGGER.error("Could not compare the library with {}", path, e);
                          scanFailed(path, scan);
                      })
                      .executeWith(taskExecutor);
    }

    private void processScan(Path path, FileComparison.Running scan, List<DatabaseChange> changes) {
        synchronized (lock) {
            if (!isCurrentScan(path, scan)) {
                return;
            }
            clearScanFailure();
            if (changes.isEmpty()) {
                withdrawActiveNotification();
                settle(scan.file());
            } else {
                comparison = new FileComparison.ReviewPending(scan.file(), scan.historyRevision());
                notifyExternalChanges(changes, scan.file());
                listeners.forEach(listener -> listener.databaseChanged(changes));
            }
        }
    }

    private void scanFailed(Path path, FileComparison.Running scan) {
        synchronized (lock) {
            if (isCurrentScan(path, scan)) {
                comparison = new FileComparison.Failed(scan.file());
                reportScanFailure(path);
            }
        }
    }

    /// Checks the snapshot again after parsing so that a newer write or an unreadable snapshot never authorizes a save.
    private boolean isCurrentScan(Path path, FileComparison.Running scan) {
        // A replacement scan can have the same file snapshot and undo history revision.
        if (comparison != scan) {
            return false;
        }
        if (changeDetectionSuspended) {
            comparison = new FileComparison.Due();
            return false;
        }
        if (!scan.file().matches(path)) {
            scheduleFileRecheck(path);
            return false;
        }
        return true;
    }

    // [impl->req~ux.external-library-changes.retry-unverified-scan~1]
    private void scheduleFileRecheck(Path path) {
        if (comparison instanceof FileComparison.RecheckScheduled) {
            return;
        }
        FileComparison.RecheckScheduled recheck = new FileComparison.RecheckScheduled();
        comparison = recheck;
        taskExecutor.schedule(BackgroundTask.wrap(() -> Optional.ofNullable(FileSnapshot.read(path)))
                                            .onSuccess(state -> state.ifPresentOrElse(
                                                    snapshot -> completeFileRecheck(path, recheck, snapshot),
                                                    () -> failFileRecheck(path, recheck)))
                                            .onFailure(exception -> {
                                                LOGGER.error("Could not check {} for changes", path, exception);
                                                failFileRecheck(path, recheck);
                                            }),
                FILE_RECHECK_DELAY_MILLIS, TimeUnit.MILLISECONDS);
    }

    /// Schedules a comparison when the recheck still applies and finds a new file version.
    private void completeFileRecheck(Path path, FileComparison.RecheckScheduled recheck, FileSnapshot snapshot) {
        synchronized (lock) {
            if (finishRecheck(recheck)) {
                scanIfNewSnapshot(path, snapshot);
            }
        }
    }

    private void failFileRecheck(Path path, FileComparison.RecheckScheduled recheck) {
        synchronized (lock) {
            if (finishRecheck(recheck)) {
                reportScanFailure(path);
            }
        }
    }

    /// Ends the recheck if it still owns the comparison state.
    ///
    /// @return whether its result is still needed; while saving, it is not, because resuming checks the file anyway
    private boolean finishRecheck(FileComparison.RecheckScheduled recheck) {
        if (comparison != recheck) {
            return false;
        }
        comparison = new FileComparison.Due();
        return !changeDetectionSuspended;
    }

    // [impl->req~jabgui.autosaveandbackup.report-unreadable-external-file~1]
    private void reportScanFailure(Path path) {
        if (scanFailureNotification == null) {
            Notifications.FileNotification notification = new Notifications.FileNotification(
                    Localization.lang("Could not read file."),
                    libraryTab.isAutosaveEnabled()
                    ? Localization.lang("JabRef could not check %0 for external changes. Autosave will wait. Check the file or save the library to a different file.", path.toString())
                    : Localization.lang("JabRef could not check %0 for external changes. Check the file or save the library to a different file.", path.toString()));
            scanFailureNotification = notification;
            dialogService.notify(notification);
        }
    }

    private void clearScanFailure() {
        Notifications.FileNotification notification = scanFailureNotification;
        scanFailureNotification = null;
        if (notification != null) {
            // Autosave calls this from a background thread
            UiTaskExecutor.runNowOrInJavaFXThread(() -> {
                if (notification.getGroup() != null) {
                    notification.remove();
                }
            });
        }
    }

    // [impl->req~ux.external-library-changes.refused-changes~1]
    // [impl->req~ux.external-library-changes.later-edits~1]

    /// Applies the accepted external changes and updates the library's dirty state.
    /// If a change is refused, the library stays dirty and the remaining differences are offered for review again.
    ///
    /// @param resolvedChanges          the externally resolved changes to apply to the in-memory database
    /// @param resolvedChangesMatchDisk `true` if the accepted result now matches the file on disk, so the library can be marked clean unless it was edited after the comparison; `false` if the resolved result differs from disk and still needs saving
    void applyResolvedChanges(List<DatabaseChange> resolvedChanges, boolean resolvedChangesMatchDisk, @Nullable FileSnapshot scannedState) {
        // Checked first, because applying the changes is recorded as well
        boolean editedAfterComparison = isEditedAfterComparison();
        if (!DatabaseChange.applyAcceptedChanges(resolvedChanges, undoManager)) {
            // The file still differs from the library in the refused changes. Comparing again offers exactly what is
            // left, based on the current state of the library.
            undoManager.markChanged();
            dialogService.notify(Localization.lang("Some changes could not be applied because the library was changed in the meantime."));
            synchronized (lock) {
                comparison = new FileComparison.Due();
                if (!changeDetectionSuspended) {
                    scanIfFileChanged();
                }
            }
            return;
        }

        if (resolvedChangesMatchDisk && !editedAfterComparison) {
            libraryTab.resetChangedProperties(scannedState);
        } else {
            // Nothing on the stack describes a denied change - denying one records nothing - but the
            // file no longer matches what the user chose to keep, so the library still needs saving.
            // The same holds for edits made after the comparison: the review did not show them.
            undoManager.markChanged();
            synchronized (lock) {
                if (scannedState != null && isReviewPendingFor(scannedState)) {
                    settle(scannedState);
                }
            }
        }
    }

    private boolean isEditedAfterComparison() {
        synchronized (lock) {
            return comparison instanceof FileComparison.ReviewPending(
                    _,
                    long comparedRevision
            )
                    && undoManager.getHistoryRevision() != comparedRevision;
        }
    }

    public void addListener(DatabaseChangeListener listener) {
        listeners.add(listener);
    }

    public void unregister() {
        synchronized (lock) {
            comparison = new FileComparison.Closed();
            reviewAtSaveStart = null;
            clearScanFailure();
        }
        // A closed monitor does not apply decisions anymore, so it must not keep offering the review
        UiTaskExecutor.runNowOrInJavaFXThread(this::withdrawActiveNotification);
        monitoredPath.ifPresent(path -> fileMonitor.removeListener(path, this));
    }
}
