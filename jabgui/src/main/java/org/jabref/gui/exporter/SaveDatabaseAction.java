package org.jabref.gui.exporter;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.charset.UnsupportedCharsetException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.stream.Collectors;

import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.DialogPane;
import javafx.scene.control.TableColumn;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;

import org.jabref.gui.DialogService;
import org.jabref.gui.LibraryTab;
import org.jabref.gui.StateManager;
import org.jabref.gui.autosaveandbackup.AutosaveManager;
import org.jabref.gui.autosaveandbackup.BackupManager;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.git.GitAutoSync;
import org.jabref.gui.git.GitPullScheduler;
import org.jabref.gui.maintable.BibEntryTableViewModel;
import org.jabref.gui.maintable.columns.MainTableColumn;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.undo.GuiUndoManager;
import org.jabref.gui.util.FileDialogConfiguration;
import org.jabref.gui.util.UiTaskExecutor;
import org.jabref.logic.exporter.AtomicFileWriter;
import org.jabref.logic.exporter.BibDatabaseWriter;
import org.jabref.logic.exporter.BibWriter;
import org.jabref.logic.exporter.FileChangedException;
import org.jabref.logic.exporter.SaveException;
import org.jabref.logic.exporter.SelfContainedSaveConfiguration;
import org.jabref.logic.git.util.GitHandlerRegistry;
import org.jabref.logic.journals.JournalAbbreviationRepository;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.os.OS;
import org.jabref.logic.shared.DatabaseLocation;
import org.jabref.logic.undo.UndoSuspension;
import org.jabref.logic.util.StandardFileType;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.logic.util.io.FileSnapshot;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.database.event.ChangePropagation;
import org.jabref.model.entry.BibEntryTypesManager;
import org.jabref.model.metadata.SaveOrder;
import org.jabref.model.metadata.SelfContainedSaveOrder;

import com.airhacks.afterburner.injection.Injector;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/// Action for the "Save" and "Save as" operations called from BasePanel. This class is also used for save operations
/// when closing a database or quitting the applications.
///
/// The save operation is loaded off of the GUI thread using [org.jabref.logic.util.BackgroundTask]. Callers can query whether the
/// operation was canceled, or whether it was successful.
public class SaveDatabaseAction {
    private static final Logger LOGGER = LoggerFactory.getLogger(SaveDatabaseAction.class);

    private final LibraryTab libraryTab;
    private final DialogService dialogService;
    private final GuiPreferences preferences;
    private final NativeDesktop nativeDesktop;
    private final BibEntryTypesManager entryTypesManager;
    private final StateManager stateManager;
    private final JournalAbbreviationRepository journalAbbreviationRepository;
    private final GitHandlerRegistry gitHandlerRegistry;
    private final TaskExecutor taskExecutor;

    public enum SaveDatabaseMode {
        SILENT, NORMAL
    }

    /// `ALREADY_SAVING` reports that another thread is writing the very same library: nothing was written by this call,
    /// and the file on disk is not yet the state the user sees.
    ///
    /// `DEFERRED` is only returned by a [SaveDatabaseMode#SILENT] save to the library's own file. Nothing was written,
    /// because the file changed and the change has not been compared or reviewed yet. This is not a failure: the caller
    /// should try again later.
    public enum SaveResult {
        SUCCESS, FAILURE, ALREADY_SAVING, DEFERRED
    }

    @NullMarked
    private record SavedLibrary(@Nullable FileSnapshot diskState, long journalRevision) {
    }

    public SaveDatabaseAction(LibraryTab libraryTab,
                              DialogService dialogService,
                              GuiPreferences preferences,
                              BibEntryTypesManager entryTypesManager,
                              StateManager stateManager,
                              JournalAbbreviationRepository journalAbbreviationRepository) {
        this(libraryTab,
                dialogService,
                preferences,
                entryTypesManager,
                stateManager,
                journalAbbreviationRepository,
                Injector.instantiateModelOrService(GitHandlerRegistry.class),
                Injector.instantiateModelOrService(TaskExecutor.class),
                Injector.instantiateModelOrService(NativeDesktop.class));
    }

    public SaveDatabaseAction(LibraryTab libraryTab,
                              DialogService dialogService,
                              GuiPreferences preferences,
                              BibEntryTypesManager entryTypesManager,
                              StateManager stateManager,
                              JournalAbbreviationRepository journalAbbreviationRepository,
                              GitHandlerRegistry gitHandlerRegistry,
                              TaskExecutor taskExecutor,
                              NativeDesktop nativeDesktop) {
        this.libraryTab = libraryTab;
        this.dialogService = dialogService;
        this.preferences = preferences;
        this.entryTypesManager = entryTypesManager;
        this.stateManager = stateManager;
        this.journalAbbreviationRepository = journalAbbreviationRepository;
        this.gitHandlerRegistry = gitHandlerRegistry;
        this.taskExecutor = taskExecutor;
        this.nativeDesktop = nativeDesktop;
    }

    public SaveResult save() {
        return save(SaveDatabaseMode.NORMAL);
    }

    public SaveResult save(SaveDatabaseMode mode) {
        return save(libraryTab.getBibDatabaseContext(), mode, true);
    }

    /// Saves the library without triggering the automatic Git commit configured in the library properties.
    public SaveResult saveWithoutGitAutoCommit(SaveDatabaseMode mode) {
        return save(libraryTab.getBibDatabaseContext(), mode, false);
    }

    /// Asks the user for the path and saves afterward
    public void saveAs() {
        if (isStillLoading()) {
            return;
        }
        askForSavePath().ifPresent(this::saveAs);
    }

    public boolean saveAs(Path file) {
        return this.saveAs(file, SaveDatabaseMode.NORMAL);
    }

    private SelfContainedSaveOrder getSaveOrder() {
        return libraryTab.getBibDatabaseContext()
                         .getMetaData().getSaveOrder()
                         .map(so -> {
                             if (so.getOrderType() == SaveOrder.OrderType.TABLE) {
                                 // We need to "flatten out" SaveOrder.OrderType.TABLE as BibWriter does not have access to preferences
                                 List<TableColumn<BibEntryTableViewModel, ?>> sortOrder = libraryTab.getMainTable().getSortOrder();
                                 return new SelfContainedSaveOrder(
                                         SaveOrder.OrderType.SPECIFIED,
                                         sortOrder.stream()
                                                  .filter(col -> col instanceof MainTableColumn<?>)
                                                  .map(column -> ((MainTableColumn<?>) column).getModel())
                                                  .flatMap(model -> model.getSortCriteria().stream())
                                                  .toList());
                             } else {
                                 return SelfContainedSaveOrder.of(so);
                             }
                         })
                         .orElse(SaveOrder.getDefaultSaveOrder());
    }

    public void saveSelectedAsPlain() {
        askForSavePath().ifPresent(path -> {
            try {
                GuiUndoManager undoManager = stateManager.getUndoManager(libraryTab.getBibDatabaseContext());
                saveDatabase(path, true, StandardCharsets.UTF_8, BibDatabaseWriter.SaveType.PLAIN_BIBTEX, getSaveOrder(), null, undoManager);
                preferences.getLastFilesOpenedPreferences().getFileHistory().newFile(path);
                dialogService.notify(Localization.lang("Saved selected to '%0'.", path.toString()));
            } catch (SaveException ex) {
                LOGGER.error("A problem occurred when trying to save the file", ex);
                dialogService.showErrorDialogAndWait(Localization.lang("Save library"), Localization.lang("Could not save file."), ex);
            }
        });
    }

    boolean saveAs(Path file, SaveDatabaseMode mode) {
        return saveAs(file, mode, true);
    }

    /// @param file the new file name to save the database to. This is stored in the database context of the panel upon successful save.
    /// @return true on successful save
    boolean saveAs(Path file, SaveDatabaseMode mode, boolean mayAutoCommit) {
        BibDatabaseContext context = libraryTab.getBibDatabaseContext();

        boolean managersShutDown = context.getDatabasePath().isPresent();
        if (managersShutDown) {
            // Close AutosaveManager, BackupManager, and IndexManager for original library
            AutosaveManager.shutdown(context);
            BackupManager.shutdown(context, this.preferences.getFilePreferences().getBackupDirectory(), preferences.getFilePreferences().shouldCreateBackup());
            GitPullScheduler.shutdown(context);
            libraryTab.closeSearchContext();
        }

        // Set new location
        if (context.getLocation() == DatabaseLocation.SHARED) {
            // Save all properties dependent on the ID. This makes it possible to restore them.
            // An ID the database already has is kept: generating a new one here would orphan the settings
            // stored under the old ID and leave them behind as a second saved connection.
            String sharedDatabaseId = context.getDatabase().getSharedDatabaseID()
                                             .orElseGet(() -> context.getDatabase().generateSharedDatabaseID());
            preferences.getSharedDatabasePreferences().forConnection(sharedDatabaseId)
                       .putAllDBMSConnectionProperties(context.getDBMSSynchronizer().getConnectionProperties());
        }

        SaveResult saveResult = save(file, mode, mayAutoCommit);
        if (saveResult == SaveResult.ALREADY_SAVING) {
            // Nothing was written to the new file, so the library has to keep pointing at the old one.
            dialogService.notify(Localization.lang("The library is currently being saved. Please try again."));
        }

        if (saveResult == SaveResult.SUCCESS) {
            // we managed to successfully save the file
            // thus, we can store the path into the context
            context.setDatabasePath(file);
            stateManager.setActiveDatabase(context);
            libraryTab.updateTabTitle(false);

            // Reset (here: uninstall and install again) AutosaveManager, BackupManager and IndexManager for the new file name
            libraryTab.resetChangeMonitor();
            libraryTab.installAutosaveManagerAndBackupManager();
            libraryTab.createSearchContext();

            preferences.getLastFilesOpenedPreferences().getFileHistory().newFile(file);
        } else if (managersShutDown) {
            // The library stays at its old path, so the managers shut down above have to come back for that file.
            libraryTab.installAutosaveManagerAndBackupManager();
            libraryTab.createSearchContext();
        }
        return saveResult == SaveResult.SUCCESS;
    }

    /// Asks the user for the path to save to. Stores the directory to the preferences, which is used next time when
    /// opening the dialog.
    ///
    /// @return the path set by the user
    private Optional<Path> askForSavePath() {
        FileDialogConfiguration fileDialogConfiguration = new FileDialogConfiguration.Builder()
                .addExtensionFilter(StandardFileType.BIBTEX_DB)
                .withDefaultExtension(StandardFileType.BIBTEX_DB)
                .withInitialDirectory(preferences.getFilePreferences().getWorkingDirectory())
                .build();
        Optional<Path> selectedPath = dialogService.showFileSaveDialog(fileDialogConfiguration);
        selectedPath.ifPresent(path -> preferences.getFilePreferences().setWorkingDirectory(path.getParent()));
        if (selectedPath.isPresent()) {
            Path savePath = selectedPath.get();
            // Workaround for linux systems not adding file extension
            if (!savePath.getFileName().toString().toLowerCase().endsWith(".bib")) {
                savePath = Path.of(savePath + ".bib");
                if (!Files.notExists(savePath) && !dialogService.showConfirmationDialogAndWait(
                        Localization.lang("Overwrite file"),
                        Localization.lang("'%0' exists. Overwrite file?", savePath.getFileName()))) {
                    return Optional.empty();
                }

                selectedPath = Optional.of(savePath);
            }
        }
        return selectedPath;
    }

    /// Until loading has finished, the tab holds an empty placeholder. Saving it would write an empty library.
    private boolean isStillLoading() {
        if (!libraryTab.isLoading()) {
            return false;
        }
        dialogService.notify(Localization.lang("The library is still being loaded. Please try again."));
        return true;
    }

    private SaveResult save(BibDatabaseContext bibDatabaseContext, SaveDatabaseMode mode, boolean mayAutoCommit) {
        if (isStillLoading()) {
            return SaveResult.FAILURE;
        }

        Optional<Path> databasePath = bibDatabaseContext.getDatabasePath();
        if (databasePath.isEmpty()) {
            Optional<Path> savePath = askForSavePath();
            return savePath.filter(path -> saveAs(path, mode, mayAutoCommit)).isPresent() ? SaveResult.SUCCESS : SaveResult.FAILURE;
        }

        Path targetPath = databasePath.get();
        // [impl->req~jabgui.save.skip-unchanged-library~1]
        boolean unchanged;
        synchronized (libraryTab) {
            if (libraryTab.isSaving()) {
                return SaveResult.ALREADY_SAVING;
            }
            if (mode == SaveDatabaseMode.SILENT && libraryTab.isClosingOrClosed()) {
                return SaveResult.FAILURE;
            }
            unchanged = !stateManager.getUndoManager(bibDatabaseContext).hasChanged();
        }
        if (unchanged && !writesUnmodifiedLibraryDifferently(bibDatabaseContext, targetPath)) {
            // A previous save may have written the file without committing it. Retry only for the disk version
            // the change monitor has accepted, including when a file watcher event has not arrived yet.
            if (mayAutoCommit && bibDatabaseContext.getMetaData().isGitAutoCommit()) {
                libraryTab.getAutosaveFileState()
                          .filter(FileSnapshot::exists)
                          .ifPresent(state -> commitToGit(targetPath, state));
            }
            if (mode == SaveDatabaseMode.NORMAL) {
                dialogService.notify(Localization.lang("No changes to save"));
            }
            return SaveResult.SUCCESS;
        }

        return save(targetPath, mode, mayAutoCommit);
    }

    /// Whether writing a library without unsaved changes would still change the file, or has to ask the user first.
    private boolean writesUnmodifiedLibraryDifferently(BibDatabaseContext bibDatabaseContext, Path targetPath) {
        // The file vanished from disk: saving recreates it.
        if (Files.notExists(targetPath)) {
            return true;
        }
        // The user has to decide between the external changes and this library; "nothing to save" would hide that.
        if (libraryTab.isReviewPending()) {
            return true;
        }
        // The file may have been written by another program, or before the preference was switched on.
        if (preferences.getLibraryPreferences().shouldAlwaysReformatOnSave()) {
            return true;
        }
        // The order follows the main table, and sorting it differently is not a change of the library.
        return bibDatabaseContext.getMetaData().getSaveOrder()
                                 .filter(saveOrder -> saveOrder.getOrderType() == SaveOrder.OrderType.TABLE)
                                 .isPresent();
    }

    /// Saving over external changes the user has not reviewed yet would lose them, so the user decides first.
    ///
    /// @return whether to go on with saving
    // [impl->req~ux.external-library-changes.save-with-pending-review~1]
    private boolean confirmSavingWithPendingReview() {
        ButtonType review = new ButtonType(Localization.lang("Review changes"), ButtonBar.ButtonData.YES);
        ButtonType overwrite = new ButtonType(Localization.lang("Overwrite"), ButtonBar.ButtonData.NO);
        if (libraryTab.hasUnreadableExternalChanges()) {
            return dialogService.showCustomButtonDialogAndWait(
                                        Alert.AlertType.WARNING,
                                        Localization.lang("Could not read file."),
                                        Localization.lang("Another program changed the library file. Saving now overwrites changes that you have not reviewed yet."),
                                        overwrite, ButtonType.CANCEL)
                                .filter(overwrite::equals)
                                .isPresent();
        }
        Optional<ButtonType> choice = dialogService.showCustomButtonDialogAndWait(
                Alert.AlertType.WARNING,
                Localization.lang("External changes detected"),
                Localization.lang("Another program changed the library file. Saving now overwrites changes that you have not reviewed yet."),
                review, overwrite, ButtonType.CANCEL);
        if (choice.filter(review::equals).isPresent()) {
            return libraryTab.reviewPendingChanges();
        }
        return choice.filter(overwrite::equals).isPresent();
    }

    // [impl->req~jabgui.autosaveandbackup.preserve-external-edits~1]
    private SaveResult save(Path targetPath, SaveDatabaseMode mode, boolean mayAutoCommit) {
        // Autosave is silent and waits for the review by itself; saving to another file does not touch the changes
        boolean overwritesMonitoredFile = libraryTab.getBibDatabaseContext().getDatabasePath().filter(targetPath::equals).isPresent();
        if (mode == SaveDatabaseMode.NORMAL && overwritesMonitoredFile && libraryTab.isReviewPending() && !confirmSavingWithPendingReview()) {
            return SaveResult.FAILURE;
        }

        if (mode == SaveDatabaseMode.NORMAL && libraryTab.getBibDatabaseContext().getEntries().size() > 2_000) {
            dialogService.notify("%s...".formatted(Localization.lang("Saving library")));
        }

        synchronized (libraryTab) {
            if (mode == SaveDatabaseMode.SILENT && libraryTab.isClosingOrClosed()) {
                // The user may discard the changes, or has already done so
                LOGGER.debug("Not autosaving {}, because its tab is being closed", targetPath);
                return SaveResult.FAILURE;
            }
            if (libraryTab.isSaving()) {
                // Another thread is already writing this library; that save is still in flight.
                return SaveResult.ALREADY_SAVING;
            }
            libraryTab.setSaving(true);
        }

        boolean fileChangedDuringSave = false;
        boolean savingOriginal = libraryTab.getBibDatabaseContext().getDatabasePath().filter(targetPath::equals).isPresent();
        boolean autosavingOriginal = mode == SaveDatabaseMode.SILENT && savingOriginal;
        GuiUndoManager undoManager = stateManager.getUndoManager(libraryTab.getBibDatabaseContext());
        try (UndoSuspension suspended = undoManager.suspendUndo(Localization.lang("Save"))) {
            Optional<FileSnapshot> reviewState = libraryTab.suspendChangeMonitor();
            FileSnapshot expectedState = savingOriginal ? reviewState.orElse(null) : null;
            if (autosavingOriginal) {
                expectedState = libraryTab.getAutosaveFileState().orElse(null);
                if (expectedState == null || !expectedState.matches(targetPath) || libraryTab.isReviewPending()) {
                    return SaveResult.DEFERRED;
                }
            }

            Charset encoding = libraryTab.getBibDatabaseContext()
                                         .getMetaData()
                                         .getEncoding()
                                         .orElse(StandardCharsets.UTF_8);

            // Make sure to remember which encoding we used
            libraryTab.getBibDatabaseContext().getMetaData().setEncoding(encoding, ChangePropagation.DO_NOT_POST_EVENT);

            if (savingOriginal) {
                libraryTab.rememberDeletedCopyItems();
            }
            SavedLibrary saved = saveDatabase(targetPath, false, encoding, BibDatabaseWriter.SaveType.WITH_JABREF_META_DATA, getSaveOrder(), expectedState, undoManager);

            undoManager.markSaved(suspended, saved.journalRevision());
            libraryTab.markConsistentWithDisk(saved.diskState());
            libraryTab.offerDeletionOfSavedConflictedCopies(targetPath);
            if (mayAutoCommit) {
                commitToGit(targetPath, saved.diskState());
            }
            dialogService.notify(Localization.lang("Library saved"));
            return SaveResult.SUCCESS;
        } catch (SaveException ex) {
            if (ex.getCause() instanceof FileChangedException) {
                LOGGER.info("Library {} was modified by another program while saving; save aborted", targetPath, ex);
                fileChangedDuringSave = true;
                if (autosavingOriginal) {
                    return SaveResult.DEFERRED;
                }
            } else {
                LOGGER.error("A problem occurred when trying to save the file {}", targetPath, ex);
                dialogService.showErrorDialogAndWait(Localization.lang("Save library"), Localization.lang("Could not save file."), ex);
            }
            return SaveResult.FAILURE;
        } finally {
            libraryTab.resumeChangeMonitor();
            // release panel from save status
            libraryTab.setSaving(false);
            if (fileChangedDuringSave) {
                // resumeChangeMonitor() above already scans for the concurrent write and offers the review flow
                dialogService.notify(Localization.lang("Library was not saved: the file was modified by another program."));
            }
        }
    }

    private void commitToGit(Path targetPath, @Nullable FileSnapshot committedState) {
        BibDatabaseContext databaseContext = libraryTab.getBibDatabaseContext();
        if (!databaseContext.getMetaData().isGitAutoCommit()) {
            return;
        }
        GitAutoSync gitAutoSync = new GitAutoSync(dialogService,
                gitHandlerRegistry,
                taskExecutor,
                preferences,
                stateManager,
                nativeDesktop);
        if (databaseContext.getMetaData().isGitAutoPush()) {
            gitAutoSync.commitAndPush(targetPath, databaseContext, committedState);
        } else {
            gitAutoSync.commit(targetPath, databaseContext, committedState);
        }
    }

    private SavedLibrary saveDatabase(Path file, boolean selectedOnly, Charset encoding, BibDatabaseWriter.SaveType saveType, SelfContainedSaveOrder saveOrder, @Nullable FileSnapshot expectedState, GuiUndoManager undoManager) throws SaveException {
        // if this code is adapted, please also adapt org.jabref.logic.autosaveandbackup.BackupManager.performBackup
        SelfContainedSaveConfiguration saveConfiguration
                = new SelfContainedSaveConfiguration(saveOrder, false, saveType, preferences.getLibraryPreferences().shouldAlwaysReformatOnSave());
        BibDatabaseContext bibDatabaseContext = libraryTab.getBibDatabaseContext();
        synchronized (bibDatabaseContext) {
            Set<Character> encodingProblems = Set.of();
            long writtenRevision;
            AtomicFileWriter fileWriter = createFileWriter(file, encoding, saveConfiguration.shouldMakeBackup(), expectedState);
            try (fileWriter) {
                BibWriter bibWriter = new BibWriter(fileWriter, bibDatabaseContext.getDatabase().getNewLineSeparator());
                BibDatabaseWriter databaseWriter = new BibDatabaseWriter(
                        bibWriter,
                        saveConfiguration,
                        preferences.getFieldPreferences(),
                        preferences.getCitationKeyPatternPreferences(),
                        entryTypesManager)
                        .withJournalAbbreviationRepository(
                                journalAbbreviationRepository,
                                preferences.getAbbreviationPreferences().shouldUseFJournalField())
                        .withMutationScheduler(SaveDatabaseAction::runSaveMutation);

                writtenRevision = undoManager.getHistoryRevision();
                try {
                    if (selectedOnly) {
                        databaseWriter.writePartOfDatabase(bibDatabaseContext, libraryTab.getSelectedEntries());
                    } else {
                        databaseWriter.writeDatabase(bibDatabaseContext);
                    }
                } catch (CompletionException exception) {
                    fileWriter.abort();
                    throw exception;
                }

                // Save actions are included in the written content and are recorded as one undo step.
                if (libraryTab.registerUndoableChanges(databaseWriter.getSaveActionsFieldChanges())) {
                    writtenRevision++;
                }

                encodingProblems = fileWriter.getEncodingProblems();
            } catch (UnsupportedCharsetException ex) {
                throw new SaveException(Localization.lang("Character encoding '%0' is not supported.", encoding.displayName()), ex);
            } catch (CompletionException ex) {
                throw new SaveException("Problems applying save actions", ex.getCause());
            } catch (IOException ex) {
                throw new SaveException("Problems saving: " + ex, ex);
            }
            FileSnapshot committedState = fileWriter.getCommittedTargetFileState();
            // Deliberately outside the try-with-resources: the retry must run after the writer above committed its
            // content, otherwise the writer's close() would overwrite the re-encoded file with the problematic one
            if (!encodingProblems.isEmpty()) {
                SavedLibrary retriedSave = saveWithDifferentEncoding(file, selectedOnly, encoding, encodingProblems, saveType, saveOrder, committedState, undoManager);
                if (retriedSave != null) {
                    return retriedSave;
                }
            }
            return new SavedLibrary(committedState, writtenRevision);
        }
    }

    private static void runSaveMutation(Runnable mutation) {
        try {
            UiTaskExecutor.runAndWaitInJavaFXThreadWithFailurePropagation(mutation);
        } catch (ExecutionException exception) {
            throw new CompletionException(exception.getCause());
        }
    }

    private static AtomicFileWriter createFileWriter(Path file, Charset encoding, boolean keepBackup, @Nullable FileSnapshot expectedState) throws SaveException {
        try {
            return new AtomicFileWriter(file, encoding, keepBackup, expectedState);
        } catch (IOException ex) {
            throw new SaveException("Problems saving: " + ex, ex);
        }
    }

    /// @return the state committed by the retry, or `null` when no retry happened and the first write stands
    @Nullable
    private SavedLibrary saveWithDifferentEncoding(Path file, boolean selectedOnly, Charset encoding, Set<Character> encodingProblems, BibDatabaseWriter.SaveType saveType, SelfContainedSaveOrder saveOrder, @Nullable FileSnapshot committedState, GuiUndoManager undoManager) throws SaveException {
        DialogPane pane = new DialogPane();
        VBox vbox = new VBox();
        vbox.getChildren().addAll(
                new Text(Localization.lang("The chosen encoding '%0' could not encode the following characters:", encoding.displayName())),
                new Text(encodingProblems.stream().map(Object::toString).collect(Collectors.joining("."))),
                new Text(Localization.lang("What do you want to do?"))
        );
        pane.setContent(vbox);

        ButtonType tryDifferentEncoding = new ButtonType(Localization.lang("Try different encoding"), ButtonBar.ButtonData.OTHER);
        ButtonType ignore = new ButtonType(Localization.lang("Ignore"), ButtonBar.ButtonData.APPLY);
        boolean saveWithDifferentEncoding = dialogService
                .showCustomDialogAndWait(Localization.lang("Save library"), pane, ignore, tryDifferentEncoding)
                .filter(buttonType -> buttonType.equals(tryDifferentEncoding))
                .isPresent();
        if (saveWithDifferentEncoding) {
            Optional<Charset> newEncoding = dialogService.showChoiceDialogAndWait(
                    Localization.lang("Save library"),
                    Localization.lang("Select new encoding"),
                    Localization.lang("Save library"),
                    encoding,
                    OS.ENCODINGS);
            if (newEncoding.isPresent()) {
                // Make sure to remember which encoding we used.
                libraryTab.getBibDatabaseContext().getMetaData().setEncoding(newEncoding.get(), ChangePropagation.DO_NOT_POST_EVENT);

                // The committed state of the first write is the retry's expected baseline, so its writer detects a
                // save that another program completed while the dialogs above were open
                return saveDatabase(file, selectedOnly, newEncoding.get(), saveType, saveOrder, committedState, undoManager);
            }
        }
        // No retry happened ("Ignore", or the encoding choice was cancelled), so the first write is the result of the
        // save — unless another program overwrote it while the dialogs were open, in which case reporting success
        // would mark the library as saved although the file on disk no longer contains it
        if (committedState != null && !committedState.matches(file)) {
            throw new SaveException(new FileChangedException(file));
        }
        return null;
    }
}
