package org.jabref.gui.collab;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.jabref.gui.DialogService;
import org.jabref.gui.LibraryTab;
import org.jabref.gui.Notifications;
import org.jabref.gui.StateManager;
import org.jabref.gui.autosaveandbackup.BackupManager;
import org.jabref.gui.collab.entryadd.EntryAdd;
import org.jabref.gui.collab.entrychange.EntryChange;
import org.jabref.gui.collab.entrydelete.EntryDelete;
import org.jabref.gui.collab.stringadd.BibTexStringAdd;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.testutils.JavaFxExtension;
import org.jabref.logic.importer.OpenDatabase;
import org.jabref.logic.undo.JabRefUndoManager;
import org.jabref.logic.undo.UndoManager;
import org.jabref.logic.util.BackgroundTask;
import org.jabref.logic.util.BackupFileType;
import org.jabref.logic.util.CurrentThreadTaskExecutor;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.logic.util.io.BackupFileUtil;
import org.jabref.logic.util.io.FileSnapshot;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryTypesManager;
import org.jabref.model.entry.BibtexString;
import org.jabref.model.entry.event.EntriesEventSource;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.undo.UndoableFieldChange;
import org.jabref.model.undo.UndoableInsertEntries;
import org.jabref.model.util.DummyFileUpdateMonitor;
import org.jabref.model.util.FileUpdateListener;
import org.jabref.model.util.FileUpdateMonitor;

import com.dlsc.gemsfx.infocenter.Notification.OnClickBehaviour;
import com.dlsc.gemsfx.infocenter.NotificationGroup;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(JavaFxExtension.class)
class DatabaseChangeMonitorTest {

    @Test
    void unregisterRemovesListenerFromOriginallyMonitoredPath(@TempDir Path tempDir) throws Exception {
        Path originalPath = tempDir.resolve("original.bib");
        Path newPath = tempDir.resolve("new.bib");

        BibDatabaseContext databaseContext = mock(BibDatabaseContext.class);
        when(databaseContext.getDatabasePath()).thenReturn(Optional.of(originalPath), Optional.of(newPath));

        FileUpdateMonitor fileUpdateMonitor = mock(FileUpdateMonitor.class);

        DatabaseChangeMonitor monitor = new DatabaseChangeMonitor(
                databaseContext,
                fileUpdateMonitor,
                mock(TaskExecutor.class),
                mock(DialogService.class),
                mock(GuiPreferences.class),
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
        return createMonitor(monitoredPath, fileUpdateMonitor, taskExecutor, FileSnapshot.read(monitoredPath));
    }

    private DatabaseChangeMonitor createMonitor(Path monitoredPath, FileUpdateMonitor fileUpdateMonitor, TaskExecutor taskExecutor,
                                                @Nullable FileSnapshot initialFileState) {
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
                mock(NativeDesktop.class),
                initialFileState);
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

    // [utest->req~ux.external-library-changes.comparison-state~1]
    @Test
    void schedulingAnExternalComparisonDoesNotAuthorizeItsFileVersionForAutosave(@TempDir Path tempDir) throws IOException {
        Path monitoredPath = tempDir.resolve("library.bib");
        Files.writeString(monitoredPath, "@misc{a,}");
        FileSnapshot loadedState = FileSnapshot.read(monitoredPath);
        TaskExecutor taskExecutor = mock(TaskExecutor.class);
        DatabaseChangeMonitor monitor = createMonitor(monitoredPath, mock(FileUpdateMonitor.class), taskExecutor);

        Files.writeString(monitoredPath, "@misc{a,}\n@misc{external,}");
        monitor.fileUpdated();

        verify(taskExecutor).execute(any());
        assertEquals(Optional.ofNullable(loadedState), monitor.getAutosaveFileState());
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
        monitor.markConsistentWithDisk(FileSnapshot.read(monitoredPath));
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

        monitor.applyResolvedChanges(List.of(mergedChange), false, null);

        assertEquals(1, database.getEntryCount());
        assertEquals("Merged title", database.getEntryByCitationKey("Key").orElseThrow().getField(StandardField.TITLE).orElseThrow());
        assertTrue(undoManager.hasChanged());
        verify(libraryTab, never()).resetChangedProperties(nullable(FileSnapshot.class));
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

        monitor.applyResolvedChanges(List.of(deniedChange), false, null);

        assertEquals("Old title", database.getEntryByCitationKey("Key").orElseThrow().getField(StandardField.TITLE).orElseThrow());
        assertFalse(undoManager.canUndo(), "denying a change recorded a step");
        assertTrue(undoManager.hasChanged(), "the library looks saved although the file holds the denied change");
        verify(libraryTab, never()).resetChangedProperties(nullable(FileSnapshot.class));
    }

    // [utest->req~ux.external-library-changes.refused-changes~1]
    @Test
    void refusedChangeKeepsLibraryDirtyAndIsOfferedAgain(@TempDir Path tempDir) throws IOException {
        BibEntry sharedEntry = new BibEntry().withCitationKey("Key").withField(StandardField.TITLE, "Old title");
        sharedEntry.getSharedBibEntryData().setSharedId(1);
        BibDatabase database = new BibDatabase(List.of(sharedEntry));
        BibDatabaseContext databaseContext = new BibDatabaseContext(database);
        Path path = tempDir.resolve("library.bib");
        Files.writeString(path, "@article{Key, title = {Disk title}}");
        databaseContext.setDatabasePath(path);
        EntryChange staleChange = new EntryChange(sharedEntry, new BibEntry(sharedEntry).withField(StandardField.TITLE, "Disk title"), databaseContext);
        staleChange.accept();
        BibEntry addedEntry = new BibEntry().withCitationKey("Added");
        EntryAdd independentChange = new EntryAdd(addedEntry, databaseContext, null);
        independentChange.accept();
        // Another client's edit arrives between the scan and the acceptance
        sharedEntry.setField(StandardField.TITLE, "Remote title", EntriesEventSource.SHARED);

        JabRefUndoManager undoManager = new JabRefUndoManager();
        undoManager.markUnchanged();
        LibraryTab libraryTab = mock(LibraryTab.class);
        DialogService dialogService = mock(DialogService.class);
        TaskExecutor taskExecutor = mock(TaskExecutor.class);
        DatabaseChangeMonitor monitor = new DatabaseChangeMonitor(
                databaseContext,
                mock(FileUpdateMonitor.class),
                taskExecutor,
                dialogService,
                mock(GuiPreferences.class),
                mock(BibEntryTypesManager.class),
                undoManager,
                mock(StateManager.class),
                libraryTab,
                mock(NativeDesktop.class));

        monitor.applyResolvedChanges(List.of(staleChange, independentChange), true, null);

        assertEquals(List.of(sharedEntry, addedEntry), database.getEntries());
        assertEquals(Optional.of("Remote title"), sharedEntry.getField(StandardField.TITLE));
        assertTrue(undoManager.hasChanged());
        verify(libraryTab, never()).resetChangedProperties(nullable(FileSnapshot.class));
        verify(dialogService).notify("Some changes could not be applied because the library was changed in the meantime.");
        verify(taskExecutor).execute(any(BackgroundTask.class));

        // The independent change is an undo step of its own
        undoManager.undo().orElseThrow();
        assertEquals(List.of(sharedEntry), database.getEntries());
    }

    // [utest->req~ux.external-library-changes.refused-changes~1]
    @Test
    void acceptedChangesKeepLocalEditsMadeAfterTheComparison() {
        BibEntry changedEntry = new BibEntry().withCitationKey("Changed").withField(StandardField.TITLE, "Old title");
        BibEntry deletedEntry = new BibEntry().withCitationKey("Deleted").withField(StandardField.TITLE, "Old title");
        BibDatabase database = new BibDatabase(List.of(changedEntry, deletedEntry));
        BibDatabaseContext databaseContext = new BibDatabaseContext(database);
        EntryChange change = new EntryChange(changedEntry, new BibEntry(changedEntry).withField(StandardField.TITLE, "Disk title"), databaseContext);
        change.accept();
        EntryDelete deletion = new EntryDelete(deletedEntry, databaseContext, null);
        deletion.accept();
        changedEntry.setField(StandardField.TITLE, "Local title");
        deletedEntry.setField(StandardField.TITLE, "Local title");

        assertFalse(DatabaseChange.applyAcceptedChanges(List.of(change, deletion), new JabRefUndoManager()));

        assertEquals(List.of(
                new BibEntry().withCitationKey("Changed").withField(StandardField.TITLE, "Local title"),
                new BibEntry().withCitationKey("Deleted").withField(StandardField.TITLE, "Local title")), database.getEntries());
    }

    /// Deleting the parent removes the child's link to it, which must not make the change of the child look outdated.
    // [utest->req~ux.external-library-changes.refused-changes~1]
    @Test
    void acceptedChangesOfTheSameBatchDoNotRefuseEachOther() {
        BibEntry parent = new BibEntry().withCitationKey("Parent");
        BibEntry child = new BibEntry().withCitationKey("Child").withField(StandardField.CROSSREF, "Parent");
        BibEntry childOnDisk = new BibEntry().withCitationKey("Child").withField(StandardField.TITLE, "Disk title");
        BibDatabase database = new BibDatabase(List.of(parent, child));
        BibDatabaseContext databaseContext = new BibDatabaseContext(database);
        EntryDelete deletion = new EntryDelete(parent, databaseContext, null);
        deletion.accept();
        EntryChange change = new EntryChange(child, childOnDisk, databaseContext);
        change.accept();

        assertTrue(DatabaseChange.applyAcceptedChanges(List.of(deletion, change), new JabRefUndoManager()));

        assertEquals(List.of(childOnDisk), database.getEntries());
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

        monitor.applyResolvedChanges(List.of(diskChange), true, null);

        assertEquals(1, database.getEntryCount());
        assertEquals("Disk title", database.getEntryByCitationKey("Key").orElseThrow().getField(StandardField.TITLE).orElseThrow());
        assertTrue(undoManager.hasChanged());
        verify(libraryTab).resetChangedProperties(null);
    }

    // [utest->req~ux.external-library-changes.preserve-entry-links~1]
    @ParameterizedTest
    @CsvSource(textBlock = """
            parent,  New publisher, New publisher
            renamed, Old publisher,
            """)
    void acceptingExternalParentEditPreservesChildLinksAndUpdatesInheritedValues(
            String diskKey, String diskPublisher, @Nullable String inheritedPublisher, @TempDir Path tempDir) throws Exception {
        Path path = tempDir.resolve("library.bib");
        String original = """
                @proceedings{parent,
                  title = {Conference},
                  year = {2026},
                  publisher = {Old publisher}
                }
                @xdata{other,
                  location = {Berlin}
                }
                @inproceedings{crossrefChild,
                  crossref = {parent}
                }
                @inproceedings{xdataChild,
                  xdata = {other, parent}
                }
                """;
        Files.writeString(path, original);
        GuiPreferences preferences = mock(GuiPreferences.class, RETURNS_DEEP_STUBS);
        BibDatabaseContext context = OpenDatabase.loadDatabase(path, preferences.getImportFormatPreferences(),
                new DummyFileUpdateMonitor()).getDatabaseContext();
        BibDatabase database = context.getDatabase();
        BibEntry crossrefChild = database.getEntryByCitationKey("crossrefChild").orElseThrow();
        BibEntry xdataChild = database.getEntryByCitationKey("xdataChild").orElseThrow();
        assertEquals(Optional.of("Old publisher"), crossrefChild.getResolvedFieldOrAlias(StandardField.PUBLISHER, database));
        assertEquals(Optional.of("Old publisher"), xdataChild.getResolvedFieldOrAlias(StandardField.PUBLISHER, database));

        DialogService dialogService = mock(DialogService.class);
        BibEntryTypesManager entryTypesManager = new BibEntryTypesManager();
        JabRefUndoManager undoManager = new JabRefUndoManager();
        LibraryTab libraryTab = mock(LibraryTab.class);
        StateManager stateManager = mock(StateManager.class);
        NativeDesktop nativeDesktop = mock(NativeDesktop.class);
        DatabaseChangeMonitor monitor = new DatabaseChangeMonitor(
                context, mock(FileUpdateMonitor.class), mock(TaskExecutor.class), dialogService,
                preferences, entryTypesManager, undoManager, stateManager, libraryTab, nativeDesktop);
        ChangeScanner scanner = new ChangeScanner(context, dialogService, preferences, entryTypesManager, stateManager, nativeDesktop);

        Files.writeString(path, original.replace("@proceedings{parent,", "@proceedings{" + diskKey + ",")
                                        .replace("Old publisher", diskPublisher));
        List<DatabaseChange> changes = scanner.scanForChanges();
        assertEquals(1, changes.size());
        EntryChange parentChange = assertInstanceOf(EntryChange.class, changes.getFirst());
        ExternalChangesResolverViewModel resolver = new ExternalChangesResolverViewModel(changes);
        resolver.selectedChangeProperty().set(parentChange);
        resolver.acceptChange();
        monitor.applyResolvedChanges(resolver.getResolvedChanges(), resolver.resolvedChangesMatchDisk(), null);

        verify(libraryTab).resetChangedProperties(null);
        assertEquals(Optional.of(diskPublisher), database.getEntryByCitationKey(diskKey).orElseThrow().getField(StandardField.PUBLISHER));
        assertEquals(Optional.of("parent"), crossrefChild.getField(StandardField.CROSSREF));
        assertEquals(Optional.of("other, parent"), xdataChild.getField(StandardField.XDATA));
        assertEquals(Optional.ofNullable(inheritedPublisher), crossrefChild.getResolvedFieldOrAlias(StandardField.PUBLISHER, database));
        assertEquals(Optional.ofNullable(inheritedPublisher), xdataChild.getResolvedFieldOrAlias(StandardField.PUBLISHER, database));
        assertEquals(List.of(), scanner.scanForChanges());

        undoManager.undo().orElseThrow();
        assertEquals(Optional.of("parent"), crossrefChild.getField(StandardField.CROSSREF));
        assertEquals(Optional.of("other, parent"), xdataChild.getField(StandardField.XDATA));
        assertEquals(Optional.of("Old publisher"), crossrefChild.getResolvedFieldOrAlias(StandardField.PUBLISHER, database));
        assertEquals(Optional.of("Old publisher"), xdataChild.getResolvedFieldOrAlias(StandardField.PUBLISHER, database));

        undoManager.redo().orElseThrow();
        assertEquals(List.of(), scanner.scanForChanges());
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

        monitor.notifyExternalChanges(List.of(firstChange), snapshot(monitoredPath));
        monitor.notifyExternalChanges(List.of(secondChange), snapshot(monitoredPath));

        assertEquals(1, fileNotifications.getNotifications().size());
    }

    // [utest->req~ux.external-library-changes.current-review~1]
    // [utest->req~ux.external-library-changes.comparison-state~1]
    @Test
    void completingAnOldReviewLeavesTheNewComparisonQueued(@TempDir Path tempDir) throws IOException {
        ReviewFixture fixture = createReviewFixture(tempDir.resolve("library.bib"));
        fixture.write("First disk edit");
        fixture.monitor().fileUpdated();
        fixture.executor().runNext();
        FileSnapshot firstState = snapshot(fixture.path());
        DatabaseChange oldChange = fixture.comparisons().getFirst().getFirst();
        oldChange.accept();

        fixture.write("Second disk edit arrives");
        fixture.monitor().fileUpdated();
        assertTrue(fixture.monitor().applyReview(List.of(oldChange), true, firstState));

        assertEquals(Optional.of("Original"), fixture.entry().getField(StandardField.TITLE));
        verify(fixture.libraryTab(), never()).resetChangedProperties(nullable(FileSnapshot.class));
        verify(fixture.dialogService()).notify("No changes were applied because the file was changed again in the meantime.");
        fixture.executor().runNext();
        EntryChange latestChange = assertInstanceOf(EntryChange.class, fixture.comparisons().getLast().getFirst());
        assertEquals(Optional.of("Second disk edit arrives"), latestChange.getNewEntry().getField(StandardField.TITLE));
        assertEquals(1, fixture.notifications().getNotifications().size());
    }

    // [utest->req~ux.external-library-changes.comparison-state~1]
    @Test
    void reviewRemainsAvailableWhenItFinishesDuringASave(@TempDir Path tempDir) throws IOException {
        ReviewFixture fixture = createReviewFixture(tempDir.resolve("library.bib"));
        fixture.write("Disk edit");
        fixture.monitor().fileUpdated();
        fixture.executor().runNext();
        DatabaseChange change = fixture.comparisons().getFirst().getFirst();
        change.accept();
        FileSnapshot diskState = snapshot(fixture.path());

        fixture.monitor().suspendChangeDetection();
        assertFalse(fixture.monitor().applyReview(List.of(change), false, diskState));
        assertEquals(Optional.of("Original"), fixture.entry().getField(StandardField.TITLE));
        assertEquals(1, fixture.notifications().getNotifications().size());

        fixture.monitor().resumeChangeDetection();
        assertTrue(fixture.monitor().applyReview(List.of(change), false, diskState));
        assertEquals(Optional.of(diskState), fixture.monitor().getAutosaveFileState());
    }

    @Test
    void dismissingChangesDuringASaveAcknowledgesTheReviewedFileVersion(@TempDir Path tempDir) throws IOException {
        ReviewFixture fixture = createReviewFixture(tempDir.resolve("library.bib"));
        fixture.write("Disk edit");
        fixture.monitor().fileUpdated();
        fixture.executor().runNext();
        Notifications.FileNotification notification = fixture.notifications().getNotifications().getFirst();

        fixture.monitor().suspendChangeDetection();
        assertEquals(OnClickBehaviour.REMOVE, notification.getActions().getFirst().getOnAction().call(notification));
        notification.remove();
        fixture.monitor().resumeChangeDetection();

        assertEquals(Optional.of(snapshot(fixture.path())), fixture.monitor().getAutosaveFileState());
        assertEquals(0, fixture.executor().pending.size());
    }

    @Test
    void closingANotificationLeavesItsChangesAvailableToReviewAgain(@TempDir Path tempDir) throws IOException {
        ReviewFixture fixture = createReviewFixture(tempDir.resolve("library.bib"));
        FileSnapshot originalState = snapshot(fixture.path());
        fixture.write("Disk edit");
        fixture.monitor().fileUpdated();
        fixture.executor().runNext();

        fixture.notifications().getNotifications().clear();
        assertEquals(Optional.of(originalState), fixture.monitor().getAutosaveFileState());
        fixture.monitor().suspendChangeDetection();
        fixture.monitor().resumeChangeDetection();
        fixture.executor().runNext();

        assertEquals(1, fixture.notifications().getNotifications().size());
        assertEquals(2, fixture.comparisons().size());
        assertEquals(Optional.of(originalState), fixture.monitor().getAutosaveFileState());
    }

    // [utest->req~ux.external-library-changes.current-review~1]
    @Test
    void changesOverwrittenByAnOwnSaveCanStillBeAccepted(@TempDir Path tempDir) throws IOException {
        ReviewFixture fixture = createReviewFixture(tempDir.resolve("library.bib"));
        fixture.write("Disk edit");
        fixture.monitor().fileUpdated();
        fixture.executor().runNext();
        FileSnapshot reviewedState = snapshot(fixture.path());
        DatabaseChange change = fixture.comparisons().getFirst().getFirst();
        change.accept();

        assertEquals(Optional.of(reviewedState), fixture.monitor().suspendChangeDetection());
        fixture.write("Original");
        FileSnapshot savedState = snapshot(fixture.path());
        fixture.monitor().markConsistentWithDisk(savedState);
        fixture.undoManager().markUnchanged();
        fixture.monitor().resumeChangeDetection();
        assertTrue(fixture.monitor().applyReview(List.of(change), true, reviewedState));

        assertEquals(Optional.of("Disk edit"), fixture.entry().getField(StandardField.TITLE));
        assertTrue(fixture.undoManager().hasChanged());
        assertEquals(Optional.of(savedState), fixture.monitor().getAutosaveFileState());
    }

    // [utest->req~ux.external-library-changes.current-review~1]
    @Test
    void reviewOfOverwrittenChangesKeepsOnlyTheConflictingEditForRetry(@TempDir Path tempDir) throws IOException {
        ReviewFixture fixture = createReviewFixture(tempDir.resolve("library.bib"));
        Files.writeString(fixture.path(), bibFile("External edit") + "\n@article{Added, title = {External addition}}");
        fixture.monitor().fileUpdated();
        fixture.executor().runNext();
        FileSnapshot reviewedState = snapshot(fixture.path());
        List<DatabaseChange> changes = fixture.comparisons().getFirst();
        DatabaseChangeMonitor.ExternalLibraryChangeNotification notification = assertInstanceOf(
                DatabaseChangeMonitor.ExternalLibraryChangeNotification.class, fixture.notifications().getNotifications().getFirst());

        assertEquals(Optional.of(reviewedState), fixture.monitor().suspendChangeDetection());
        fixture.write("Original");
        fixture.monitor().markConsistentWithDisk(snapshot(fixture.path()));
        fixture.monitor().resumeChangeDetection();
        fixture.entry().setField(StandardField.TITLE, "Later local edit");
        changes.forEach(DatabaseChange::accept);

        assertEquals(OnClickBehaviour.NONE, notification.completeReview(changes, true, reviewedState));

        assertEquals(Optional.of("Later local edit"), fixture.entry().getField(StandardField.TITLE));
        assertEquals(List.of("Added", "Key"), fixture.context().getEntries().stream()
                                                     .flatMap(entry -> entry.getCitationKey().stream()).sorted().toList());
        verify(fixture.dialogService()).notify("Some changes could not be applied because the library was changed in the meantime.");
        List<DatabaseChange> pending = notification.getPendingChanges();
        assertEquals(1, pending.size());
        EntryChange pendingChange = assertInstanceOf(EntryChange.class, pending.getFirst());
        assertEquals(Optional.of("Later local edit"), pendingChange.getOldEntry().getField(StandardField.TITLE));
        assertEquals(Optional.of("External edit"), pendingChange.getNewEntry().getField(StandardField.TITLE));
        assertFalse(pendingChange.isAccepted());

        pendingChange.accept();
        assertEquals(OnClickBehaviour.REMOVE, notification.completeReview(pending, true, reviewedState));

        assertEquals(Optional.of("External edit"), fixture.entry().getField(StandardField.TITLE));
    }

    // [utest->req~ux.external-library-changes.current-review~1]
    @Test
    void reviewOfOverwrittenChangesKeepsAnAdditionThatFailedToApply(@TempDir Path tempDir) throws IOException {
        ReviewFixture fixture = createReviewFixture(tempDir.resolve("library.bib"));
        Files.writeString(fixture.path(), "@string{alias = {External string}}\n" + bibFile("Original"));
        fixture.monitor().fileUpdated();
        fixture.executor().runNext();
        FileSnapshot reviewedState = snapshot(fixture.path());
        DatabaseChange change = fixture.comparisons().getFirst().getFirst();
        DatabaseChangeMonitor.ExternalLibraryChangeNotification notification = assertInstanceOf(
                DatabaseChangeMonitor.ExternalLibraryChangeNotification.class, fixture.notifications().getNotifications().getFirst());

        assertEquals(Optional.of(reviewedState), fixture.monitor().suspendChangeDetection());
        fixture.write("Original");
        fixture.monitor().markConsistentWithDisk(snapshot(fixture.path()));
        fixture.monitor().resumeChangeDetection();
        fixture.context().getDatabase().addString(new BibtexString("alias", "Local string"));
        change.accept();

        assertEquals(OnClickBehaviour.NONE, notification.completeReview(List.of(change), true, reviewedState));

        assertEquals(Optional.of("Local string"), fixture.context().getDatabase().getStringByName("alias").map(BibtexString::getContent));
        BibTexStringAdd pendingChange = assertInstanceOf(BibTexStringAdd.class, notification.getPendingChanges().getFirst());
        assertEquals("External string", pendingChange.getAddedString().getContent());
    }

    // [utest->req~ux.external-library-changes.current-review~1]
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void manualSaveOverNewerExternalVersionDoesNotReviveOldReview(boolean watcherSawNewerVersion, @TempDir Path tempDir) throws IOException {
        ReviewFixture fixture = createReviewFixture(tempDir.resolve("library.bib"));
        fixture.write("First disk edit");
        fixture.monitor().fileUpdated();
        fixture.executor().runNext();
        FileSnapshot reviewedState = snapshot(fixture.path());
        DatabaseChange oldChange = fixture.comparisons().getFirst().getFirst();
        oldChange.accept();

        fixture.write("Second disk edit arrives");
        if (watcherSawNewerVersion) {
            fixture.monitor().fileUpdated();
        }
        assertEquals(Optional.empty(), fixture.monitor().suspendChangeDetection());
        fixture.write("Original");
        fixture.monitor().markConsistentWithDisk(snapshot(fixture.path()));
        fixture.monitor().resumeChangeDetection();

        assertTrue(fixture.monitor().applyReview(List.of(oldChange), true, reviewedState));

        assertEquals(Optional.of("Original"), fixture.entry().getField(StandardField.TITLE));
        assertFalse(fixture.undoManager().hasChanged());
        verify(fixture.dialogService()).notify("No changes were applied because the file was changed again in the meantime.");
    }

    // [utest->req~ux.external-library-changes.current-review~1]
    @Test
    void rejectingAllOverwrittenChangesKeepsLibraryClean(@TempDir Path tempDir) throws IOException {
        ReviewFixture fixture = createReviewFixture(tempDir.resolve("library.bib"));
        fixture.write("Disk edit");
        fixture.monitor().fileUpdated();
        fixture.executor().runNext();
        FileSnapshot reviewedState = snapshot(fixture.path());
        DatabaseChange rejectedChange = fixture.comparisons().getFirst().getFirst();
        rejectedChange.setAccepted(false);

        assertEquals(Optional.of(reviewedState), fixture.monitor().suspendChangeDetection());
        fixture.write("Original");
        fixture.monitor().markConsistentWithDisk(snapshot(fixture.path()));
        fixture.undoManager().markUnchanged();
        fixture.monitor().resumeChangeDetection();

        assertTrue(fixture.monitor().applyReview(List.of(rejectedChange), false, reviewedState));

        assertEquals(Optional.of("Original"), fixture.entry().getField(StandardField.TITLE));
        assertFalse(fixture.undoManager().hasChanged());
        verify(fixture.dialogService(), never()).notify("No changes were applied because the file was changed again in the meantime.");
    }

    // [utest->req~ux.external-library-changes.current-review~1]
    @Test
    void unregisteringWithdrawsTheReviewThatCouldNotBeAppliedAnymore(@TempDir Path tempDir) throws IOException {
        ReviewFixture fixture = createReviewFixture(tempDir.resolve("library.bib"));
        fixture.write("Disk edit");
        fixture.monitor().fileUpdated();
        fixture.executor().runNext();
        assertEquals(1, fixture.notifications().getNotifications().size());

        fixture.monitor().unregister();
        JavaFxExtension.awaitEvents();

        assertEquals(List.of(), fixture.notifications().getNotifications());
    }

    /// The tab can be closed while a save is still running.
    // [utest->req~ux.external-library-changes.comparison-state~1]
    @Test
    void saveFinishingAfterUnregisteringDoesNotResumeMonitoring(@TempDir Path tempDir) throws IOException {
        ReviewFixture fixture = createReviewFixture(tempDir.resolve("library.bib"));
        fixture.monitor().suspendChangeDetection();
        fixture.monitor().unregister();

        fixture.monitor().markConsistentWithDisk(snapshot(fixture.path()));
        fixture.write("Disk edit");
        fixture.monitor().resumeChangeDetection();
        fixture.monitor().fileUpdated();

        assertEquals(0, fixture.executor().pending.size());
    }

    // [utest->req~ux.external-library-changes.later-edits~1]
    // [utest->req~ux.external-library-changes.comparison-state~1]
    @Test
    void comparisonStartedBeforeAnEditIsReplacedByTheLaterOneOfTheSameFileVersion(@TempDir Path tempDir) throws IOException {
        ReviewFixture fixture = createReviewFixture(tempDir.resolve("library.bib"));
        fixture.write("Disk edit");
        fixture.monitor().fileUpdated();
        fixture.monitor().markConsistentWithDisk(null);
        fixture.undoManager().markChanged();
        fixture.monitor().fileUpdated();

        fixture.executor().runNext();
        assertEquals(List.of(), fixture.comparisons());
        fixture.executor().runNext();
        assertEquals(1, fixture.comparisons().size());
    }

    // [utest->req~ux.external-library-changes.comparison-state~1]
    @Test
    void supersededScanCannotPublishAResultForTheSameFileAndHistory(@TempDir Path tempDir) throws IOException {
        ReviewFixture fixture = createReviewFixture(tempDir.resolve("library.bib"));
        fixture.write("Disk edit");
        fixture.monitor().fileUpdated();

        fixture.monitor().suspendChangeDetection();
        fixture.monitor().markConsistentWithDisk(null);
        fixture.monitor().resumeChangeDetection();

        assertEquals(2, fixture.executor().pending.size());
        fixture.executor().runNext();
        assertEquals(List.of(), fixture.comparisons());
        assertEquals(List.of(), fixture.notifications().getNotifications());

        fixture.executor().runNext();
        assertEquals(1, fixture.comparisons().size());
        EntryChange change = assertInstanceOf(EntryChange.class, fixture.comparisons().getFirst().getFirst());
        assertEquals(Optional.of("Disk edit"), change.getNewEntry().getField(StandardField.TITLE));
    }

    // [utest->req~ux.external-library-changes.retry-unverified-scan~1]
    @Test
    void recheckDueDuringASaveDoesNotPreventLaterRechecks(@TempDir Path tempDir) throws IOException {
        ReviewFixture fixture = createReviewFixture(tempDir.resolve("library.bib"));
        fixture.write("Disk edit");
        fixture.monitor().fileUpdated();
        fixture.write("Another disk edit");
        fixture.executor().runNext();
        assertEquals(1, fixture.executor().pending.size());

        fixture.monitor().suspendChangeDetection();
        fixture.executor().runNext();
        assertEquals(0, fixture.executor().pending.size());
        fixture.monitor().resumeChangeDetection();
        fixture.executor().runNext();

        assertEquals(1, fixture.comparisons().size());
    }

    // [utest->req~ux.external-library-changes.retry-unverified-scan~1]
    @Test
    void scanInvalidatedByAnotherWriteIsRetriedWithoutAnotherWatcherEvent(@TempDir Path tempDir) throws IOException {
        ReviewFixture fixture = createReviewFixture(tempDir.resolve("library.bib"));
        fixture.write("First disk edit");
        fixture.monitor().fileUpdated();
        fixture.write("Second disk edit arrives");

        fixture.executor().runNext();
        assertEquals(List.of(), fixture.comparisons());
        fixture.executor().runNext();
        fixture.executor().runNext();

        EntryChange change = assertInstanceOf(EntryChange.class, fixture.comparisons().getFirst().getFirst());
        assertEquals(Optional.of("Second disk edit arrives"), change.getNewEntry().getField(StandardField.TITLE));
    }

    // [utest->req~ux.external-library-changes.retry-unverified-scan~1]
    // [utest->req~ux.external-library-changes.comparison-state~1]
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void oldRecheckCompletionLeavesNewerRecheckQueued(boolean olderRecheckFails, @TempDir Path tempDir) throws IOException {
        ReviewFixture fixture = createReviewFixture(tempDir.resolve("library.bib"));
        fixture.write("First disk edit");
        fixture.monitor().fileUpdated();
        fixture.write("Second disk edit arrives");
        fixture.executor().runNext();

        fixture.monitor().fileUpdated();
        fixture.write("A third disk edit arrives");
        fixture.executor().runLatest();

        assertEquals(2, fixture.executor().pending.size());
        if (olderRecheckFails) {
            fixture.executor().failNext(new IOException("Outdated file recheck failed"));
        } else {
            fixture.executor().runNext();
        }
        assertEquals(1, fixture.executor().pending.size());
        assertEquals(List.of(), fixture.notifications().getNotifications());

        fixture.executor().runNext();
        fixture.executor().runNext();

        EntryChange change = assertInstanceOf(EntryChange.class, fixture.comparisons().getFirst().getFirst());
        assertEquals(Optional.of("A third disk edit arrives"), change.getNewEntry().getField(StandardField.TITLE));
    }

    // [utest->req~jabgui.autosaveandbackup.report-unreadable-external-file~1]
    @Test
    void missingFileIsReportedOnceAndIsNotReparsedOnEverySaveAttempt(@TempDir Path tempDir) throws IOException {
        ReviewFixture fixture = createReviewFixture(tempDir.resolve("library.bib"));
        FileSnapshot originalState = snapshot(fixture.path());
        Files.delete(fixture.path());
        fixture.monitor().fileUpdated();
        fixture.executor().runNext();

        fixture.monitor().suspendChangeDetection();
        fixture.monitor().resumeChangeDetection();

        assertEquals(0, fixture.executor().pending.size());
        assertEquals(Optional.of(originalState), fixture.monitor().getAutosaveFileState());
        assertEquals(List.of("Could not read file."), fixture.notifications().getNotifications().stream()
                                                             .map(Notifications.FileNotification::getTitle).toList());

        fixture.write("Restored file");
        fixture.monitor().fileUpdated();
        fixture.executor().runNext();
        JavaFxExtension.awaitEvents();
        assertEquals(List.of("External changes detected"), fixture.notifications().getNotifications().stream()
                                                                  .map(Notifications.FileNotification::getTitle).toList());
        EntryChange restoredChange = assertInstanceOf(EntryChange.class, fixture.comparisons().getFirst().getFirst());
        assertEquals(Optional.of("Restored file"), restoredChange.getNewEntry().getField(StandardField.TITLE));
    }

    // [utest->req~ux.external-library-changes.refused-changes~1]
    @Test
    void refusedChangesAreComparedAgainAfterTheReviewedNotificationIsRemoved(@TempDir Path tempDir) throws IOException {
        ReviewFixture fixture = createReviewFixture(tempDir.resolve("library.bib"));
        fixture.write("Disk edit");
        fixture.monitor().fileUpdated();
        fixture.executor().runNext();
        DatabaseChange change = fixture.comparisons().getFirst().getFirst();
        change.accept();
        fixture.entry().setField(StandardField.TITLE, "Local edit");
        DatabaseChangeMonitor.ExternalLibraryChangeNotification notification = assertInstanceOf(
                DatabaseChangeMonitor.ExternalLibraryChangeNotification.class, fixture.notifications().getNotifications().getFirst());

        assertEquals(OnClickBehaviour.REMOVE, notification.completeReview(List.of(change), true, snapshot(fixture.path())));
        notification.remove();
        fixture.executor().runNext();

        EntryChange remainingChange = assertInstanceOf(EntryChange.class, fixture.comparisons().getLast().getFirst());
        assertEquals(2, fixture.comparisons().size());
        assertEquals(Optional.of("Local edit"), remainingChange.getOldEntry().getField(StandardField.TITLE));
        assertEquals(Optional.of("Disk edit"), remainingChange.getNewEntry().getField(StandardField.TITLE));
        assertEquals(1, fixture.notifications().getNotifications().size());
    }

    // [utest->req~ux.external-library-changes.later-edits~1]
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void editMadeAfterTheComparisonStartedKeepsTheLibraryMarkedAsChanged(boolean comparisonFinished, @TempDir Path tempDir) throws IOException {
        ReviewFixture fixture = createReviewFixture(tempDir.resolve("library.bib"));
        BibEntry entryAddedLater = new BibEntry().withCitationKey("Later");
        UndoableInsertEntries laterEdit = new UndoableInsertEntries(fixture.context().getDatabase(), entryAddedLater);
        fixture.write("Disk edit");
        fixture.monitor().fileUpdated();
        if (comparisonFinished) {
            fixture.executor().runNext();
            fixture.undoManager().applyEdit(laterEdit);
        } else {
            fixture.undoManager().applyEdit(laterEdit);
            fixture.executor().runNext();
        }
        List<DatabaseChange> changes = fixture.comparisons().getFirst();
        changes.stream().filter(EntryChange.class::isInstance).forEach(DatabaseChange::accept);
        FileSnapshot diskState = snapshot(fixture.path());

        assertTrue(fixture.monitor().applyReview(changes, true, diskState));

        assertEquals(List.of("Key", "Later"), fixture.context().getEntries().stream()
                                                     .flatMap(entry -> entry.getCitationKey().stream()).sorted().toList());
        assertTrue(fixture.undoManager().hasChanged());
        verify(fixture.libraryTab(), never()).resetChangedProperties(nullable(FileSnapshot.class));
        assertEquals(Optional.of(diskState), fixture.monitor().getAutosaveFileState());
    }

    @Test
    void acceptingAllChangesMarksALibraryWithoutLaterEditsAsSaved(@TempDir Path tempDir) throws IOException {
        ReviewFixture fixture = createReviewFixture(tempDir.resolve("library.bib"));
        fixture.undoManager().applyEdit(new UndoableFieldChange(fixture.entry(), StandardField.TITLE, "Original", "Edit before the comparison"));
        fixture.write("Disk edit");
        fixture.monitor().fileUpdated();
        fixture.executor().runNext();
        List<DatabaseChange> changes = fixture.comparisons().getFirst();
        changes.forEach(DatabaseChange::accept);
        FileSnapshot diskState = snapshot(fixture.path());

        assertTrue(fixture.monitor().applyReview(changes, true, diskState));

        assertEquals(Optional.of("Disk edit"), fixture.entry().getField(StandardField.TITLE));
        verify(fixture.libraryTab()).resetChangedProperties(diskState);
    }

    // [utest->req~jabgui.autosaveandbackup.preserve-external-edits~1]
    @Test
    void editMadeBeforeTheMonitorWasInstalledIsComparedAndNotAuthorizedForAutosave(@TempDir Path tempDir) throws IOException {
        Path path = tempDir.resolve("library.bib");
        Files.writeString(path, bibFile("Original"));
        FileSnapshot loadedState = snapshot(path);
        Files.writeString(path, bibFile("Edited while a dialog was open"));
        TaskExecutor taskExecutor = mock(TaskExecutor.class);
        DatabaseChangeMonitor monitor = createMonitor(path, mock(FileUpdateMonitor.class), taskExecutor, loadedState);

        assertEquals(Optional.of(loadedState), monitor.getAutosaveFileState());
        verify(taskExecutor).execute(any(BackgroundTask.class));
    }

    // [utest->req~jabgui.autosaveandbackup.preserve-external-edits~1]
    @Test
    void fileUpdateWhileRegisteringTheMonitorStartsOnlyOneComparison(@TempDir Path tempDir) throws IOException {
        Path path = tempDir.resolve("library.bib");
        Files.writeString(path, bibFile("Original"));
        FileSnapshot loadedState = snapshot(path);
        Files.writeString(path, bibFile("Edited during monitor installation"));
        FileUpdateMonitor fileUpdateMonitor = mock(FileUpdateMonitor.class);
        doAnswer(invocation -> {
            invocation.getArgument(1, FileUpdateListener.class).fileUpdated();
            return null;
        }).when(fileUpdateMonitor).addListenerForFile(eq(path), any(FileUpdateListener.class));
        TaskExecutor taskExecutor = mock(TaskExecutor.class);

        DatabaseChangeMonitor monitor = createMonitor(path, fileUpdateMonitor, taskExecutor, loadedState);

        assertEquals(Optional.of(loadedState), monitor.getAutosaveFileState());
        verify(taskExecutor).execute(any(BackgroundTask.class));
    }

    // [utest->req~jabgui.autosaveandbackup.preserve-external-edits~1]
    @Test
    void libraryLoadedFromAnUnknownFileStateIsComparedBeforeAutosaveIsAuthorized(@TempDir Path tempDir) throws IOException {
        Path path = tempDir.resolve("library.bib");
        Files.writeString(path, bibFile("Original"));
        ReviewFixture fixture = createReviewFixture(path, null);

        assertEquals(Optional.empty(), fixture.monitor().getAutosaveFileState());
        fixture.executor().runNext();
        assertEquals(List.of(), fixture.comparisons());
        assertEquals(Optional.of(snapshot(fixture.path())), fixture.monitor().getAutosaveFileState());
    }

    // [utest->req~jabgui.autosaveandbackup.report-unreadable-external-file~1]
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void unreadableFileMessageDisappearsAfterSavingOrClosing(boolean saved, @TempDir Path tempDir) throws IOException {
        ReviewFixture fixture = createReviewFixture(tempDir.resolve("library.bib"));
        Files.delete(fixture.path());
        fixture.monitor().fileUpdated();
        fixture.executor().runNext();
        assertEquals(1, fixture.notifications().getNotifications().size());

        if (saved) {
            fixture.write("Saved again");
            fixture.monitor().markConsistentWithDisk(snapshot(fixture.path()));
        } else {
            fixture.monitor().unregister();
        }
        JavaFxExtension.awaitEvents();

        assertEquals(List.of(), fixture.notifications().getNotifications());
    }

    // [utest->req~ux.external-library-changes.retry-unverified-scan~1]
    // [utest->req~ux.external-library-changes.comparison-state~1]
    @Test
    void failedRecheckIsReportedAndDoesNotBlockLaterRechecks(@TempDir Path tempDir) throws IOException {
        ReviewFixture fixture = createReviewFixture(tempDir.resolve("library.bib"));
        fixture.write("First disk edit");
        fixture.monitor().fileUpdated();
        fixture.write("Second disk edit arrives");
        fixture.executor().runNext();

        fixture.executor().failNext(new IOException("File attributes are unavailable"));

        assertEquals(List.of("Could not read file."), fixture.notifications().getNotifications().stream()
                                                             .map(Notifications.FileNotification::getTitle).toList());
        fixture.monitor().fileUpdated();
        fixture.write("Third disk edit arrives even later");
        fixture.executor().runNext();
        assertEquals(1, fixture.executor().pending.size());
    }

    @ParameterizedTest
    @CsvSource(textBlock = """
            true,  JabRef could not check %s for external changes. Autosave will wait. Check the file or save the library to a different file.
            false, JabRef could not check %s for external changes. Check the file or save the library to a different file.
            """)
    void unreadableFileMentionsAutosaveOnlyIfItIsEnabled(boolean autosaveEnabled, String expectedMessage, @TempDir Path tempDir) throws IOException {
        ReviewFixture fixture = createReviewFixture(tempDir.resolve("library.bib"));
        when(fixture.libraryTab().isAutosaveEnabled()).thenReturn(autosaveEnabled);
        Files.delete(fixture.path());

        fixture.monitor().fileUpdated();
        fixture.executor().runNext();

        assertEquals(List.of(expectedMessage.formatted(fixture.path())), fixture.notifications().getNotifications().stream()
                                                                                .map(Notifications.FileNotification::getSummary).toList());
    }

    private static FileSnapshot snapshot(Path path) {
        return Optional.ofNullable(FileSnapshot.read(path)).orElseThrow();
    }

    private ReviewFixture createReviewFixture(Path path) throws IOException {
        Files.writeString(path, bibFile("Original"));
        return createReviewFixture(path, snapshot(path));
    }

    private ReviewFixture createReviewFixture(Path path, @Nullable FileSnapshot loadedState) throws IOException {
        GuiPreferences preferences = mock(GuiPreferences.class, RETURNS_DEEP_STUBS);
        BibDatabaseContext context = OpenDatabase.loadDatabase(path, preferences.getImportFormatPreferences(),
                new DummyFileUpdateMonitor()).getDatabaseContext();
        LibraryTab libraryTab = mock(LibraryTab.class);
        DialogService dialogService = mock(DialogService.class);
        NotificationGroup<Path, Notifications.FileNotification> notifications = new NotificationGroup<>("Files");
        doAnswer(invocation -> {
            notifications.getNotifications().add(invocation.getArgument(0, Notifications.FileNotification.class));
            return null;
        }).when(dialogService).notify(any(Notifications.FileNotification.class));

        QueuedTaskExecutor executor = new QueuedTaskExecutor();
        JabRefUndoManager undoManager = new JabRefUndoManager();
        DatabaseChangeMonitor monitor = new DatabaseChangeMonitor(
                context, mock(FileUpdateMonitor.class), executor, dialogService,
                preferences, new BibEntryTypesManager(), undoManager,
                mock(StateManager.class), libraryTab, mock(NativeDesktop.class), loadedState);
        List<List<DatabaseChange>> comparisons = new ArrayList<>();
        monitor.addListener(comparisons::add);
        return new ReviewFixture(path, libraryTab, executor, monitor, notifications, comparisons, context, undoManager, dialogService);
    }

    private static String bibFile(String title) {
        return "@article{Key, author = {Ada Example}, title = {%s}, year = {2020}}".formatted(title);
    }

    @NullMarked
    private record ReviewFixture(Path path, LibraryTab libraryTab, QueuedTaskExecutor executor,
                                 DatabaseChangeMonitor monitor, NotificationGroup<Path, Notifications.FileNotification> notifications,
                                 List<List<DatabaseChange>> comparisons, BibDatabaseContext context, JabRefUndoManager undoManager,
                                 DialogService dialogService) {
        BibEntry entry() {
            return context.getEntries().getFirst();
        }

        void write(String title) throws IOException {
            Files.writeString(path, bibFile(title));
        }
    }

    @NullMarked
    private static final class QueuedTaskExecutor extends CurrentThreadTaskExecutor {
        private final Deque<BackgroundTask<?>> pending = new ArrayDeque<>();

        @Override
        public <V> Future<V> execute(BackgroundTask<V> task) {
            pending.addLast(task);
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public <V> Future<?> schedule(BackgroundTask<V> task, long delay, TimeUnit unit) {
            return execute(task);
        }

        void runNext() {
            super.execute(pending.removeFirst());
        }

        void runLatest() {
            super.execute(pending.removeLast());
        }

        void failNext(Exception exception) {
            pending.removeFirst().getOnException().accept(exception);
        }
    }
}
