package org.jabref.gui.dialogs;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.scene.control.ButtonType;

import org.jabref.gui.DialogService;
import org.jabref.gui.LibraryTab;
import org.jabref.gui.LibraryTabContainer;
import org.jabref.gui.StateManager;
import org.jabref.gui.autosaveandbackup.BackupManager;
import org.jabref.gui.backup.BackupResolverDialog;
import org.jabref.gui.collab.DatabaseChange;
import org.jabref.gui.collab.DatabaseChangeList;
import org.jabref.gui.collab.DatabaseChangeResolverFactory;
import org.jabref.gui.collab.DatabaseChangesResolverDialog;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.util.UiTaskExecutor;
import org.jabref.logic.bibtex.comparator.BibDatabaseDiff;
import org.jabref.logic.bibtex.comparator.GroupMembershipDiff;
import org.jabref.logic.importer.ImportFormatPreferences;
import org.jabref.logic.importer.OpenDatabase;
import org.jabref.logic.importer.ParserResult;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.io.BackupFileUtil;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntryTypesManager;
import org.jabref.model.util.DummyFileUpdateMonitor;
import org.jabref.model.util.FileUpdateMonitor;

import com.google.common.annotations.VisibleForTesting;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/// Stores all user dialogs related to [BackupManager].
public class BackupUIManager {
    private static final Logger LOGGER = LoggerFactory.getLogger(BackupUIManager.class);
    private static final Deque<BackupDialogOwner> OPEN_DIALOGS = new ArrayDeque<>();

    private record BackupDialogOwner(LibraryTabContainer tabContainer, Path path) {
    }

    private BackupUIManager() {
    }

    public static Optional<ParserResult> showRestoreBackupDialog(DialogService dialogService,
                                                                 LibraryTabContainer tabContainer,
                                                                 Path originalPath,
                                                                 GuiPreferences preferences,
                                                                 BibEntryTypesManager entryTypesManager,
                                                                 FileUpdateMonitor fileUpdateMonitor,
                                                                 StateManager stateManager,
                                                                 NativeDesktop nativeDesktop) {
        Optional<ButtonType> actionOpt = showBackupResolverDialog(
                dialogService,
                tabContainer,
                stateManager,
                nativeDesktop,
                originalPath,
                preferences.getFilePreferences().getBackupDirectory());
        return actionOpt.flatMap(action -> {
            if (action == BackupResolverDialog.RESTORE_FROM_BACKUP) {
                BackupManager.RestoreResult result = BackupManager.restoreBackup(originalPath, preferences.getFilePreferences().getBackupDirectory());
                switch (result) {
                    case BackupManager.RestoreResult.Empty(
                            Path backupPath
                    ) ->
                            dialogService.showErrorDialogAndWait(
                                    Localization.lang("Restore backup"),
                                    Localization.lang("The backup file '%0' is empty and was not restored.", backupPath));
                    case BackupManager.RestoreResult.Failed(
                            Path backupPath,
                            IOException exception
                    ) ->
                            dialogService.showErrorDialogAndWait(
                                    Localization.lang("Restore backup"),
                                    Localization.lang("Could not restore the backup file '%0'.", backupPath),
                                    exception);
                    case BackupManager.RestoreResult.NotFound(
                            Path missingOriginalPath
                    ) ->
                            dialogService.showErrorDialogAndWait(
                                    Localization.lang("Restore backup"),
                                    Localization.lang("No backup file was found for '%0'.", missingOriginalPath));
                    case BackupManager.RestoreResult.Restored _ -> {
                    }
                }
                return Optional.empty();
            } else if (action == BackupResolverDialog.REVIEW_BACKUP) {
                return showReviewBackupDialog(dialogService, tabContainer, originalPath, preferences, entryTypesManager, fileUpdateMonitor, stateManager, nativeDesktop);
            }
            return Optional.empty();
        });
    }

    private static Optional<ButtonType> showBackupResolverDialog(DialogService dialogService,
                                                                 LibraryTabContainer tabContainer,
                                                                 StateManager stateManager,
                                                                 NativeDesktop nativeDesktop,
                                                                 Path originalPath,
                                                                 Path backupDir) {
        return UiTaskExecutor.runInJavaFXThread(() -> showForLibrary(tabContainer, stateManager, originalPath,
                () -> dialogService.showCustomDialogAndWait(new BackupResolverDialog(originalPath, backupDir, nativeDesktop, dialogService))));
    }

    private static <T> T showForLibrary(LibraryTabContainer tabContainer, StateManager stateManager, Path path, Supplier<T> showDialog) {
        BackupDialogOwner owner = new BackupDialogOwner(tabContainer, path);
        OPEN_DIALOGS.push(owner);
        // Let the action that selected another tab finish before restoring the dialog's library.
        ChangeListener<Optional<LibraryTab>> selectionListener = (_, _, _) -> Platform.runLater(() -> {
            if (OPEN_DIALOGS.peek() == owner) {
                raiseTabOf(tabContainer, path);
            }
        });
        stateManager.activeTabProperty().addListener(selectionListener);
        try {
            raiseTabOf(tabContainer, path);
            return showDialog.get();
        } finally {
            stateManager.activeTabProperty().removeListener(selectionListener);
            OPEN_DIALOGS.pop();
            if (!OPEN_DIALOGS.isEmpty()) {
                BackupDialogOwner outerOwner = OPEN_DIALOGS.peek();
                raiseTabOf(outerOwner.tabContainer(), outerOwner.path());
            }
        }
    }

    /// Selects the tab of the library the dialog is about, so that the dialog does not appear over an unrelated
    /// library when several libraries load at once. Must run in the same FX runnable as showing the dialog:
    /// a separate `runLater` could be interleaved with another loading library's selection.
    private static void raiseTabOf(LibraryTabContainer tabContainer, Path originalPath) {
        Path absolutePath = originalPath.toAbsolutePath();
        Optional<LibraryTab> libraryTab = tabContainer.getLibraryTabs().stream()
                                                      .filter(tab -> tab.getBibDatabaseContext()
                                                                        .getDatabasePath()
                                                                        .map(Path::toAbsolutePath)
                                                                        .filter(absolutePath::equals)
                                                                        .isPresent())
                                                      .findFirst();
        libraryTab.ifPresent(tabContainer::showLibraryTab);
    }

    // [impl->req~ux.library-comparison.background~1]
    private static Optional<ParserResult> showReviewBackupDialog(
            DialogService dialogService,
            LibraryTabContainer tabContainer,
            Path originalPath,
            GuiPreferences preferences,
            BibEntryTypesManager entryTypesManager,
            FileUpdateMonitor fileUpdateMonitor,
            StateManager stateManager,
            NativeDesktop nativeDesktop) {
        try {
            ImportFormatPreferences importFormatPreferences = preferences.getImportFormatPreferences();

            // The database of the originalParserResult will be modified
            ParserResult originalParserResult = OpenDatabase.loadDatabase(originalPath, importFormatPreferences, fileUpdateMonitor);
            // This will be modified by using the `DatabaseChangesResolverDialog`.
            BibDatabaseContext originalDatabase = originalParserResult.getDatabaseContext();

            Path backupPath = BackupFileUtil.getPathOfLatestExistingBackupFile(originalPath, preferences.getFilePreferences().getBackupDirectory()).orElseThrow();
            BibDatabaseContext backupDatabase = OpenDatabase.loadDatabase(backupPath, importFormatPreferences, new DummyFileUpdateMonitor()).getDatabaseContext();

            DatabaseChangeResolverFactory changeResolverFactory = new DatabaseChangeResolverFactory(dialogService, originalDatabase, preferences, stateManager, nativeDesktop);

            BibDatabaseDiff differences = BibDatabaseDiff.compare(originalDatabase, backupDatabase, entryTypesManager);
            List<GroupMembershipDiff> memberships = GroupMembershipDiff.compare(originalDatabase, backupDatabase, differences.getEntryDifferences());
            List<DatabaseChange> changes = DatabaseChangeList.getChanges(originalDatabase, differences, changeResolverFactory);
            Optional<ParserResult> reviewed = UiTaskExecutor.runInJavaFXThread(() -> {
                DatabaseChangesResolverDialog reviewBackupDialog = new DatabaseChangesResolverDialog(
                        changes,
                        originalDatabase, Localization.lang("Review backup")
                );
                reviewBackupDialog.setGroupMembershipChanges(memberships);
                Optional<Boolean> allChangesResolved = showForLibrary(tabContainer, stateManager, originalPath,
                        () -> dialogService.showCustomDialogAndWait(reviewBackupDialog));
                if (allChangesResolved.orElse(false)) {
                    List<DatabaseChange> resolvedChanges = reviewBackupDialog.getResolvedChanges();
                    // The library is still being opened, so no tab exists for it yet - the active tab (if any) belongs to another
                    // library. Its change monitor is set up when the tab is created. The tab installs this very context once
                    // loading finished, so the merge lands in the journal that drives its modified marker and undo.
                    // [impl->req~jabgui.autosaveandbackup.accepted-backup-changes-undoable~1]
                    stateManager.getUndoManager(originalDatabase).addEdit(Localization.lang("Merged external changes"), edit ->
                            resolvedChanges.stream().filter(DatabaseChange::isAccepted).forEach(change -> change.applyChange(edit)));

                    // In case any change of the backup is accepted, the in-memory file differs from the file on disk (which is not the backup file)
                    // This does NOT return the original ParserResult, but a modified version with all changes accepted or rejected
                    markRecoveredIfContentRestored(originalParserResult);

                    // The tab gets a new database context along with its own journal, meaning the undo step won't mark it as changed
                    if (resolvedChanges.stream().anyMatch(DatabaseChange::isAccepted)) {
                        originalParserResult.setChangedOnMigration(true);
                    }
                    return Optional.of(originalParserResult);
                }

                return Optional.empty();
            });
            // Retry on the loading thread so parsing and comparison stay off the FX thread.
            return reviewed.or(() -> showRestoreBackupDialog(dialogService, tabContainer, originalPath, preferences, entryTypesManager, fileUpdateMonitor, stateManager, nativeDesktop));
        } catch (IOException e) {
            LOGGER.error("Error while loading backup or current database", e);
            return Optional.empty();
        }
    }

    /// An original that could not be parsed at all (e.g. it still contains merge conflict markers) leaves its
    /// [ParserResult] marked invalid, and the caller reports that as an open error and closes the tab. Reviewing a
    /// backup merges content into that same result, so the flag has to be cleared once something was actually
    /// recovered - otherwise the recovery is discarded right after the user performed it.
    ///
    /// Whether a change was accepted is not a sufficient signal: a backup that differs only in its groups produces
    /// both a metadata change and a group change, and accepting the metadata change alone restores nothing. So the
    /// restored content itself is what decides. If nothing was restored the result stays invalid and the unreadable
    /// original is still reported.
    @VisibleForTesting
    static void markRecoveredIfContentRestored(ParserResult parserResult) {
        BibDatabase database = parserResult.getDatabase();
        boolean restoredContent = database.hasEntries()
                || !database.hasNoStrings()
                || database.getPreamble().isPresent();
        if (restoredContent) {
            parserResult.setInvalid(false);
        }
    }
}
