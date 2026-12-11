package org.jabref.gui.collab;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.jabref.gui.DialogService;
import org.jabref.gui.LibraryTab;
import org.jabref.gui.Notifications;
import org.jabref.gui.StateManager;
import org.jabref.gui.autosaveandbackup.BackupManager;
import org.jabref.gui.collab.entryadd.EntryAdd;
import org.jabref.gui.collab.entrychange.EntryChange;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.logic.citationkeypattern.GlobalCitationKeyPatterns;
import org.jabref.logic.sync.LibraryBaseline;
import org.jabref.logic.undo.JabRefUndoManager;
import org.jabref.logic.undo.UndoManager;
import org.jabref.logic.util.BackupFileType;
import org.jabref.logic.util.CurrentThreadTaskExecutor;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.logic.util.io.BackupFileUtil;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryTypesManager;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.metadata.MetaData;
import org.jabref.model.util.FileUpdateListener;
import org.jabref.model.util.FileUpdateMonitor;

import com.dlsc.gemsfx.infocenter.NotificationGroup;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Answers;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class DatabaseChangeMonitorTest {

    @Test
    void unregisterWithdrawsTheActiveReview(@TempDir Path tempDir) throws Exception {
        Path library = tempDir.resolve("library.bib");
        Files.writeString(library, "@Article{a, title = {A}}");
        BibDatabaseContext databaseContext = mock(BibDatabaseContext.class);
        when(databaseContext.getDatabasePath()).thenReturn(Optional.of(library));
        when(databaseContext.getMetaData()).thenReturn(new MetaData());
        DatabaseChangeMonitor monitor = new DatabaseChangeMonitor(
                databaseContext,
                mock(FileUpdateMonitor.class),
                mock(TaskExecutor.class),
                mock(DialogService.class),
                mock(GuiPreferences.class, Answers.RETURNS_DEEP_STUBS),
                mock(BibEntryTypesManager.class),
                mock(UndoManager.class),
                mock(StateManager.class),
                mock(LibraryTab.class),
                mock(NativeDesktop.class));
        monitor.notifyExternalChanges(List.of());
        assertNotNull(monitor.getActiveNotification());

        monitor.unregister();

        assertNull(monitor.getActiveNotification());
    }

    @Test
    void unregisterRemovesListenerFromOriginallyMonitoredPath(@TempDir Path tempDir) throws Exception {
        Path originalPath = tempDir.resolve("original.bib");
        Path newPath = tempDir.resolve("new.bib");

        BibDatabaseContext databaseContext = mock(BibDatabaseContext.class);
        when(databaseContext.getDatabasePath()).thenReturn(Optional.of(originalPath), Optional.of(newPath));
        when(databaseContext.getMetaData()).thenReturn(new MetaData());

        FileUpdateMonitor fileUpdateMonitor = mock(FileUpdateMonitor.class);

        DatabaseChangeMonitor monitor = new DatabaseChangeMonitor(
                databaseContext,
                fileUpdateMonitor,
                mock(TaskExecutor.class),
                mock(DialogService.class),
                mock(GuiPreferences.class, Answers.RETURNS_DEEP_STUBS),
                mock(BibEntryTypesManager.class),
                mock(UndoManager.class),
                mock(StateManager.class),
                mock(LibraryTab.class),
                mock(NativeDesktop.class));

        ArgumentCaptor<FileUpdateListener> listenerCaptor = ArgumentCaptor.forClass(FileUpdateListener.class);
        verify(fileUpdateMonitor).addListenerForFile(eq(originalPath), listenerCaptor.capture());

        monitor.unregister();

        verify(fileUpdateMonitor).removeListener(eq(originalPath), eq(listenerCaptor.getValue()));
    }

    private DatabaseChangeMonitor createMonitor(Path monitoredPath, FileUpdateMonitor fileUpdateMonitor, TaskExecutor taskExecutor) {
        BibDatabaseContext databaseContext = mock(BibDatabaseContext.class);
        when(databaseContext.getDatabasePath()).thenReturn(Optional.of(monitoredPath));
        return new DatabaseChangeMonitor(
                databaseContext,
                fileUpdateMonitor,
                taskExecutor,
                mock(DialogService.class),
                mock(GuiPreferences.class),
                mock(BibEntryTypesManager.class),
                mock(UndoManager.class),
                mock(StateManager.class),
                mock(LibraryTab.class),
                mock(NativeDesktop.class));
    }

    @Test
    void suspendChangeDetectionKeepsWatchingAndRescansOnResume(@TempDir Path tempDir) throws Exception {
        Path monitoredPath = tempDir.resolve("library.bib");
        Files.writeString(monitoredPath, "@misc{a,}");
        FileUpdateMonitor fileUpdateMonitor = mock(FileUpdateMonitor.class);
        TaskExecutor taskExecutor = mock(TaskExecutor.class);
        DatabaseChangeMonitor monitor = createMonitor(monitoredPath, fileUpdateMonitor, taskExecutor);

        monitor.suspendChangeDetection();
        Files.writeString(monitoredPath, "@misc{a,}\n@misc{b,}");
        monitor.fileUpdated();

        verify(fileUpdateMonitor, never()).removeListener(eq(monitoredPath), eq(monitor));
        verifyNoInteractions(taskExecutor);

        monitor.resumeChangeDetection();

        verify(taskExecutor).execute(any());
    }

    @Test
    void multipleFileUpdatesDuringSuspensionScheduleOneScanOnResume(@TempDir Path tempDir) throws Exception {
        Path monitoredPath = tempDir.resolve("library.bib");
        Files.writeString(monitoredPath, "@misc{a,}");
        TaskExecutor taskExecutor = mock(TaskExecutor.class);
        DatabaseChangeMonitor monitor = createMonitor(monitoredPath, mock(FileUpdateMonitor.class), taskExecutor);

        monitor.suspendChangeDetection();
        Files.writeString(monitoredPath, "@misc{a,}\n@misc{b,}");
        monitor.fileUpdated();
        monitor.fileUpdated();

        verifyNoInteractions(taskExecutor);

        monitor.resumeChangeDetection();

        verify(taskExecutor).execute(any());
    }

    @Test
    void fileUpdateSchedulesScanWhenFileChanged(@TempDir Path tempDir) throws Exception {
        Path monitoredPath = tempDir.resolve("library.bib");
        Files.writeString(monitoredPath, "@misc{a,}");
        TaskExecutor taskExecutor = mock(TaskExecutor.class);
        DatabaseChangeMonitor monitor = createMonitor(monitoredPath, mock(FileUpdateMonitor.class), taskExecutor);

        Files.writeString(monitoredPath, "@misc{a,}\n@misc{b,}");
        monitor.fileUpdated();

        verify(taskExecutor).execute(any());
    }

    @Test
    void fileUpdateSkipsScanWhenFileUnchanged(@TempDir Path tempDir) throws Exception {
        Path monitoredPath = tempDir.resolve("library.bib");
        Files.writeString(monitoredPath, "@misc{a,}");
        TaskExecutor taskExecutor = mock(TaskExecutor.class);
        DatabaseChangeMonitor monitor = createMonitor(monitoredPath, mock(FileUpdateMonitor.class), taskExecutor);

        monitor.fileUpdated();
        monitor.resumeChangeDetection();

        verifyNoInteractions(taskExecutor);
    }

    @Test
    void monitorInstalledAfterBackupRestoreDoesNotScheduleExternalChangeReview(@TempDir Path tempDir) throws Exception {
        Path originalFile = tempDir.resolve("library.bib");
        Files.writeString(originalFile, "@misc{original,}");
        Path backupDirectory = tempDir.resolve("backups");
        Path backupFile = BackupFileUtil.getPathForNewBackupFileAndCreateDirectory(originalFile, BackupFileType.BACKUP, backupDirectory);
        Files.writeString(backupFile, "@misc{restored,}");

        assertEquals(new BackupManager.RestoreResult.Restored(), BackupManager.restoreBackup(originalFile, backupDirectory));

        TaskExecutor taskExecutor = mock(TaskExecutor.class);
        DatabaseChangeMonitor monitor = createMonitor(originalFile, mock(FileUpdateMonitor.class), taskExecutor);
        monitor.fileUpdated();

        verifyNoInteractions(taskExecutor);
    }

    @Test
    void markConsistentWithDiskSuppressesScanForOwnSave(@TempDir Path tempDir) throws Exception {
        Path monitoredPath = tempDir.resolve("library.bib");
        Files.writeString(monitoredPath, "@misc{a,}");
        TaskExecutor taskExecutor = mock(TaskExecutor.class);
        DatabaseChangeMonitor monitor = createMonitor(monitoredPath, mock(FileUpdateMonitor.class), taskExecutor);

        monitor.suspendChangeDetection();
        // Simulate JabRef's own save: the file changes, then is marked consistent before the monitor resumes
        Files.writeString(monitoredPath, "@misc{a,}\n@misc{b,}");
        monitor.markConsistentWithDisk(null);
        monitor.fileUpdated();
        monitor.resumeChangeDetection();

        verifyNoInteractions(taskExecutor);
    }

    @Test
    void applyResolvedChangesAppliesMergedEntryAndMarksLibraryDirty() {
        BibEntry oldEntry = new BibEntry().withCitationKey("Key")
                                          .withField(StandardField.TITLE, "Old title");
        BibDatabase database = new BibDatabase(List.of(oldEntry));
        BibDatabaseContext databaseContext = new BibDatabaseContext(database);
        BibEntry mergedEntry = new BibEntry(oldEntry).withField(StandardField.TITLE, "Merged title");
        EntryChange mergedChange = new EntryChange(oldEntry, mergedEntry, databaseContext);
        mergedChange.accept();

        JabRefUndoManager undoManager = new JabRefUndoManager();
        undoManager.markUnchanged();
        LibraryTab libraryTab = mock(LibraryTab.class);
        DatabaseChangeMonitor monitor = new DatabaseChangeMonitor(
                databaseContext,
                mock(FileUpdateMonitor.class),
                mock(TaskExecutor.class),
                mock(DialogService.class),
                mock(GuiPreferences.class),
                mock(BibEntryTypesManager.class),
                undoManager,
                mock(StateManager.class),
                libraryTab,
                mock(NativeDesktop.class));

        monitor.applyResolvedChanges(List.of(mergedChange), false);

        assertEquals(1, database.getEntryCount());
        assertEquals("Merged title", database.getEntryByCitationKey("Key").orElseThrow().getField(StandardField.TITLE).orElseThrow());
        assertTrue(undoManager.hasChanged());
        verify(libraryTab, never()).resetChangedProperties();
    }

    /// Denying an external change records nothing, but the file on disk still holds what the user
    /// rejected: the library has to say it needs saving, or closing it asks nothing and the denial
    /// is lost.
    @Test
    void applyResolvedChangesMarksTheLibraryWhenAChangeWasDenied() {
        BibEntry oldEntry = new BibEntry().withCitationKey("Key").withField(StandardField.TITLE, "Old title");
        BibDatabase database = new BibDatabase(List.of(oldEntry));
        BibDatabaseContext databaseContext = new BibDatabaseContext(database);
        BibEntry diskEntry = new BibEntry(oldEntry).withField(StandardField.TITLE, "Disk title");
        EntryChange deniedChange = new EntryChange(oldEntry, diskEntry, databaseContext);

        JabRefUndoManager undoManager = new JabRefUndoManager();
        undoManager.markUnchanged();
        LibraryTab libraryTab = mock(LibraryTab.class);
        DatabaseChangeMonitor monitor = new DatabaseChangeMonitor(
                databaseContext,
                mock(FileUpdateMonitor.class),
                mock(TaskExecutor.class),
                mock(DialogService.class),
                mock(GuiPreferences.class),
                mock(BibEntryTypesManager.class),
                undoManager,
                mock(StateManager.class),
                libraryTab,
                mock(NativeDesktop.class));

        monitor.applyResolvedChanges(List.of(deniedChange), false);

        assertEquals("Old title", database.getEntryByCitationKey("Key").orElseThrow().getField(StandardField.TITLE).orElseThrow());
        assertFalse(undoManager.canUndo(), "denying a change recorded a step");
        assertTrue(undoManager.hasChanged(), "the library looks saved although the file holds the denied change");
        verify(libraryTab, never()).resetChangedProperties();
    }

    @Test
    void applyResolvedChangesAppliesDiskVersionAndKeepsLibraryClean() {
        BibEntry oldEntry = new BibEntry().withCitationKey("Key")
                                          .withField(StandardField.TITLE, "Old title");
        BibDatabase database = new BibDatabase(List.of(oldEntry));
        BibDatabaseContext databaseContext = new BibDatabaseContext(database);
        BibEntry diskEntry = new BibEntry(oldEntry).withField(StandardField.TITLE, "Disk title");
        EntryChange diskChange = new EntryChange(oldEntry, diskEntry, databaseContext);
        diskChange.accept();

        JabRefUndoManager undoManager = new JabRefUndoManager();
        undoManager.markUnchanged();
        LibraryTab libraryTab = mock(LibraryTab.class);
        DatabaseChangeMonitor monitor = new DatabaseChangeMonitor(
                databaseContext,
                mock(FileUpdateMonitor.class),
                mock(TaskExecutor.class),
                mock(DialogService.class),
                mock(GuiPreferences.class),
                mock(BibEntryTypesManager.class),
                undoManager,
                mock(StateManager.class),
                libraryTab,
                mock(NativeDesktop.class));

        monitor.applyResolvedChanges(List.of(diskChange), true);

        assertEquals(1, database.getEntryCount());
        assertEquals("Disk title", database.getEntryByCitationKey("Key").orElseThrow().getField(StandardField.TITLE).orElseThrow());
        assertTrue(undoManager.hasChanged());
        verify(libraryTab).resetChangedProperties();
    }

    @Test
    void applyResolvedChangesKeepsTheLibraryModifiedWhenItHasUnsavedEditsElsewhere() {
        BibEntry oldEntry = new BibEntry().withCitationKey("Key")
                                          .withField(StandardField.TITLE, "Old title");
        BibDatabaseContext databaseContext = new BibDatabaseContext(new BibDatabase(List.of(oldEntry)));
        EntryChange diskChange = new EntryChange(oldEntry, new BibEntry(oldEntry).withField(StandardField.TITLE, "Disk title"), databaseContext);
        diskChange.accept();

        JabRefUndoManager undoManager = new JabRefUndoManager();
        LibraryTab libraryTab = mock(LibraryTab.class);
        when(libraryTab.isModified()).thenReturn(true);
        DatabaseChangeMonitor monitor = new DatabaseChangeMonitor(
                databaseContext,
                mock(FileUpdateMonitor.class),
                mock(TaskExecutor.class),
                mock(DialogService.class),
                mock(GuiPreferences.class),
                mock(BibEntryTypesManager.class),
                undoManager,
                mock(StateManager.class),
                libraryTab,
                mock(NativeDesktop.class));

        monitor.applyResolvedChanges(List.of(diskChange), true);

        assertTrue(undoManager.hasChanged());
        verify(libraryTab, never()).resetChangedProperties();
    }

    @Test
    @SuppressWarnings("unchecked")
    void notifyExternalChangesReplacesPreviousNotification(@TempDir Path tempDir) throws Exception {
        Path monitoredPath = tempDir.resolve("library.bib");
        Files.writeString(monitoredPath, "@misc{a,}");

        NotificationGroup<Path, Notifications.FileNotification> fileNotifications = new NotificationGroup<>("Files");
        DialogService dialogService = mock(DialogService.class);
        doAnswer(invocation -> {
            Notifications.FileNotification fileNotification = invocation.getArgument(0, Notifications.FileNotification.class);
            fileNotifications.getNotifications().add(fileNotification);
            return null;
        }).when(dialogService).notify(any(Notifications.FileNotification.class));

        BibDatabaseContext databaseContext = mock(BibDatabaseContext.class);
        when(databaseContext.getDatabasePath()).thenReturn(Optional.of(monitoredPath));

        DatabaseChangeMonitor monitor = new DatabaseChangeMonitor(
                databaseContext,
                mock(FileUpdateMonitor.class),
                mock(TaskExecutor.class),
                dialogService,
                mock(GuiPreferences.class),
                mock(BibEntryTypesManager.class),
                mock(UndoManager.class),
                mock(StateManager.class),
                mock(LibraryTab.class),
                mock(NativeDesktop.class));

        DatabaseChange firstChange = new EntryAdd(new BibEntry().withCitationKey("first"), new BibDatabaseContext(), null);
        DatabaseChange secondChange = new EntryAdd(new BibEntry().withCitationKey("second"), new BibDatabaseContext(), null);

        monitor.notifyExternalChanges(List.of(firstChange));
        monitor.notifyExternalChanges(List.of(secondChange));

        assertEquals(1, fileNotifications.getNotifications().size());
    }

    /// A monitor with synchronization on, whose background work runs immediately on the calling thread
    private DatabaseChangeMonitor createSynchronizingMonitor(BibDatabaseContext databaseContext, DialogService dialogService) {
        GuiPreferences preferences = mock(GuiPreferences.class, Answers.RETURNS_DEEP_STUBS);
        when(preferences.getLibraryPreferences().shouldSynchronizeWithFile()).thenReturn(true);
        when(preferences.getLibraryPreferences().shouldMergeConflictedCopies()).thenReturn(true);
        when(preferences.getCitationKeyPatternPreferences().getKeyPatterns()).thenReturn(GlobalCitationKeyPatterns.fromPattern("[auth][year]"));
        when(preferences.getImportFormatPreferences().bibEntryPreferences().getKeywordSeparator()).thenReturn(',');
        return new DatabaseChangeMonitor(
                databaseContext,
                mock(FileUpdateMonitor.class),
                new CurrentThreadTaskExecutor(),
                dialogService,
                preferences,
                mock(BibEntryTypesManager.class),
                new JabRefUndoManager(),
                mock(StateManager.class),
                mock(LibraryTab.class),
                mock(NativeDesktop.class));
    }

    @Test
    void allConflictedCopiesAreMergedOnOpen(@TempDir Path tempDir) throws Exception {
        Path library = tempDir.resolve("library.bib");
        Files.writeString(library, "@Article{a, title = {A}}");
        Files.writeString(tempDir.resolve("library (conflicted copy 2026-09-03).bib"), "@Article{a, title = {A}}\n@Article{b, title = {B}}");
        Files.writeString(tempDir.resolve("library.sync-conflict-20260903-120000-ABCDEFG.bib"), "@Article{a, title = {A}}\n@Article{c, title = {C}}");
        BibDatabase database = new BibDatabase(List.of(new BibEntry().withCitationKey("a").withField(StandardField.TITLE, "A")));
        BibDatabaseContext databaseContext = new BibDatabaseContext(database);
        databaseContext.setDatabasePath(library);

        DatabaseChangeMonitor monitor = createSynchronizingMonitor(databaseContext, mock(DialogService.class));

        assertEquals(List.of("a", "b", "c"), database.getEntries().stream().map(entry -> entry.getCitationKey().orElseThrow()).sorted().toList());
        // Relative to the library file, what came from a copy is an unsaved addition, so the baseline does not hold it
        BibEntry fromCopy = database.getEntries().stream().filter(entry -> "b".equals(entry.getCitationKey().orElseThrow())).findFirst().orElseThrow();
        assertFalse(monitor.getBaseline().hasEntry(fromCopy.getId()));
    }

    @Test
    void conflictedCopiesAreLeftAloneWhenTheLibraryOptsOut(@TempDir Path tempDir) throws Exception {
        Path library = tempDir.resolve("library.bib");
        Files.writeString(library, "@Article{a, title = {A}}");
        Files.writeString(tempDir.resolve("library (conflicted copy 2026-09-03).bib"), "@Article{a, title = {A}}\n@Article{b, title = {B}}");
        BibDatabase database = new BibDatabase(List.of(new BibEntry().withCitationKey("a").withField(StandardField.TITLE, "A")));
        BibDatabaseContext databaseContext = new BibDatabaseContext(database);
        databaseContext.setDatabasePath(library);
        databaseContext.getMetaData().setMergeConflictedCopies(false);

        createSynchronizingMonitor(databaseContext, mock(DialogService.class));

        assertEquals(1, database.getEntryCount());
    }

    @Test
    void reviewOfConflictedCopyAppliesAcceptedAndKeepsRejected(@TempDir Path tempDir) throws Exception {
        Path library = tempDir.resolve("library.bib");
        Files.writeString(library, "@Article{a, title = {A}}");
        BibEntry entry = new BibEntry().withCitationKey("a").withField(StandardField.TITLE, "A");
        BibDatabase database = new BibDatabase(List.of(entry));
        BibDatabaseContext databaseContext = new BibDatabaseContext(database);
        databaseContext.setDatabasePath(library);
        DialogService dialogService = mock(DialogService.class);
        DatabaseChangeMonitor monitor = createSynchronizingMonitor(databaseContext, dialogService);
        LibraryBaseline baseline = LibraryBaseline.of(databaseContext, GlobalCitationKeyPatterns.fromPattern("[auth][year]"));
        // the same field changed differently in memory and in the copy
        entry.setField(StandardField.TITLE, "Memory");
        BibDatabaseContext copy = new BibDatabaseContext(new BibDatabase(List.of(new BibEntry().withCitationKey("a").withField(StandardField.TITLE, "Copy"))));
        ChangeTriage.Triage triage = ChangeTriage.triage(baseline, DatabaseChangeList.compareAndGetChanges(databaseContext, copy, new BibEntryTypesManager(), null), databaseContext, null);
        assertEquals(1, triage.bothSides().size());
        List<Boolean> outcomes = new ArrayList<>();

        // rejected: memory wins and the conflict is reported again next time
        monitor.completeReview(triage.bothSides(), triage.bothSides(), false, false, outcomes::add);
        assertEquals(Optional.of("Memory"), entry.getField(StandardField.TITLE));
        ChangeTriage.Triage again = ChangeTriage.triage(monitor.getBaseline(), DatabaseChangeList.compareAndGetChanges(databaseContext, copy, new BibEntryTypesManager(), null), databaseContext, null);
        assertEquals(1, again.bothSides().size());

        // accepted: the copy's value is applied and no longer a divergence
        again.bothSides().getFirst().accept();
        monitor.completeReview(again.bothSides(), again.bothSides(), false, false, outcomes::add);
        assertEquals(Optional.of("Copy"), entry.getField(StandardField.TITLE));
        ChangeTriage.Triage settled = ChangeTriage.triage(monitor.getBaseline(), DatabaseChangeList.compareAndGetChanges(databaseContext, copy, new BibEntryTypesManager(), null), databaseContext, null);
        assertEquals(List.of(), settled.bothSides());
        assertEquals(List.of(false, true), outcomes);
    }

    @Test
    void unreadableConflictedCopyIsNotOfferedForDeletion(@TempDir Path tempDir) throws Exception {
        Path library = tempDir.resolve("library.bib");
        Files.writeString(library, "@Article{a, title = {A}}");
        // A directory with the name of a copy cannot be read as a library
        Files.createDirectory(tempDir.resolve("library (conflicted copy 2026-09-03).bib"));
        BibDatabaseContext databaseContext = new BibDatabaseContext(new BibDatabase(List.of(new BibEntry().withCitationKey("a").withField(StandardField.TITLE, "A"))));
        databaseContext.setDatabasePath(library);
        DialogService dialogService = mock(DialogService.class);

        createSynchronizingMonitor(databaseContext, dialogService);

        verify(dialogService, never()).notify(any(Notifications.FileNotification.class));
        verify(dialogService).notify(any(String.class));
    }
}
