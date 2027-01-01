package org.jabref.gui.exporter;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

import javafx.beans.property.SimpleBooleanProperty;
import javafx.collections.FXCollections;
import javafx.scene.control.ButtonType;
import javafx.scene.control.DialogPane;

import org.jabref.gui.DialogService;
import org.jabref.gui.LibraryTab;
import org.jabref.gui.StateManager;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.maintable.MainTable;
import org.jabref.gui.maintable.MainTableColumnModel;
import org.jabref.gui.maintable.columns.MainTableColumn;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.testutils.JavaFxExtension;
import org.jabref.gui.undo.GuiUndoManager;
import org.jabref.gui.util.FileDialogConfiguration;
import org.jabref.logic.FilePreferences;
import org.jabref.logic.LibraryPreferences;
import org.jabref.logic.bibtex.FieldPreferences;
import org.jabref.logic.citationkeypattern.CitationKeyPatternPreferences;
import org.jabref.logic.citationkeypattern.GlobalCitationKeyPatterns;
import org.jabref.logic.cleanup.FieldFormatterCleanup;
import org.jabref.logic.cleanup.FieldFormatterCleanupActions;
import org.jabref.logic.exporter.BibDatabaseWriter;
import org.jabref.logic.exporter.ExportPreferences;
import org.jabref.logic.exporter.SaveConfiguration;
import org.jabref.logic.formatter.casechanger.LowerCaseFormatter;
import org.jabref.logic.git.GitHandler;
import org.jabref.logic.git.preferences.GitPreferences;
import org.jabref.logic.git.util.GitHandlerRegistry;
import org.jabref.logic.importer.ImportFormatPreferences;
import org.jabref.logic.importer.ParseException;
import org.jabref.logic.importer.fileformat.BibtexParser;
import org.jabref.logic.journals.AbbreviationPreferences;
import org.jabref.logic.journals.JournalAbbreviationRepository;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.preferences.LastFilesOpenedPreferences;
import org.jabref.logic.shared.DatabaseLocation;
import org.jabref.logic.util.CurrentThreadTaskExecutor;
import org.jabref.logic.util.io.FileHistory;
import org.jabref.logic.util.io.FileSnapshot;
import org.jabref.model.FieldChange;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryTypesManager;
import org.jabref.model.entry.event.EntriesEventSource;
import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.metadata.MetaData;
import org.jabref.model.metadata.SaveOrder;

import org.eclipse.jgit.api.Git;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Answers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class SaveDatabaseActionTest {

    private static final String TEST_BIBTEX_LIBRARY_LOCATION = "C:\\Users\\John_Doe\\Jabref\\literature.bib";
    @TempDir
    private Path tempDir;
    private Path file = Path.of(TEST_BIBTEX_LIBRARY_LOCATION);
    private final DialogService dialogService = mock(DialogService.class);
    private final FilePreferences filePreferences = mock(FilePreferences.class);
    private final GuiPreferences preferences = mock(GuiPreferences.class);
    private final StateManager stateManager = mock(StateManager.class);
    private final GuiUndoManager undoManager = mock(GuiUndoManager.class);
    private final GitHandlerRegistry gitHandlerRegistry = mock(GitHandlerRegistry.class);
    private LibraryTab libraryTab = mock(LibraryTab.class);
    private BibDatabaseContext dbContext = spy(BibDatabaseContext.class);
    private SaveDatabaseAction saveDatabaseAction;
    private MetaData metaData;

    @BeforeEach
    void setUp() {
        when(libraryTab.getBibDatabaseContext()).thenReturn(dbContext);
        when(stateManager.getUndoManager(dbContext)).thenReturn(undoManager);
        when(filePreferences.getWorkingDirectory()).thenReturn(Path.of(TEST_BIBTEX_LIBRARY_LOCATION));
        when(preferences.getFilePreferences()).thenReturn(filePreferences);
        when(preferences.getExportPreferences()).thenReturn(mock(ExportPreferences.class));
        when(preferences.getLibraryPreferences()).thenReturn(mock(LibraryPreferences.class));
        saveDatabaseAction = spy(newSaveDatabaseAction(libraryTab, mock(BibEntryTypesManager.class)));
    }

    @Test
    void saveAsShouldSetWorkingDirectory() {
        when(dialogService.showFileSaveDialog(any(FileDialogConfiguration.class))).thenReturn(Optional.of(file));
        doReturn(true).when(saveDatabaseAction).saveAs(any());

        saveDatabaseAction.saveAs();

        verify(filePreferences, times(1)).setWorkingDirectory(file.getParent());
    }

    @Test
    void saveAsShouldNotSetWorkingDirectoryIfNotSelected() {
        when(dialogService.showFileSaveDialog(any(FileDialogConfiguration.class))).thenReturn(Optional.empty());
        doReturn(false).when(saveDatabaseAction).saveAs(any());

        saveDatabaseAction.saveAs();

        verify(filePreferences, times(0)).setWorkingDirectory(any());
    }

    @Test
    void saveShouldShowSaveAsIfDatabaseNotSelected() {
        when(dbContext.getDatabasePath()).thenReturn(Optional.empty());
        when(dbContext.getLocation()).thenReturn(DatabaseLocation.LOCAL);
        when(dialogService.showFileSaveDialog(any())).thenReturn(Optional.of(file));
        LibraryPreferences libraryPreferences = mock(LibraryPreferences.class);
        when(preferences.getLibraryPreferences()).thenReturn(libraryPreferences);
        when(libraryPreferences.autoSaveProperty()).thenReturn(new SimpleBooleanProperty(false));
        when(dialogService.showFileSaveDialog(any())).thenReturn(Optional.of(file));
        doReturn(true).when(saveDatabaseAction).saveAs(any(), any(), anyBoolean());

        saveDatabaseAction.save();

        verify(saveDatabaseAction, times(1)).saveAs(file, SaveDatabaseAction.SaveDatabaseMode.NORMAL, true);
    }

    @Test
    void savingALoadingLibraryWritesNothing() {
        when(dbContext.getDatabasePath()).thenReturn(Optional.empty());
        when(libraryTab.isLoading()).thenReturn(true);

        assertEquals(SaveDatabaseAction.SaveResult.FAILURE, saveDatabaseAction.save());
        saveDatabaseAction.saveAs();

        verify(dialogService, never()).showFileSaveDialog(any());
        verify(saveDatabaseAction, never()).saveAs(any(), any(), anyBoolean());
    }

    @Test
    void saveReportsRunningSaveInsteadOfSuccess() {
        when(dbContext.getDatabasePath()).thenReturn(Optional.of(file));
        when(undoManager.hasChanged()).thenReturn(true);
        when(libraryTab.isSaving()).thenReturn(true);

        assertEquals(SaveDatabaseAction.SaveResult.ALREADY_SAVING, saveDatabaseAction.save(SaveDatabaseAction.SaveDatabaseMode.SILENT));
    }

    @Test
    void saveOfUnchangedLibraryDoesNotWriteTheFile() throws IOException {
        // [utest->req~jabgui.save.skip-unchanged-library~1]
        Path unchangedFile = tempDir.resolve("unchanged.bib");
        Files.writeString(unchangedFile, "untouched");
        when(dbContext.getDatabasePath()).thenReturn(Optional.of(unchangedFile));
        when(undoManager.hasChanged()).thenReturn(false);

        assertEquals(SaveDatabaseAction.SaveResult.SUCCESS, saveDatabaseAction.save());

        assertEquals("untouched", Files.readString(unchangedFile));
        verify(dialogService).notify(Localization.lang("No changes to save"));
        verify(dialogService, never()).notify(Localization.lang("Library saved"));
        verify(libraryTab, never()).suspendChangeMonitor();
        verify(libraryTab, never()).getAutosaveFileState();
    }

    @Test
    void saveOfUnchangedLibraryReportsRunningSaveInsteadOfSuccess() throws IOException {
        // [utest->req~jabgui.save.skip-unchanged-library~1]
        Path unchangedFile = tempDir.resolve("unchanged.bib");
        Files.writeString(unchangedFile, "untouched");
        when(dbContext.getDatabasePath()).thenReturn(Optional.of(unchangedFile));
        when(undoManager.hasChanged()).thenReturn(false);
        when(libraryTab.isSaving()).thenReturn(true);

        assertEquals(SaveDatabaseAction.SaveResult.ALREADY_SAVING, saveDatabaseAction.save());

        assertEquals("untouched", Files.readString(unchangedFile));
        verify(dialogService, never()).notify(any(String.class));
    }

    @Test
    void silentSaveOfUnchangedLibraryDoesNotNotify() throws IOException {
        // [utest->req~jabgui.save.skip-unchanged-library~1]
        Path unchangedFile = tempDir.resolve("unchanged.bib");
        Files.writeString(unchangedFile, "untouched");
        when(dbContext.getDatabasePath()).thenReturn(Optional.of(unchangedFile));
        when(undoManager.hasChanged()).thenReturn(false);

        assertEquals(SaveDatabaseAction.SaveResult.SUCCESS, saveDatabaseAction.save(SaveDatabaseAction.SaveDatabaseMode.SILENT));

        assertEquals("untouched", Files.readString(unchangedFile));
        verify(dialogService, never()).notify(any(String.class));
    }

    // [utest->req~ux.external-library-changes.save-with-pending-review~1]
    @Test
    void cleanLibraryWithPendingReviewCannotAutoCommitIfUserCancels() throws IOException {
        saveDatabaseAction = createSaveDatabaseActionWithPendingReview();
        when(undoManager.hasChanged()).thenReturn(false);
        when(metaData.isGitAutoCommit()).thenReturn(true);
        when(metaData.isGitAutoPush()).thenReturn(true);
        choosePendingReviewButton(2);

        assertEquals(SaveDatabaseAction.SaveResult.FAILURE, saveDatabaseAction.save());
        assertEquals("external content", Files.readString(file));
        verifyNoInteractions(gitHandlerRegistry);
    }

    // [utest->req~jabgui.save.skip-unchanged-library~1]
    @Test
    void cleanSaveDoesNotAutoCommitAnExternalEditBeforeItsReviewIsDetected() throws IOException {
        saveDatabaseAction = createSaveDatabaseActionForBibDatabase(new BibDatabase());
        when(libraryTab.getAutosaveFileState()).thenReturn(Optional.ofNullable(FileSnapshot.read(file)));
        when(undoManager.hasChanged()).thenReturn(false);
        when(metaData.isGitAutoCommit()).thenReturn(true);
        GitHandler gitHandler = mock(GitHandler.class);
        when(gitHandlerRegistry.fromAnyPath(file)).thenReturn(Optional.of(gitHandler));
        Files.writeString(file, "external content");

        assertEquals(SaveDatabaseAction.SaveResult.SUCCESS, saveDatabaseAction.save());
        assertEquals("external content", Files.readString(file));
        verifyNoInteractions(gitHandler);
    }

    @Test
    void gitRetryChecksTheFileWhenTheCommitRuns() throws IOException {
        saveDatabaseAction = createSaveDatabaseActionForBibDatabase(new BibDatabase());
        when(libraryTab.getAutosaveFileState()).thenReturn(Optional.ofNullable(FileSnapshot.read(file)));
        when(undoManager.hasChanged()).thenReturn(false);
        when(metaData.isGitAutoCommit()).thenReturn(true);
        GitHandler gitHandler = mock(GitHandler.class);
        when(gitHandlerRegistry.fromAnyPath(file)).thenAnswer(_ -> {
            Files.writeString(file, "external content");
            return Optional.of(gitHandler);
        });

        assertEquals(SaveDatabaseAction.SaveResult.SUCCESS, saveDatabaseAction.save());
        verify(gitHandlerRegistry).fromAnyPath(file);
        verifyNoInteractions(gitHandler);
    }

    @Test
    void cleanSaveCanCommitTheAcceptedFileWithoutRewritingIt() throws Exception {
        saveDatabaseAction = createSaveDatabaseActionForBibDatabase(new BibDatabase());
        String content = "@article{Key, title = {Saved by autosave}}";
        Files.writeString(file, content);
        when(libraryTab.getAutosaveFileState()).thenReturn(Optional.ofNullable(FileSnapshot.read(file)));
        when(undoManager.hasChanged()).thenReturn(false);
        when(metaData.isGitAutoCommit()).thenReturn(true);
        when(gitHandlerRegistry.fromAnyPath(file)).thenReturn(Optional.of(new GitHandler(tempDir, mock(GitPreferences.class))));

        try (Git git = Git.init().setInitialBranch("main").setDirectory(tempDir.toFile()).call()) {
            assertEquals(SaveDatabaseAction.SaveResult.SUCCESS, saveDatabaseAction.save());
            assertEquals("Update references", git.log().call().iterator().next().getFullMessage());
        }
        assertEquals(content, Files.readString(file));
        verify(libraryTab, never()).suspendChangeMonitor();
    }

    // [utest->req~jabgui.save.skip-unchanged-library~1]
    @Test
    @ExtendWith(JavaFxExtension.class)
    void cleanLibraryIsRewrittenWhenTableSortOrderChanges() throws IOException {
        ImportFormatPreferences importFormatPreferences = mock(ImportFormatPreferences.class, Answers.RETURNS_DEEP_STUBS);
        String content = """
                @article{First,
                  author = {Alpha},
                }

                @article{Second,
                  author = {Zulu},
                }
                """;
        BibDatabase database = new BibtexParser(importFormatPreferences).parse(Reader.of(content)).getDatabase();
        saveDatabaseAction = createSaveDatabaseActionForBibDatabase(database);
        Files.writeString(file, content);
        when(undoManager.hasChanged()).thenReturn(false);
        when(metaData.getSaveOrder()).thenReturn(Optional.of(new SaveOrder(SaveOrder.OrderType.TABLE, List.of())));
        MainTable table = mock(MainTable.class);
        MainTableColumn<?> authorColumn = mock();
        MainTableColumnModel authorColumnModel = mock(MainTableColumnModel.class);
        when(libraryTab.getMainTable()).thenReturn(table);
        when(table.getSortOrder()).thenReturn(FXCollections.observableArrayList(authorColumn));
        when(authorColumn.getModel()).thenReturn(authorColumnModel);

        SaveOrder.SortCriterion descending = new SaveOrder.SortCriterion(StandardField.AUTHOR, true);
        when(authorColumnModel.getSortCriteria()).thenReturn(List.of(descending));
        assertEquals(SaveDatabaseAction.SaveResult.SUCCESS, saveDatabaseAction.save());
        BibDatabase saved = new BibtexParser(importFormatPreferences).parse(Reader.of(Files.readString(file))).getDatabase();
        assertEquals(List.of(Optional.of("Second"), Optional.of("First")),
                saved.getEntries().stream().map(BibEntry::getCitationKey).toList());
    }

    @Test
    void saveOfUnchangedLibraryWritesFileThatVanishedFromDisk() throws IOException, ParseException {
        // [utest->req~jabgui.save.skip-unchanged-library~1]
        BibEntry entry = new BibEntry().withField(StandardField.AUTHOR, "first").withChanged(true);
        BibDatabase database = new BibDatabase(List.of(entry));
        saveDatabaseAction = createSaveDatabaseActionForBibDatabase(database);
        Files.delete(file);
        when(undoManager.hasChanged()).thenReturn(false);

        assertEquals(SaveDatabaseAction.SaveResult.SUCCESS, saveDatabaseAction.save());

        ImportFormatPreferences importFormatPreferences = mock(ImportFormatPreferences.class, Answers.RETURNS_DEEP_STUBS);
        Optional<BibEntry> savedEntry = BibtexParser.singleFromString(Files.readString(file), importFormatPreferences);
        assertEquals(Optional.of("first"), savedEntry.orElseThrow().getField(StandardField.AUTHOR));
    }

    @Test
    void saveAsOfUnchangedLibraryWritesTheNewFile() throws IOException, ParseException {
        // [utest->req~jabgui.save.skip-unchanged-library~1]
        BibEntry entry = new BibEntry().withField(StandardField.AUTHOR, "first").withChanged(true);
        BibDatabase database = new BibDatabase(List.of(entry));
        saveDatabaseAction = createSaveDatabaseActionForBibDatabase(database);
        when(undoManager.hasChanged()).thenReturn(false);
        LastFilesOpenedPreferences lastFilesOpenedPreferences = mock(LastFilesOpenedPreferences.class);
        when(lastFilesOpenedPreferences.getFileHistory()).thenReturn(mock(FileHistory.class));
        when(preferences.getLastFilesOpenedPreferences()).thenReturn(lastFilesOpenedPreferences);
        Path newFile = tempDir.resolve("copy.bib");

        saveDatabaseAction.saveAs(newFile, SaveDatabaseAction.SaveDatabaseMode.SILENT);

        ImportFormatPreferences importFormatPreferences = mock(ImportFormatPreferences.class, Answers.RETURNS_DEEP_STUBS);
        Optional<BibEntry> savedEntry = BibtexParser.singleFromString(Files.readString(newFile), importFormatPreferences);
        assertEquals(Optional.of("first"), savedEntry.orElseThrow().getField(StandardField.AUTHOR));
    }

    @Test
    void saveOfUnchangedLibraryWritesWhenAlwaysReformattingOnSave() throws IOException {
        // [utest->req~jabgui.save.skip-unchanged-library~1]
        saveDatabaseAction = createSaveDatabaseActionForBibDatabase(new BibDatabase(List.of(new BibEntry().withField(StandardField.AUTHOR, "first"))));
        when(undoManager.hasChanged()).thenReturn(false);
        when(preferences.getLibraryPreferences().shouldAlwaysReformatOnSave()).thenReturn(true);

        assertEquals(SaveDatabaseAction.SaveResult.SUCCESS, saveDatabaseAction.save());

        verify(dialogService).notify(Localization.lang("Library saved"));
    }

    @Test
    @ExtendWith(JavaFxExtension.class)
    void saveOfUnchangedLibraryWritesWhenSavingInTableOrder() throws IOException {
        // [utest->req~jabgui.save.skip-unchanged-library~1]
        saveDatabaseAction = createSaveDatabaseActionForBibDatabase(new BibDatabase(List.of(new BibEntry().withField(StandardField.AUTHOR, "first"))));
        when(undoManager.hasChanged()).thenReturn(false);
        when(metaData.getSaveOrder()).thenReturn(Optional.of(new SaveOrder(SaveOrder.OrderType.TABLE, List.of())));
        MainTable mainTable = mock(MainTable.class);
        when(mainTable.getSortOrder()).thenReturn(FXCollections.observableArrayList());
        when(libraryTab.getMainTable()).thenReturn(mainTable);

        assertEquals(SaveDatabaseAction.SaveResult.SUCCESS, saveDatabaseAction.save());

        verify(dialogService).notify(Localization.lang("Library saved"));
    }

    @Test
    void saveOfUnchangedLibraryWithPendingReviewAsksTheUser() throws IOException {
        // [utest->req~jabgui.save.skip-unchanged-library~1]
        saveDatabaseAction = createSaveDatabaseActionWithPendingReview();
        when(undoManager.hasChanged()).thenReturn(false);
        choosePendingReviewButton(2);

        assertEquals(SaveDatabaseAction.SaveResult.FAILURE, saveDatabaseAction.save());

        verify(dialogService, never()).notify(Localization.lang("No changes to save"));
    }

    @Test
    void saveAsDoesNotAdoptTheNewPathWhileASaveIsRunning() {
        when(dbContext.getDatabasePath()).thenReturn(Optional.of(file));
        when(dbContext.getLocation()).thenReturn(DatabaseLocation.LOCAL);
        when(libraryTab.isSaving()).thenReturn(true);

        assertFalse(saveDatabaseAction.saveAs(Path.of("other.bib"), SaveDatabaseAction.SaveDatabaseMode.SILENT));
        verify(dbContext, never()).setDatabasePath(any());
    }

    @Test
    void unsuccessfulSaveAsBringsTheManagersOfTheOriginalLibraryBack() {
        when(dbContext.getDatabasePath()).thenReturn(Optional.of(file));
        when(dbContext.getLocation()).thenReturn(DatabaseLocation.LOCAL);
        when(libraryTab.isSaving()).thenReturn(true);

        saveDatabaseAction.saveAs(Path.of("other.bib"), SaveDatabaseAction.SaveDatabaseMode.SILENT);

        verify(libraryTab, times(1)).installAutosaveManagerAndBackupManager();
        verify(libraryTab, times(1)).createSearchContext();
    }

    private SaveDatabaseAction createSaveDatabaseActionForBibDatabase(BibDatabase database) throws IOException {
        file = Files.createFile(tempDir.resolve("JabRef.bib"));

        FieldPreferences fieldPreferences = mock(FieldPreferences.class);
        SaveConfiguration saveConfiguration = mock(SaveConfiguration.class);
        // In case a "thenReturn" is modified, the whole mock has to be recreated
        dbContext = mock(BibDatabaseContext.class);
        libraryTab = mock(LibraryTab.class);
        metaData = mock(MetaData.class);
        when(saveConfiguration.withSaveType(any(BibDatabaseWriter.SaveType.class))).thenReturn(saveConfiguration);
        when(saveConfiguration.getSaveOrder()).thenReturn(SaveOrder.getDefaultSaveOrder());
        GlobalCitationKeyPatterns emptyGlobalCitationKeyPatterns = GlobalCitationKeyPatterns.fromPattern("");
        when(metaData.getCiteKeyPatterns(any(GlobalCitationKeyPatterns.class))).thenReturn(emptyGlobalCitationKeyPatterns);
        when(dbContext.getDatabasePath()).thenReturn(Optional.of(file));
        when(dbContext.getLocation()).thenReturn(DatabaseLocation.LOCAL);
        when(dbContext.getDatabase()).thenReturn(database);
        when(dbContext.getMetaData()).thenReturn(metaData);
        when(dbContext.getEntries()).thenReturn(database.getEntries());
        LibraryPreferences libraryPreferences = mock(LibraryPreferences.class);
        when(preferences.getLibraryPreferences()).thenReturn(libraryPreferences);
        when(libraryPreferences.autoSaveProperty()).thenReturn(new SimpleBooleanProperty(false));
        when(preferences.getFieldPreferences()).thenReturn(fieldPreferences);
        when(preferences.getAbbreviationPreferences()).thenReturn(mock(AbbreviationPreferences.class));
        when(preferences.getCitationKeyPatternPreferences()).thenReturn(mock(CitationKeyPatternPreferences.class));
        when(preferences.getCitationKeyPatternPreferences().getKeyPatterns()).thenReturn(emptyGlobalCitationKeyPatterns);
        when(preferences.getFieldPreferences().getNonWrappableFields()).thenReturn(FXCollections.emptyObservableList());
        when(preferences.getLibraryPreferences()).thenReturn(mock(LibraryPreferences.class));
        when(libraryTab.getBibDatabaseContext()).thenReturn(dbContext);
        when(stateManager.getUndoManager(dbContext)).thenReturn(undoManager);
        when(undoManager.hasChanged()).thenReturn(true);
        saveDatabaseAction = newSaveDatabaseAction(libraryTab, mock(BibEntryTypesManager.class));
        return saveDatabaseAction;
    }

    private SaveDatabaseAction newSaveDatabaseAction(LibraryTab libraryTab, BibEntryTypesManager entryTypesManager) {
        return new SaveDatabaseAction(
                libraryTab,
                dialogService,
                preferences,
                entryTypesManager,
                stateManager,
                mock(JournalAbbreviationRepository.class),
                gitHandlerRegistry,
                new CurrentThreadTaskExecutor(),
                mock(NativeDesktop.class));
    }

    @Test
    void saveKeepsChangedFlag() throws IOException {
        BibEntry firstEntry = new BibEntry().withField(StandardField.AUTHOR, "first");
        firstEntry.setChanged(true);
        BibEntry secondEntry = new BibEntry().withField(StandardField.AUTHOR, "second");
        secondEntry.setChanged(true);
        BibDatabase database = new BibDatabase(List.of(firstEntry, secondEntry));

        saveDatabaseAction = createSaveDatabaseActionForBibDatabase(database);
        saveDatabaseAction.save();

        assertEquals(database
                        .getEntries().stream()
                        .map(BibEntry::hasChanged).filter(_ -> false).collect(Collectors.toList()),
                List.of());
    }

    @Test
    void saveShouldNotSaveDatabaseIfPathNotSet() {
        when(dbContext.getDatabasePath()).thenReturn(Optional.empty());
        assertEquals(SaveDatabaseAction.SaveResult.FAILURE, saveDatabaseAction.save());
    }

    @Test
    @ExtendWith(JavaFxExtension.class)
    void encodingRetryAbortsWhenFileWasSavedExternallyWhileDialogWasOpen() throws Exception {
        BibEntry entry = new BibEntry().withField(StandardField.AUTHOR, "Café");
        entry.setChanged(true);
        BibDatabase database = new BibDatabase(List.of(entry));
        saveDatabaseAction = createSaveDatabaseActionForBibDatabase(database);
        when(dbContext.getMetaData().getEncoding()).thenReturn(Optional.of(StandardCharsets.US_ASCII));
        // "Café" is not encodable in US-ASCII, so the encoding-problems dialog opens. While it is open, another
        // program saves the file; the user then chooses to retry with a different encoding.
        when(dialogService.showCustomDialogAndWait(any(String.class), any(DialogPane.class), any(ButtonType.class), any(ButtonType.class)))
                .thenAnswer(invocation -> {
                    Files.writeString(file, "external content");
                    ButtonType tryDifferentEncoding = invocation.getArgument(3);
                    return Optional.of(tryDifferentEncoding);
                });
        when(dialogService.showChoiceDialogAndWait(any(), any(), any(), any(), any())).thenReturn(Optional.of(StandardCharsets.UTF_8));

        SaveDatabaseAction.SaveResult result = saveDatabaseAction.save();

        assertEquals("external content", Files.readString(file));
        assertEquals(SaveDatabaseAction.SaveResult.FAILURE, result);
    }

    @Test
    @ExtendWith(JavaFxExtension.class)
    void ignoredEncodingProblemsReportFailureWhenFileWasSavedExternallyWhileDialogWasOpen() throws Exception {
        BibEntry entry = new BibEntry().withField(StandardField.AUTHOR, "Café");
        entry.setChanged(true);
        BibDatabase database = new BibDatabase(List.of(entry));
        saveDatabaseAction = createSaveDatabaseActionForBibDatabase(database);
        when(dbContext.getMetaData().getEncoding()).thenReturn(Optional.of(StandardCharsets.US_ASCII));
        // While the encoding-problems dialog is open, another program saves the file; the user then clicks "Ignore".
        // The committed first write no longer is the file's content, so the save must not be reported as successful.
        when(dialogService.showCustomDialogAndWait(any(String.class), any(DialogPane.class), any(ButtonType.class), any(ButtonType.class)))
                .thenAnswer(invocation -> {
                    Files.writeString(file, "external content");
                    ButtonType ignore = invocation.getArgument(2);
                    return Optional.of(ignore);
                });

        SaveDatabaseAction.SaveResult result = saveDatabaseAction.save();

        assertEquals("external content", Files.readString(file));
        assertEquals(SaveDatabaseAction.SaveResult.FAILURE, result);
        verify(libraryTab, never()).resetChangedProperties(nullable(FileSnapshot.class));
    }

    @Test
    @ExtendWith(JavaFxExtension.class)
    void saveReportsFailureAndDoesNotReplaceFileWhenSaveMutationFails() throws IOException {
        AtomicBoolean failSaveMutation = new AtomicBoolean();
        BibEntry entry = new BibEntry() {
            @Override
            public @NonNull Optional<FieldChange> setField(@NonNull Field field, @Nullable String value, @NonNull EntriesEventSource eventSource) {
                if (failSaveMutation.get() && eventSource == EntriesEventSource.SAVE_ACTION) {
                    throw new IllegalArgumentException("expected failure");
                }
                return super.setField(field, value, eventSource);
            }
        };
        entry.setField(StandardField.TITLE, "UPPERCASE TITLE");
        failSaveMutation.set(true);
        BibDatabase database = new BibDatabase(List.of(entry));
        saveDatabaseAction = createSaveDatabaseActionForBibDatabase(database);
        when(metaData.getSaveActions()).thenReturn(Optional.of(new FieldFormatterCleanupActions(
                true,
                List.of(new FieldFormatterCleanup(StandardField.TITLE, new LowerCaseFormatter())))));

        SaveDatabaseAction.SaveResult result = saveDatabaseAction.save();

        assertEquals(SaveDatabaseAction.SaveResult.FAILURE, result);
        assertEquals("", Files.readString(file));
        verify(libraryTab, never()).registerUndoableChanges(any());
    }

    // [utest->req~jabgui.autosaveandbackup.preserve-external-edits~1]
    @Test
    void autosavePreservesDiskEditsBeforeTheyAreCompared() throws IOException {
        saveDatabaseAction = createSaveDatabaseActionForBibDatabase(
                new BibDatabase(List.of(new BibEntry().withField(StandardField.TITLE, "Local edit"))));
        when(libraryTab.getAutosaveFileState()).thenReturn(Optional.ofNullable(FileSnapshot.read(file)));
        String external = "@article{Key, title = {External edit}}";
        Files.writeString(file, external);

        assertEquals(SaveDatabaseAction.SaveResult.DEFERRED, saveDatabaseAction.save(SaveDatabaseAction.SaveDatabaseMode.SILENT));

        assertEquals(external, Files.readString(file));
        verify(libraryTab).resumeChangeMonitor();
        verify(libraryTab, never()).resetChangedProperties(nullable(FileSnapshot.class));
    }

    @Test
    void autosavePreservesDiskEditsAfterItsInitialCheckButBeforeTheWriterOpens() throws IOException {
        saveDatabaseAction = createSaveDatabaseActionForBibDatabase(
                new BibDatabase(List.of(new BibEntry().withField(StandardField.TITLE, "Local edit"))));
        when(libraryTab.getAutosaveFileState()).thenReturn(Optional.ofNullable(FileSnapshot.read(file)));
        String external = "@article{Key, title = {External edit}}";
        when(metaData.getEncoding()).thenAnswer(_ -> {
            Files.writeString(file, external);
            return Optional.of(StandardCharsets.UTF_8);
        });

        assertEquals(SaveDatabaseAction.SaveResult.DEFERRED, saveDatabaseAction.save(SaveDatabaseAction.SaveDatabaseMode.SILENT));

        assertEquals(external, Files.readString(file));
        verify(libraryTab, never()).resetChangedProperties(nullable(FileSnapshot.class));
    }

    // [utest->req~ux.external-library-changes.current-review~1]
    @Test
    void manualSavePreservesConcurrentExternalEditWhenReplacingReviewedVersion() throws IOException {
        saveDatabaseAction = createSaveDatabaseActionForBibDatabase(
                new BibDatabase(List.of(new BibEntry().withField(StandardField.TITLE, "Local edit"))));
        when(libraryTab.suspendChangeMonitor()).thenReturn(Optional.ofNullable(FileSnapshot.read(file)));
        String external = "@article{Key, title = {Newer external edit}}";
        when(metaData.getEncoding()).thenAnswer(_ -> {
            Files.writeString(file, external);
            return Optional.of(StandardCharsets.UTF_8);
        });

        assertEquals(SaveDatabaseAction.SaveResult.FAILURE, saveDatabaseAction.save());

        assertEquals(external, Files.readString(file));
        verify(libraryTab, never()).resetChangedProperties(nullable(FileSnapshot.class));
    }

    @Test
    void saveSuspendsAndResumesChangeMonitorAroundSuccessfulSave() throws Exception {
        BibDatabase database = new BibDatabase(List.of(new BibEntry().withField(StandardField.AUTHOR, "first")));
        saveDatabaseAction = createSaveDatabaseActionForBibDatabase(database);
        when(libraryTab.isSaving()).thenReturn(false);

        saveDatabaseAction.save();

        verify(libraryTab).suspendChangeMonitor();
        verify(libraryTab).resumeChangeMonitor();
        var inOrder = inOrder(libraryTab);
        inOrder.verify(libraryTab).suspendChangeMonitor();
        inOrder.verify(libraryTab).resumeChangeMonitor();
    }

    // [utest->req~ux.external-library-changes.save-with-pending-review~1]
    @Test
    void savingWithAPendingReviewKeepsTheFileWhenCanceled() throws IOException {
        saveDatabaseAction = createSaveDatabaseActionWithPendingReview();
        choosePendingReviewButton(2);

        assertEquals(SaveDatabaseAction.SaveResult.FAILURE, saveDatabaseAction.save());

        assertEquals("external content", Files.readString(file));
    }

    @Test
    void savingWithAPendingReviewOverwritesTheFileOnRequest() throws IOException {
        saveDatabaseAction = createSaveDatabaseActionWithPendingReview();
        choosePendingReviewButton(1);

        assertEquals(SaveDatabaseAction.SaveResult.SUCCESS, saveDatabaseAction.save());

        assertNotEquals("external content", Files.readString(file));
        verify(libraryTab, never()).reviewPendingChanges();
    }

    @Test
    void savingGoesOnAfterThePendingReviewIsCompleted() throws IOException {
        saveDatabaseAction = createSaveDatabaseActionWithPendingReview();
        when(libraryTab.reviewPendingChanges()).thenReturn(true);
        choosePendingReviewButton(0);

        assertEquals(SaveDatabaseAction.SaveResult.SUCCESS, saveDatabaseAction.save());

        assertNotEquals("external content", Files.readString(file));
    }

    @Test
    void savingStopsWhenThePendingReviewIsNotCompleted() throws IOException {
        saveDatabaseAction = createSaveDatabaseActionWithPendingReview();
        when(libraryTab.reviewPendingChanges()).thenReturn(false);
        choosePendingReviewButton(0);

        assertEquals(SaveDatabaseAction.SaveResult.FAILURE, saveDatabaseAction.save());

        assertEquals("external content", Files.readString(file));
    }

    @Test
    void savingOverAnUnreadableFileOffersOverwriteAndCancel() throws IOException {
        saveDatabaseAction = createSaveDatabaseActionWithPendingReview();
        when(libraryTab.hasUnreadableExternalChanges()).thenReturn(true);
        when(dialogService.showCustomButtonDialogAndWait(any(), any(), any(),
                any(ButtonType.class), any(ButtonType.class))).thenAnswer(invocation -> {
            assertEquals("Overwrite", invocation.getArgument(3, ButtonType.class).getText());
            assertEquals(ButtonType.CANCEL, invocation.getArgument(4));
            return Optional.of(ButtonType.CANCEL);
        });

        assertEquals(SaveDatabaseAction.SaveResult.FAILURE, saveDatabaseAction.save());
        assertEquals("external content", Files.readString(file));
    }

    private SaveDatabaseAction createSaveDatabaseActionWithPendingReview() throws IOException {
        SaveDatabaseAction action = createSaveDatabaseActionForBibDatabase(new BibDatabase(List.of(new BibEntry().withField(StandardField.AUTHOR, "first"))));
        Files.writeString(file, "external content");
        when(libraryTab.isReviewPending()).thenReturn(true);
        return action;
    }

    /// @param index the button to press: review, overwrite, or cancel
    private void choosePendingReviewButton(int index) {
        when(dialogService.showCustomButtonDialogAndWait(any(), any(), any(), any(ButtonType[].class)))
                .thenAnswer(invocation -> Optional.of(invocation.getArgument(3 + index, ButtonType.class)));
    }
}
