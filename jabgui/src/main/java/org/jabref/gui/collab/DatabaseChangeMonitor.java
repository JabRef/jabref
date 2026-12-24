package org.jabref.gui.collab;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.jabref.gui.DialogService;
import org.jabref.gui.LibraryTab;
import org.jabref.gui.Notifications;
import org.jabref.gui.StateManager;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.preferences.GuiPreferences;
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

    /// The latest snapshot seen by the watcher, including snapshots still being compared. Guarded by [#lock].
    @Nullable private FileSnapshot knownDiskState;

    /// The file version loaded, saved, or accounted for by a scan and any resulting review. Guarded by [#lock].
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
            autosaveFileState = knownDiskState;
            try {
                fileMonitor.addListenerForFile(path, this);
            } catch (IOException e) {
                LOGGER.error("Error while trying to monitor {}", path, e);
            }
        });
    }

    void notifyExternalChanges(List<DatabaseChange> changes, @Nullable FileSnapshot scannedState) {
        Optional.ofNullable(activeNotification).ifPresent(ExternalLibraryChangeNotification::remove);

        ExternalLibraryChangeNotification notification = new ExternalLibraryChangeNotification(changes, scannedState);
        dialogService.notify(notification);
        activeNotification = notification;
    }

    private void clearActiveNotification(ExternalLibraryChangeNotification notification) {
        if (activeNotification == notification) {
            activeNotification = null;
        }
    }

    private class ExternalLibraryChangeNotification extends Notifications.FileNotification {
        public ExternalLibraryChangeNotification(List<DatabaseChange> changes, @Nullable FileSnapshot scannedState) {
            super(Localization.lang("External changes detected"),
                    Localization.lang("The library has been modified by another program.") + "\n" +
                            database.getDatabasePath()
                                    .map(Path::toString)
                                    .orElse(""));
            setOnClick(_ -> OnClickBehaviour.NONE);

            NotificationAction<Path> dismissAction = new NotificationAction<>(Localization.lang("Dismiss changes"), _ -> {
                acknowledgeFileState(scannedState);
                clearActiveNotification(this);
                return OnClickBehaviour.REMOVE;
            });

            NotificationAction<Path> reviewAction = new NotificationAction<>(Localization.lang("Review changes"), _ -> {
                DatabaseChangesResolverDialog databaseChangesResolverDialog = new DatabaseChangesResolverDialog(
                        changes,
                        database,
                        Localization.lang("External Changes Resolver"));
                Optional<Boolean> areAllChangesResolved = dialogService.showCustomDialogAndWait(databaseChangesResolverDialog);
                if (areAllChangesResolved.orElse(false)) {
                    applyResolvedChanges(
                            databaseChangesResolverDialog.getResolvedChanges(),
                            databaseChangesResolverDialog.resolvedChangesMatchDisk(),
                            scannedState);

                    clearActiveNotification(this);
                    return OnClickBehaviour.REMOVE;
                }

                return OnClickBehaviour.NONE;
            });

            getActions().addAll(dismissAction, reviewAction);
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

    /// Records a committed save or a completed comparison using the snapshot associated with that operation.
    /// An unknown snapshot forces the next file event or save attempt to check the file again.
    public void markConsistentWithDisk(@Nullable FileSnapshot diskState) {
        synchronized (lock) {
            knownDiskState = diskState;
            autosaveFileState = diskState;
        }
    }

    public Optional<FileSnapshot> getAutosaveFileState() {
        synchronized (lock) {
            return Optional.ofNullable(autosaveFileState);
        }
    }

    private void acknowledgeFileState(@Nullable FileSnapshot scannedState) {
        synchronized (lock) {
            if (!changeDetectionSuspended && Objects.equals(knownDiskState, scannedState)) {
                autosaveFileState = scannedState;
            }
        }
    }

    /// A full scan parses the whole library file, so it is skipped when size and modification time show that the file
    /// has not actually changed since the last known-consistent state — e.g. for events caused by JabRef's own save.
    private void scanIfFileChanged() {
        monitoredPath.ifPresent(path -> {
            FileSnapshot currentState = FileSnapshot.read(path);
            if (currentState != null && !currentState.equals(knownDiskState)) {
                knownDiskState = currentState;
                scanForChanges(path, currentState);
            }
        });
    }

    private void scanForChanges(Path path, @Nullable FileSnapshot scannedState) {
        ChangeScanner scanner = new ChangeScanner(database, dialogService, preferences, entryTypesManager, stateManager, nativeDesktop);
        BackgroundTask.wrap(() -> scanner.scanFile(path))
                      .onSuccess(result -> result.ifPresentOrElse(
                              changes -> processScan(path, scannedState, changes),
                              () -> forgetScan(scannedState)))
                      .onFailure(e -> {
                          LOGGER.error("Error while watching for changes", e);
                          forgetScan(scannedState);
                      })
                      .executeWith(taskExecutor);
    }

    private void processScan(Path path, @Nullable FileSnapshot scannedState, List<DatabaseChange> changes) {
        synchronized (lock) {
            if (scannedState == null || !scannedState.equals(knownDiskState)) {
                return;
            }
            if (changeDetectionSuspended || !scannedState.matches(path)) {
                knownDiskState = null;
                return;
            }
            if (changes.isEmpty()) {
                Optional.ofNullable(activeNotification).ifPresent(ExternalLibraryChangeNotification::remove);
                activeNotification = null;
                autosaveFileState = scannedState;
            } else {
                notifyExternalChanges(changes, scannedState);
                listeners.forEach(listener -> listener.databaseChanged(changes));
            }
        }
    }

    private void forgetScan(@Nullable FileSnapshot scannedState) {
        synchronized (lock) {
            if (Objects.equals(knownDiskState, scannedState)) {
                knownDiskState = null;
            }
        }
    }

    // [impl->req~ux.external-library-changes.refused-changes~1]

    /// Applies the accepted external changes and updates the library's dirty state.
    /// If a change is refused, the library stays dirty and the remaining differences are offered for review again.
    ///
    /// @param resolvedChanges          the externally resolved changes to apply to the in-memory database
    /// @param resolvedChangesMatchDisk `true` if the accepted result now matches the file on disk, so the library can be marked clean; `false` if the resolved result differs from disk and still needs saving
    void applyResolvedChanges(List<DatabaseChange> resolvedChanges, boolean resolvedChangesMatchDisk, @Nullable FileSnapshot scannedState) {
        if (!DatabaseChange.applyAcceptedChanges(resolvedChanges, undoManager)) {
            // The file still differs from the library in the refused changes. Comparing again offers exactly what is
            // left, based on the current state of the library.
            undoManager.markChanged();
            dialogService.notify(Localization.lang("Some changes could not be applied because the library was changed in the meantime."));
            synchronized (lock) {
                knownDiskState = null;
                if (!changeDetectionSuspended) {
                    scanIfFileChanged();
                }
            }
            return;
        }

        if (resolvedChangesMatchDisk) {
            libraryTab.resetChangedProperties(scannedState);
        } else {
            // Nothing on the stack describes a denied change - denying one records nothing - but the
            // file no longer matches what the user chose to keep, so the library still needs saving.
            undoManager.markChanged();
        }
        acknowledgeFileState(scannedState);
    }

    public void addListener(DatabaseChangeListener listener) {
        listeners.add(listener);
    }

    public void unregister() {
        monitoredPath.ifPresent(path -> fileMonitor.removeListener(path, this));
    }
}
