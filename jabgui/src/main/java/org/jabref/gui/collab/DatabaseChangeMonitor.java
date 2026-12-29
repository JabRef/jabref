package org.jabref.gui.collab;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.IntStream;

import javafx.beans.value.ChangeListener;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;

import org.jabref.gui.DialogService;
import org.jabref.gui.LibraryTab;
import org.jabref.gui.Notifications;
import org.jabref.gui.StateManager;
import org.jabref.gui.collab.entryadd.EntryAdd;
import org.jabref.gui.collab.entrychange.EntryChange;
import org.jabref.gui.collab.entrydelete.EntryDelete;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.util.UiTaskExecutor;
import org.jabref.logic.importer.ParserResult;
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
import org.jabref.model.metadata.MetaData;
import org.jabref.model.metadata.event.MetaDataChangedEvent;
import org.jabref.model.undo.CompoundEdit;
import org.jabref.model.undo.UndoableConflictedCopyReceipt;
import org.jabref.model.util.FileUpdateListener;
import org.jabref.model.util.FileUpdateMonitor;

import com.dlsc.gemsfx.infocenter.Notification.OnClickBehaviour;
import com.dlsc.gemsfx.infocenter.NotificationAction;
import com.google.common.eventbus.Subscribe;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class DatabaseChangeMonitor implements FileUpdateListener {

    private static final Logger LOGGER = LoggerFactory.getLogger(DatabaseChangeMonitor.class);
    private static final Set<CopyVersion> WARNED_UNREADABLE_COPIES = ConcurrentHashMap.newKeySet();
    private static final long FILE_RECHECK_DELAY_MILLIS = 250;
    private static final int FILE_STABILITY_CONFIRMATIONS = 2;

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
    @Nullable private LibraryBaseline baseline;
    private boolean synchronizing;
    private final boolean observeSynchronizationPreferences;
    @Nullable private FileSnapshot baselineToAdopt;
    private final ChangeListener<Boolean> synchronizingListener = (_, _, _) -> updateSynchronizing();
    private final ChangeListener<Boolean> mergingCopiesListener = (_, _, _) -> mergeConflictedCopies();
    private final Consumer<Path> copyFileListener = this::copyFileUpdated;
    private final Set<Notifications.FileNotification> copyNotifications = new HashSet<>();
    private final Map<Path, FileSnapshot> mergedConflictedCopies = new HashMap<>();
    private final Map<CopyVersion, Boolean> copiesAwaitingSave = new HashMap<>();
    @Nullable private CopyMerge activeCopyMerge;
    @Nullable private ExternalLibraryChangeNotification activeNotification;
    @Nullable private ExternalLibraryChangeNotification reviewAtSaveStart;
    private Notifications.@Nullable FileNotification scanFailureNotification;

    /// Updated under [#lock]. Background scans also read it to skip superseded work before parsing.
    // [impl->req~ux.external-library-changes.comparison-state~1]
    private volatile FileComparison comparison = new FileComparison.Due();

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
        this.observeSynchronizationPreferences = database.getLocation() == DatabaseLocation.LOCAL;

        this.listeners = new ArrayList<>();

        monitoredPath.ifPresent(path -> {
            settle(initialFileState.apply(path));
            synchronizing = isSynchronizing();
            baseline = autosaveFileState == null ? null : captureBaseline();
            if (observeSynchronizationPreferences) {
                preferences.getLibraryPreferences().synchronizeWithFileProperty().addListener(synchronizingListener);
                preferences.getLibraryPreferences().mergeConflictedCopiesProperty().addListener(mergingCopiesListener);
                database.getMetaData().registerListener(this);
            }
            try {
                fileMonitor.addListenerForFile(path, this);
                if (observeSynchronizationPreferences) {
                    fileMonitor.addListenerForDirectory(path.toAbsolutePath().getParent(), copyFileListener);
                }
            } catch (IOException e) {
                LOGGER.error("Error while trying to monitor {}", path, e);
            }
            // An edit between parsing and watcher registration may never generate an event.
            synchronized (lock) {
                scanIfFileChanged();
            }
        });
        mergeConflictedCopies();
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

    public boolean isReviewPending() {
        synchronized (lock) {
            return activeNotification != null || scanFailureNotification != null;
        }
    }

    public boolean hasUnreadableExternalChanges() {
        synchronized (lock) {
            return scanFailureNotification != null;
        }
    }

    public boolean reviewPendingChanges() {
        ExternalLibraryChangeNotification notification;
        synchronized (lock) {
            notification = activeNotification;
            if (notification == null) {
                return scanFailureNotification == null;
            }
        }
        if (notification.review() != OnClickBehaviour.REMOVE) {
            return false;
        }
        if (notification.getGroup() != null) {
            notification.remove();
        }
        synchronized (lock) {
            return activeNotification == null && scanFailureNotification == null;
        }
    }

    /// Discards an in-memory baseline taken from a library modified by a migration.
    public void forgetBaseline() {
        synchronized (lock) {
            baseline = null;
            baselineToAdopt = null;
        }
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
        mergeConflictedCopies();
    }

    private void updateSynchronizing() {
        synchronized (lock) {
            boolean enabled = isSynchronizing();
            if (isClosed() || enabled == synchronizing) {
                return;
            }
            synchronizing = enabled;
            baseline = null;
            baselineToAdopt = enabled && activeNotification == null ? autosaveFileState : null;
            if (comparison instanceof FileComparison.Settled && enabled && !libraryTab.isModified()) {
                baseline = captureBaseline();
                baselineToAdopt = null;
                mergeConflictedCopies();
                return;
            }
            if (comparison instanceof FileComparison.Settled && activeNotification != null && activeNotification.replacementState != null) {
                // A manual save replaced the file under review. The notification holds the remaining copy.
                return;
            }
            withdrawActiveNotification();
            comparison = new FileComparison.Due();
            scanIfFileChanged();
        }
    }

    private @Nullable LibraryBaseline captureBaseline() {
        if (!isSynchronizing()) {
            return null;
        }
        return LibraryBaseline.of(database, preferences.getCitationKeyPatternPreferences().getKeyPatterns());
    }

    @Nullable ExternalLibraryChangeNotification getActiveNotification() {
        synchronized (lock) {
            return activeNotification;
        }
    }

    void notifyExternalChanges(List<DatabaseChange> changes, FileSnapshot scannedState, Map<EntryAdd, List<String>> deletedOrigins) {
        withdrawActiveNotification();

        ExternalLibraryChangeNotification notification = new ExternalLibraryChangeNotification(changes, scannedState, deletedOrigins);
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
        private final List<DatabaseChange> comparedChanges;
        private final Map<EntryAdd, List<String>> deletedOrigins;
        private List<DatabaseChange> pendingChanges;
        @Nullable private FileSnapshot replacementState;

        public ExternalLibraryChangeNotification(List<DatabaseChange> changes, FileSnapshot scannedState, Map<EntryAdd, List<String>> deletedOrigins) {
            super(Localization.lang("External changes detected"),
                    Localization.lang("The library has been modified by another program.") + "\n" +
                            monitoredPath.map(Path::toString).orElse(""));
            this.scannedState = scannedState;
            this.comparedChanges = List.copyOf(changes);
            this.deletedOrigins = Map.copyOf(deletedOrigins);
            this.pendingChanges = comparedChanges;
            setOnClick(_ -> OnClickBehaviour.NONE);

            NotificationAction<Path> dismissAction = new NotificationAction<>(Localization.lang("Dismiss changes"), _ -> {
                synchronized (lock) {
                    if (isReviewPendingFor(scannedState)) {
                        rebaseAfterReview(comparedChanges, comparedChanges, deletedOrigins);
                        settle(scannedState);
                    }
                    notificationRemoved(this, scannedState);
                }
                return OnClickBehaviour.REMOVE;
            });

            NotificationAction<Path> reviewAction = new NotificationAction<>(Localization.lang("Review changes"), _ -> review());
            getActions().addAll(dismissAction, reviewAction);
        }

        private OnClickBehaviour review() {
            DatabaseChangesResolverDialog resolver = new DatabaseChangesResolverDialog(
                    getPendingChanges(), database, Localization.lang("External Changes Resolver"));
            if (dialogService.showCustomDialogAndWait(resolver).orElse(false)) {
                return completeReview(resolver.getResolvedChanges(), resolver.resolvedChangesMatchDisk(), scannedState);
            }
            return OnClickBehaviour.NONE;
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
                    List<DatabaseChange> unappliedChanges = applyChanges(resolvedChanges);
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
            ExternalLibraryChangeNotification reviewedNotification = activeNotification;
            if (applyResolvedChanges(resolvedChanges, resolvedChangesMatchDisk, scannedState)) {
                if (reviewedNotification != null && isSynchronizing()) {
                    rebaseAfterReview(reviewedNotification.comparedChanges, resolvedChanges, reviewedNotification.deletedOrigins);
                }
                settle(scannedState);
            }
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
            if (comparison instanceof FileComparison.Settled) {
                mergeConflictedCopies();
            }
        }
    }

    /// Defers file comparisons during a save. [#resumeChangeDetection()] checks for writes received during the pause.
    /// A pending review can survive a save only while its reviewed version or a replacement written by JabRef is current.
    ///
    /// @return the expected file snapshot to pass to the writer when preserving a pending review
    public Optional<FileSnapshot> suspendChangeDetection() {
        synchronized (lock) {
            changeDetectionSuspended = true;
            activeCopyMerge = null;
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
            if (comparison instanceof FileComparison.Settled) {
                mergeConflictedCopies();
            }
        }
    }

    public void rememberDeletedCopyItems() {
        synchronized (lock) {
            LibraryBaseline currentBaseline = baseline;
            if (currentBaseline != null && isMergingConflictedCopies()) {
                currentBaseline.rememberDeletedCopyItems(database);
            }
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
            baseline = captureBaseline();
            baselineToAdopt = null;
            clearScanFailure();
        }
    }

    /// Offers deletion only once the merge has been written to the monitored library.
    public void offerDeletionOfSavedConflictedCopies(Path targetPath) {
        Map<CopyVersion, Boolean> savedCopies;
        synchronized (lock) {
            if (isClosed() || monitoredPath.filter(targetPath::equals).isEmpty()) {
                return;
            }
            List<String> receipts = database.getMetaData().getMergedConflictedCopyVersions();
            savedCopies = new HashMap<>(copiesAwaitingSave);
            savedCopies.keySet().removeIf(copy -> !receipts.contains(copy.receipt()));
            copiesAwaitingSave.keySet().removeAll(savedCopies.keySet());
        }
        if (!savedCopies.isEmpty()) {
            UiTaskExecutor.runNowOrInJavaFXThread(() -> savedCopies.forEach((copy, everythingApplied) ->
                    showCopyNotification(new ConflictedCopyMergedNotification(copy, everythingApplied), () -> {
                    })));
        }
    }

    public Optional<FileSnapshot> getAutosaveFileState() {
        synchronized (lock) {
            return Optional.ofNullable(autosaveFileState);
        }
    }

    private void scanIfFileChanged() {
        if (isClosed() || changeDetectionSuspended) {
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
            if (synchronizing) {
                scheduleStabilityCheck(path, scan, FILE_STABILITY_CONFIRMATIONS);
            } else {
                scanForChanges(path, scan);
            }
        }
    }

    /// Check that the writer has finished before parsing. Scheduling the checks leaves scan workers available
    /// between samples, and a superseded scan can stop before it queues more work.
    private void scheduleStabilityCheck(Path path, FileComparison.Running scan, int remainingChecks) {
        taskExecutor.schedule(BackgroundTask.wrap(() -> comparison == scan && scan.file().matches(path))
                                            .onSuccess(stable -> onStabilityChecked(path, scan, remainingChecks, stable))
                                            .onFailure(e -> {
                                                LOGGER.error("Could not check whether {} is stable", path, e);
                                                scanFailed(path, scan);
                                            }),
                FILE_RECHECK_DELAY_MILLIS, TimeUnit.MILLISECONDS);
    }

    private void onStabilityChecked(Path path, FileComparison.Running scan, int remainingChecks, boolean stable) {
        if (!stable) {
            synchronized (lock) {
                if (comparison == scan) {
                    scheduleFileRecheck(path);
                }
            }
            return;
        }
        if (comparison != scan) {
            return;
        }
        if (remainingChecks == 1) {
            scanForChanges(path, scan);
        } else {
            scheduleStabilityCheck(path, scan, remainingChecks - 1);
        }
    }

    private void scanForChanges(Path path, FileComparison.Running scan) {
        ChangeScanner scanner = new ChangeScanner(database, dialogService, preferences, entryTypesManager, stateManager, nativeDesktop);
        compareInBackground(path, scan, scanner, () -> scanner.parseForComparison(path));
    }

    private void compareInBackground(Path path, FileComparison.Running scan, ChangeScanner scanner,
                                     Callable<Optional<ParserResult>> loadParsedFile) {
        BackgroundTask.wrap(() -> {
                          if (comparison != scan) {
                              return Optional.<FileScan>empty();
                          }
                          return loadParsedFile.call().map(parsed -> {
                              long historyRevision = undoManager.getHistoryRevision();
                              return new FileScan(parsed, scanner.compare(parsed), historyRevision);
                          });
                      })
                      .onSuccess(result -> result.ifPresentOrElse(
                              fileScan -> processScan(path, scan, scanner, fileScan),
                              () -> scanFailed(path, scan)))
                      .onFailure(e -> {
                          LOGGER.error("Could not compare the library with {}", path, e);
                          scanFailed(path, scan);
                      })
                      .executeWith(taskExecutor);
    }

    @NullMarked
    private record FileScan(ParserResult parsed, List<DatabaseChange> changes, long historyRevision) {
    }

    /// Retry an outdated comparison in the background using the same parsed file.
    // [impl->req~ux.external-library-changes.automatic-merge~1]
    // [impl->req~ux.external-library-changes.later-edits~1]
    private void processScan(Path path, FileComparison.Running scan, ChangeScanner scanner, FileScan fileScan) {
        synchronized (lock) {
            if (!isCurrentScan(path, scan)) {
                return;
            }
            boolean adoptingBaseline = scan.file().equals(baselineToAdopt);
            if (baseline != null || adoptingBaseline) {
                long historyRevision = undoManager.getHistoryRevision();
                if (fileScan.historyRevision() != historyRevision) {
                    ParserResult parsed = fileScan.parsed();
                    compareInBackground(path, scan, scanner, () -> Optional.of(parsed));
                    return;
                }
                if (scan.historyRevision() != historyRevision) {
                    scan = new FileComparison.Running(scan.file(), historyRevision);
                    comparison = scan;
                }
            }
            List<DatabaseChange> changes = fileScan.changes();
            clearScanFailure();
            withdrawActiveNotification();
            if (adoptingBaseline) {
                rebaseAfterReview(changes, changes, Map.of());
                baselineToAdopt = null;
                settle(scan.file());
                mergeConflictedCopies();
                return;
            }
            baselineToAdopt = null;
            List<DatabaseChange> toReview = changes;
            Map<EntryAdd, List<String>> deletedOrigins = Map.of();
            // [impl->req~ux.external-library-changes.review-empty-library~1]
            // An empty external file could be an interrupted write. Ask before removing the entire bibliography.
            if (baseline != null && (fileScan.parsed().getDatabase().hasEntries() || !database.getDatabase().hasEntries())) {
                ChangeTriage.Triage triage = scanner.triage(baseline, changes);
                toReview = synchronize(scan, scanner, baseline, triage);
                deletedOrigins = triage.deletedOrigins();
                if (comparison != scan) {
                    return;
                }
            }
            if (toReview.isEmpty()) {
                settle(scan.file());
            } else {
                comparison = new FileComparison.ReviewPending(scan.file(), scan.historyRevision());
                notifyExternalChanges(toReview, scan.file(), deletedOrigins);
                for (DatabaseChangeListener listener : listeners) {
                    listener.databaseChanged(toReview);
                }
            }
            mergeConflictedCopies();
        }
    }

    private List<DatabaseChange> synchronize(FileComparison.Running scan, ChangeScanner scanner, LibraryBaseline scannedBaseline, ChangeTriage.Triage triage) {
        if (!triage.diskOnly().isEmpty()) {
            boolean matchesDisk = triage.bothSides().isEmpty() && triage.memoryOnly().isEmpty();
            if (!applyResolvedChanges(triage.diskOnly(), matchesDisk, scan.file())) {
                return List.of();
            }
            dialogService.notify(Localization.lang("Merged %0 change(s) from the library file", String.valueOf(triage.diskOnly().size())));
        }
        List<DatabaseChange> toReview = scanner.changesToReview(triage);
        List<DatabaseChange> unresolved = new ArrayList<>(toReview);
        unresolved.addAll(triage.memoryOnly());
        LibraryBaseline updated = captureBaseline();
        if (updated != null) {
            ChangeTriage.keepUnresolved(updated, scannedBaseline, unresolved, triage.deletedOrigins());
            triage.ancestors().forEach((change, ancestor) -> updated.recordEntry(change.getEntryAfterApplying().getId(), ancestor));
        }
        baseline = updated;
        return toReview;
    }

    private void scanFailed(Path path, FileComparison.Running scan) {
        synchronized (lock) {
            if (isCurrentScan(path, scan)) {
                withdrawActiveNotification();
                comparison = new FileComparison.Failed(scan.file());
                reportScanFailure(path);
            }
        }
    }

    private void copyFileUpdated(Path candidate) {
        if (monitoredPath.filter(library -> ConflictedCopies.isConflictedCopy(library, candidate)).isPresent()) {
            mergeConflictedCopies();
        }
    }

    /// Starts a pass over copies left by a sync client, against the same baseline for every copy.
    /// Directory discovery and snapshot reads run in the background. A newer pass supersedes this one.
    /// [impl->req~ux.external-library-changes.conflicted-copies~2]
    private void mergeConflictedCopies() {
        Path path = monitoredPath.orElse(null);
        CopyMerge merge;
        synchronized (lock) {
            LibraryBaseline scannedBaseline = baseline;
            if (path == null || scannedBaseline == null || isClosed() || changeDetectionSuspended || !isMergingConflictedCopies()) {
                return;
            }
            merge = new CopyMerge(scannedBaseline);
            activeCopyMerge = merge;
        }
        BackgroundTask.wrap(() -> ConflictedCopies.find(path).stream()
                                                  .flatMap(copy -> Optional.ofNullable(FileSnapshot.read(copy))
                                                                           .filter(FileSnapshot::exists)
                                                                           .map(state -> new CopyVersion(copy, state))
                                                                           .stream())
                                                  .toList())
                      .onSuccess(copies -> mergeNextCopy(merge, copies.iterator()))
                      .onFailure(e -> LOGGER.warn("Could not check for conflicted copies of {}", path, e))
                      .executeWith(taskExecutor);
    }

    @NullMarked
    private record CopyMerge(LibraryBaseline baseline) {
    }

    @NullMarked
    private record CopyVersion(Path path, FileSnapshot state) {
        String receiptPrefix() {
            return Base64.getUrlEncoder().encodeToString(path.getFileName().toString().getBytes(StandardCharsets.UTF_8)) + ":";
        }

        String receipt() {
            return receiptPrefix() + state.size() + ":" + state.lastModifiedTime();
        }
    }

    private boolean isCurrentCopyMerge(CopyMerge merge) {
        return activeCopyMerge == merge && baseline == merge.baseline() && !changeDetectionSuspended && !isClosed() && isMergingConflictedCopies();
    }

    private void mergeNextCopy(CopyMerge merge, Iterator<CopyVersion> copies) {
        synchronized (lock) {
            if (!isCurrentCopyMerge(merge)) {
                return;
            }
            while (copies.hasNext()) {
                CopyVersion copy = copies.next();
                if (copy.state().equals(mergedConflictedCopies.get(copy.path()))
                        || database.getMetaData().getMergedConflictedCopyVersions().contains(copy.receipt())) {
                    continue;
                }
                ChangeScanner scanner = new ChangeScanner(database, dialogService, preferences, entryTypesManager, stateManager, nativeDesktop);
                compareCopyInBackground(merge, copies, copy, scanner, () -> parseStableCopy(scanner, copy));
                return;
            }
            activeCopyMerge = null;
        }
    }

    private void compareCopyInBackground(CopyMerge merge, Iterator<CopyVersion> copies, CopyVersion copy,
                                         ChangeScanner scanner, Callable<Optional<ParserResult>> loadParsedCopy) {
        BackgroundTask.wrap(() -> loadParsedCopy.call().map(parsed -> {
                          long historyRevision = undoManager.getHistoryRevision();
                          return new FileScan(parsed, scanner.compare(parsed), historyRevision);
                      }))
                      .onSuccess(scanned -> {
                          synchronized (lock) {
                              if (!isCurrentCopyMerge(merge)) {
                                  return;
                              }
                              if (scanned.isPresent() && copy.state().matches(copy.path())) {
                                  FileScan scan = scanned.orElseThrow();
                                  if (scan.historyRevision() != undoManager.getHistoryRevision()) {
                                      compareCopyInBackground(merge, copies, copy, scanner, () -> Optional.of(scan.parsed()));
                                      return;
                                  }
                                  mergedConflictedCopies.put(copy.path(), copy.state());
                                  reviewCopy(scanner, scanner.triageCopy(merge.baseline(), scan.changes()), copy);
                              }
                              mergeNextCopy(merge, copies);
                          }
                      })
                      .onFailure(e -> {
                          synchronized (lock) {
                              if (!isCurrentCopyMerge(merge)) {
                                  return;
                              }
                              if (WARNED_UNREADABLE_COPIES.add(copy)) {
                                  LOGGER.warn("Could not read conflicted copy {}", copy.path(), e);
                                  dialogService.notify(Localization.lang("Could not read the conflicted copy '%0'.", copy.path().getFileName().toString()));
                              }
                              mergeNextCopy(merge, copies);
                          }
                      })
                      .executeWith(taskExecutor);
    }

    private void reviewCopy(ChangeScanner scanner, ChangeTriage.Triage triage, CopyVersion copy) {
        List<DatabaseChange> additions = triage.diskOnly();
        if (triage.bothSides().isEmpty()) {
            if (applyCopyReview(copy.path(), copy.state(), additions)) {
                notifyCopyAdditions(copy, additions.size());
            }
            return;
        }
        if (!additions.isEmpty()) {
            if (!applyChanges(additions).isEmpty()) {
                mergedConflictedCopies.remove(copy.path(), copy.state());
                dialogService.notify(Localization.lang("Some changes could not be applied because the library was changed in the meantime."));
                return;
            }
            notifyCopyAdditions(copy, additions.size());
        }
        List<DatabaseChange> toReview = scanner.changesToReview(triage);
        if (toReview.isEmpty()) {
            applyCopyReview(copy.path(), copy.state(), List.of());
        } else {
            showCopyNotification(new ConflictedCopyReviewNotification(copy, toReview),
                    () -> mergedConflictedCopies.remove(copy.path(), copy.state()));
        }
    }

    private void notifyCopyAdditions(CopyVersion copy, int count) {
        if (count > 0) {
            dialogService.notify(Localization.lang("Merged %0 change(s) from the conflicted copy '%1'", String.valueOf(count), copy.path().getFileName().toString()));
        }
    }

    private void showCopyNotification(Notifications.FileNotification notification, Runnable onRemoval) {
        synchronized (lock) {
            if (isClosed()) {
                return;
            }
            dialogService.notify(notification);
            if (notification.getGroup() == null) {
                return;
            }
            copyNotifications.add(notification);
            ObservableList<?> notifications = notification.getGroup().getNotifications();
            notifications.addListener(new ListChangeListener<Object>() {
                @Override
                public void onChanged(Change<?> change) {
                    if (!notifications.contains(notification)) {
                        notifications.removeListener(this);
                        synchronized (lock) {
                            copyNotifications.remove(notification);
                            onRemoval.run();
                        }
                    }
                }
            });
        }
    }

    private void recordCopyReceipt(CompoundEdit edit, CopyVersion copy) {
        MetaData metaData = database.getMetaData();
        List<String> previousReceipts = metaData.getMergedConflictedCopyVersions().stream()
                                                .filter(receipt -> receipt.startsWith(copy.receiptPrefix()))
                                                .toList();
        edit.applyEdit(new UndoableConflictedCopyReceipt(metaData, previousReceipts, List.of(copy.receipt())));
    }

    /// Parses only the discovered version, once settled, and discards results if it changed while parsing.
    private static Optional<ParserResult> parseStableCopy(ChangeScanner scanner, CopyVersion copy) throws IOException {
        try {
            for (int sample = 0; sample < FILE_STABILITY_CONFIRMATIONS; sample++) {
                Thread.sleep(FILE_RECHECK_DELAY_MILLIS);
                if (!copy.state().matches(copy.path())) {
                    return Optional.empty();
                }
            }
        } catch (InterruptedException e) {
            LOGGER.debug("Interrupted while waiting for {} to stop changing; the merge is abandoned", copy.path(), e);
            Thread.currentThread().interrupt();
            return Optional.empty();
        }
        Optional<ParserResult> parsed;
        try {
            parsed = scanner.parseCopy(copy.path());
        } catch (IOException e) {
            if (copy.state().matches(copy.path())) {
                throw e;
            }
            LOGGER.debug("{} changed while being read; the merge is abandoned", copy.path(), e);
            return Optional.empty();
        }
        if (!copy.state().matches(copy.path())) {
            LOGGER.debug("{} changed while being parsed; the merge is abandoned", copy.path());
            return Optional.empty();
        }
        return parsed;
    }

    /// Nothing of the copy is left to look at, so it only clutters the folder; deleting stays the user's call, and a
    /// change the user rejected in the review lives on in the copy only.
    @NullMarked
    private class ConflictedCopyMergedNotification extends Notifications.FileNotification {
        ConflictedCopyMergedNotification(CopyVersion version, boolean everythingApplied) {
            super(Localization.lang("Conflicted copy merged"),
                    everythingApplied
                    ? Localization.lang("All changes of '%0' are in the library.", version.path().getFileName().toString())
                    : Localization.lang("Review of '%0' is complete. The changes you rejected exist only in the copy.", version.path().getFileName().toString()));
            setOnClick(_ -> OnClickBehaviour.REMOVE);
            getActions().add(new NotificationAction<>(Localization.lang("Delete copy"), _ -> deleteSavedCopy(version)));
        }
    }

    private OnClickBehaviour deleteSavedCopy(CopyVersion version) {
        synchronized (lock) {
            if (isClosed() || !database.getMetaData().getMergedConflictedCopyVersions().contains(version.receipt())) {
                return OnClickBehaviour.REMOVE;
            }
            if (changeDetectionSuspended) {
                return OnClickBehaviour.NONE;
            }
            Path copy = version.path();
            if (!Files.isRegularFile(copy, LinkOption.NOFOLLOW_LINKS) || !version.state().matches(copy)) {
                dialogService.notify(Localization.lang("'%0' has changed since it was merged and was not deleted.", copy.getFileName().toString()));
                return OnClickBehaviour.REMOVE;
            }
            Path stagingDirectory;
            try {
                stagingDirectory = Files.createTempDirectory(copy.getParent(), ".jabref-conflicted-copy-");
            } catch (IOException e) {
                LOGGER.error("Could not prepare to delete conflicted copy {}", copy, e);
                dialogService.notify(Localization.lang("Could not delete '%0'.", copy.getFileName().toString()));
                return OnClickBehaviour.NONE;
            }

            try {
                Path stagedCopy = stagingDirectory.resolve(copy.getFileName());
                if (!deleteVerifiedCopy(version, stagedCopy)) {
                    return OnClickBehaviour.REMOVE;
                }
            } catch (IOException e) {
                LOGGER.error("Could not delete conflicted copy {}", copy, e);
                dialogService.notify(Localization.lang("Could not delete '%0'.", copy.getFileName().toString()));
                return OnClickBehaviour.NONE;
            } finally {
                removeEmptyStagingDirectory(stagingDirectory);
            }
            MetaData metaData = database.getMetaData();
            List<String> receipts = new ArrayList<>(metaData.getMergedConflictedCopyVersions());
            receipts.remove(version.receipt());
            metaData.setMergedConflictedCopyVersions(receipts);
            mergedConflictedCopies.remove(copy, version.state());
            undoManager.markChanged();
            return OnClickBehaviour.REMOVE;
        }
    }

    /// Claims the directory entry atomically before verifying it, so a replacement at the original path survives.
    private boolean deleteVerifiedCopy(CopyVersion version, Path stagedCopy) throws IOException {
        Files.move(version.path(), stagedCopy, StandardCopyOption.ATOMIC_MOVE);
        if (!Files.isRegularFile(stagedCopy, LinkOption.NOFOLLOW_LINKS) || !version.state().matches(stagedCopy)) {
            if (restoreStagedCopy(version.path(), stagedCopy)) {
                dialogService.notify(Localization.lang("'%0' has changed since it was merged and was not deleted.", version.path().getFileName().toString()));
            }
            return false;
        }
        try {
            Files.delete(stagedCopy);
            return true;
        } catch (IOException e) {
            if (restoreStagedCopy(version.path(), stagedCopy)) {
                throw e;
            }
            LOGGER.warn("Could not delete or restore conflicted copy {}", stagedCopy, e);
            return false;
        }
    }

    /// Restores without overwriting a file a sync client created at the original path in the meantime.
    private boolean restoreStagedCopy(Path original, Path staged) {
        try {
            if (Files.isRegularFile(staged, LinkOption.NOFOLLOW_LINKS)) {
                Files.createLink(original, staged);
                Files.delete(staged);
                return true;
            }
        } catch (IOException | UnsupportedOperationException e) {
            LOGGER.warn("Could not restore the conflicted copy to {}", original, e);
        }
        dialogService.notify(Localization.lang("The conflicted copy was kept at '%0'.", staged.toString()));
        return false;
    }

    private void removeEmptyStagingDirectory(Path directory) {
        try {
            Files.delete(directory);
        } catch (DirectoryNotEmptyException e) {
            LOGGER.debug("The conflicted copy was kept in {}", directory, e);
        } catch (IOException e) {
            LOGGER.debug("Could not clean up {}", directory, e);
        }
    }

    @Nullable LibraryBaseline getBaseline() {
        return baseline;
    }

    /// Records the copy and its accepted changes in one undo step. The main-file baseline stays in place.
    boolean applyCopyReview(Path copy, FileSnapshot state, List<DatabaseChange> resolved) {
        CopyVersion version = new CopyVersion(copy, state);
        synchronized (lock) {
            if (isClosed() || changeDetectionSuspended || !isMergingConflictedCopies() || !state.matches(copy)) {
                return false;
            }
            List<DatabaseChange> unapplied = applyChanges(resolved, edit -> recordCopyReceipt(edit, version));
            if (!unapplied.isEmpty()) {
                mergedConflictedCopies.remove(copy, state);
                dialogService.notify(Localization.lang("Some changes could not be applied because the library was changed in the meantime."));
                return false;
            }
            copiesAwaitingSave.keySet().removeIf(previous -> previous.path().equals(copy));
            copiesAwaitingSave.put(version, resolved.stream().allMatch(DatabaseChange::isAccepted));
            return true;
        }
    }

    @NullMarked
    private class ConflictedCopyReviewNotification extends Notifications.FileNotification {
        ConflictedCopyReviewNotification(CopyVersion copy, List<DatabaseChange> changes) {
            super(Localization.lang("External changes detected"),
                    Localization.lang("The conflicted copy '%0' contains changes that need review.", copy.path().getFileName().toString()));
            long historyRevision = undoManager.getHistoryRevision();
            setOnClick(_ -> OnClickBehaviour.NONE);
            getActions().add(new NotificationAction<>(Localization.lang("Dismiss changes"), _ -> {
                synchronized (lock) {
                    mergedConflictedCopies.remove(copy.path(), copy.state());
                }
                return OnClickBehaviour.REMOVE;
            }));
            getActions().add(new NotificationAction<>(Localization.lang("Review changes"), _ -> {
                synchronized (lock) {
                    if (isClosed() || !isMergingConflictedCopies()) {
                        mergedConflictedCopies.remove(copy.path(), copy.state());
                        return OnClickBehaviour.REMOVE;
                    }
                    if (historyRevision != undoManager.getHistoryRevision() || !copy.state().matches(copy.path())) {
                        mergedConflictedCopies.remove(copy.path(), copy.state());
                        mergeConflictedCopies();
                        return OnClickBehaviour.REMOVE;
                    }
                }
                DatabaseChangesResolverDialog resolver = new DatabaseChangesResolverDialog(
                        changes, database, Localization.lang("External Changes Resolver"));
                if (!dialogService.showCustomDialogAndWait(resolver).orElse(false)) {
                    return OnClickBehaviour.NONE;
                }
                synchronized (lock) {
                    if (changeDetectionSuspended && !isClosed()) {
                        dialogService.notify(Localization.lang("The library is currently being saved. Please try again."));
                        return OnClickBehaviour.NONE;
                    }
                    if (historyRevision != undoManager.getHistoryRevision()
                            || !applyCopyReview(copy.path(), copy.state(), resolver.getResolvedChanges())) {
                        mergedConflictedCopies.remove(copy.path(), copy.state());
                        mergeConflictedCopies();
                    }
                }
                return OnClickBehaviour.REMOVE;
            }));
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

    /// After a review, every judged item has the disk version as its ancestor ([ChangeTriage#advance]); everything
    /// else, unsaved edits made since the scan included, keeps the ancestor it had. Without a baseline so far
    /// (synchronization switched on while the library was modified, the review settling the difference), the library
    /// is taken as the ancestor first. The caller holds [#lock].
    private void rebaseAfterReview(List<DatabaseChange> scanned, List<DatabaseChange> resolved, Map<EntryAdd, List<String>> deletedOrigins) {
        LibraryBaseline updated = baseline == null ? captureBaseline() : baseline.copy();
        if (updated != null) {
            ChangeTriage.advance(updated, scanned, resolved, deletedOrigins);
        }
        baseline = updated;
    }

    // [impl->req~ux.external-library-changes.refused-changes~1]
    // [impl->req~ux.external-library-changes.later-edits~1]
    boolean applyResolvedChanges(List<DatabaseChange> resolvedChanges, boolean resolvedChangesMatchDisk, @Nullable FileSnapshot scannedState) {
        long historyRevision = undoManager.getHistoryRevision();
        boolean editedAfterComparison = switch (comparison) {
            case FileComparison.Running(
                    _,
                    long revision
            ) ->
                    historyRevision != revision;
            case FileComparison.ReviewPending(
                    _,
                    long revision
            ) ->
                    historyRevision != revision;
            default ->
                    false;
        };
        boolean matchesDisk = resolvedChangesMatchDisk && !editedAfterComparison && !libraryTab.isModified();
        if (!applyChanges(resolvedChanges).isEmpty()) {
            undoManager.markChanged();
            dialogService.notify(Localization.lang("Some changes could not be applied because the library was changed in the meantime."));
            synchronized (lock) {
                comparison = new FileComparison.Due();
                scanIfFileChanged();
            }
            return false;
        }
        if (matchesDisk) {
            libraryTab.resetChangedProperties(scannedState);
        } else {
            undoManager.markChanged();
        }
        return true;
    }

    private List<DatabaseChange> applyChanges(List<DatabaseChange> changes) {
        return applyChanges(changes, _ -> {
        });
    }

    private List<DatabaseChange> applyChanges(List<DatabaseChange> changes, Consumer<CompoundEdit> recordCompletion) {
        List<SelectedGroup> selectedGroups = stateManager.getSelectedGroups(database).stream()
                                                         .map(node -> new SelectedGroup(node, node.getPath(), node.getIndexedPathFromRoot()))
                                                         .toList();
        Set<GroupTreeNode> groupNodes = Collections.newSetFromMap(new IdentityHashMap<>());
        database.getMetaData().getGroups().ifPresent(root -> root.iterateOverTree().forEach(groupNodes::add));
        libraryTab.suspendSelectionUpdates();
        ChangeTriage.keepSynchronizationSetting(changes, database.getMetaData());
        try {
            return DatabaseChange.applyAcceptedChangesAndGetUnapplied(changes, undoManager, recordCompletion);
        } finally {
            libraryTab.resumeSelectionUpdates();
            restoreGroupSelection(selectedGroups, groupNodes);
        }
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
        List<Notifications.FileNotification> notifications;
        synchronized (lock) {
            comparison = new FileComparison.Closed();
            notifications = List.copyOf(copyNotifications);
            copyNotifications.clear();
            activeCopyMerge = null;
            reviewAtSaveStart = null;
            clearScanFailure();
        }
        // A closed monitor does not apply decisions anymore, so it must not keep offering the review
        UiTaskExecutor.runNowOrInJavaFXThread(this::withdrawActiveNotification);
        UiTaskExecutor.runNowOrInJavaFXThread(() -> notifications.forEach(Notifications.FileNotification::remove));
        monitoredPath.ifPresent(path -> {
            fileMonitor.removeListener(path, this);
            if (observeSynchronizationPreferences) {
                fileMonitor.removeDirectoryListener(path.toAbsolutePath().getParent(), copyFileListener);
                preferences.getLibraryPreferences().synchronizeWithFileProperty().removeListener(synchronizingListener);
                preferences.getLibraryPreferences().mergeConflictedCopiesProperty().removeListener(mergingCopiesListener);
                database.getMetaData().unregisterListener(this);
            }
        });
    }
}
