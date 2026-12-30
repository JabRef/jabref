package org.jabref.gui.collab;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;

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
import org.jabref.logic.citationkeypattern.GlobalCitationKeyPatterns;
import org.jabref.logic.exporter.GroupSerializer;
import org.jabref.logic.exporter.MetaDataSerializer;
import org.jabref.logic.importer.OpenDatabase;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.shared.DatabaseLocation;
import org.jabref.logic.sync.LibraryBaseline;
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
import org.jabref.model.database.BibDatabaseMode;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryTypesManager;
import org.jabref.model.entry.BibtexString;
import org.jabref.model.entry.event.EntriesEventSource;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.types.StandardEntryType;
import org.jabref.model.groups.ExplicitGroup;
import org.jabref.model.groups.GroupHierarchyType;
import org.jabref.model.groups.GroupTreeNode;
import org.jabref.model.metadata.MetaData;
import org.jabref.model.undo.CompoundEdit;
import org.jabref.model.undo.UndoableFieldChange;
import org.jabref.model.undo.UndoableInsertEntries;
import org.jabref.model.undo.UndoableReplaceEntry;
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
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Answers;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(JavaFxExtension.class)
class DatabaseChangeMonitorTest {

    private static final List<String> GROUPS = List.of(
            staticGroup(1, "Books", ""),
            staticGroup(2, "Novels", ""),
            staticGroup(1, "Papers", ""),
            searchGroup("Recent", "year > 2000", ""),
            keywordGroup("Physics", ""));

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
                stateManager(),
                mock(LibraryTab.class),
                mock(NativeDesktop.class));
        monitor.notifyExternalChanges(List.of(), snapshot(library), Map.of());
        assertNotNull(monitor.getActiveNotification());

        monitor.unregister();
        JavaFxExtension.awaitEvents();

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
                stateManager(),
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
                stateManager(),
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
                stateManager(),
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
                stateManager(),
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
                mock(GuiPreferences.class, RETURNS_DEEP_STUBS),
                mock(BibEntryTypesManager.class),
                undoManager,
                stateManager(),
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

    /// Every modification of the entry list updates the main table and the groups, so thousands of them would block the user interface.
    @Test
    void manyDeletedAndAddedEntriesAreAppliedInOneModificationEach() {
        List<BibEntry> keptEntries = numberedEntries("Kept");
        List<BibEntry> deletedEntries = numberedEntries("Deleted");
        List<BibEntry> addedEntries = numberedEntries("Added");
        BibDatabase database = new BibDatabase(Stream.concat(keptEntries.stream(), deletedEntries.stream()).toList());
        BibDatabaseContext databaseContext = new BibDatabaseContext(database);
        List<DatabaseChange> changes = Stream.<DatabaseChange>concat(
                deletedEntries.stream().map(entry -> new EntryDelete(entry, databaseContext, null)),
                addedEntries.stream().map(entry -> new EntryAdd(entry, databaseContext, null))).toList();
        changes.forEach(DatabaseChange::accept);
        List<Integer> sizesAfterModification = new ArrayList<>();
        database.getEntries().addListener((ListChangeListener<BibEntry>) change -> sizesAfterModification.add(change.getList().size()));
        JabRefUndoManager undoManager = new JabRefUndoManager();

        assertTrue(DatabaseChange.applyAcceptedChanges(changes, undoManager));

        assertEquals(Stream.concat(keptEntries.stream(), addedEntries.stream()).toList(), database.getEntries());
        assertEquals(List.of(20, 40), sizesAfterModification);

        undoManager.undo();

        assertEquals(Stream.concat(keptEntries.stream(), deletedEntries.stream()).toList(), database.getEntries());
        assertFalse(undoManager.canUndo());
    }

    private static List<BibEntry> numberedEntries(String prefix) {
        return IntStream.range(0, 20).mapToObj(i -> new BibEntry().withCitationKey(prefix + i)).toList();
    }

    /// On disk, the child links to the key of the first deleted entry. Deleting that entry after changing the child would remove the link.
    @Test
    void deletionsAreNotMovedPastAChangeBetweenThem() {
        BibEntry deletedFirst = new BibEntry().withCitationKey("Parent");
        BibEntry child = new BibEntry().withCitationKey("Child");
        BibEntry deletedLast = new BibEntry().withCitationKey("Last");
        BibEntry childOnDisk = new BibEntry().withCitationKey("Child").withField(StandardField.CROSSREF, "Parent");
        BibDatabase database = new BibDatabase(List.of(deletedFirst, child, deletedLast));
        BibDatabaseContext databaseContext = new BibDatabaseContext(database);
        List<DatabaseChange> changes = List.of(
                new EntryDelete(deletedFirst, databaseContext, null),
                new EntryChange(child, childOnDisk, databaseContext),
                new EntryDelete(deletedLast, databaseContext, null));
        changes.forEach(DatabaseChange::accept);

        assertTrue(DatabaseChange.applyAcceptedChanges(changes, new JabRefUndoManager()));

        assertEquals(List.of(childOnDisk), database.getEntries());
    }

    // [utest->req~ux.external-library-changes.refused-changes~1]
    @Test
    void refusedDeletionDoesNotPreventTheOthersOfItsBatch() {
        List<BibEntry> entries = numberedEntries("Entry");
        BibDatabase database = new BibDatabase(entries);
        BibDatabaseContext databaseContext = new BibDatabaseContext(database);
        List<DatabaseChange> changes = entries.stream().<DatabaseChange>map(entry -> new EntryDelete(entry, databaseContext, null)).toList();
        changes.forEach(DatabaseChange::accept);
        entries.get(5).setField(StandardField.TITLE, "Local title");

        assertFalse(DatabaseChange.applyAcceptedChanges(changes, new JabRefUndoManager()));

        assertEquals(List.of(entries.get(5)), database.getEntries());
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
                stateManager(),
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
        writeLibrary(path, original);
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
        StateManager stateManager = stateManager();
        NativeDesktop nativeDesktop = mock(NativeDesktop.class);
        DatabaseChangeMonitor monitor = new DatabaseChangeMonitor(
                context, mock(FileUpdateMonitor.class), mock(TaskExecutor.class), dialogService,
                preferences, entryTypesManager, undoManager, stateManager, libraryTab, nativeDesktop);
        ChangeScanner scanner = new ChangeScanner(context, dialogService, preferences, entryTypesManager, stateManager, nativeDesktop);

        writeLibrary(path, original.replace("@proceedings{parent,", "@proceedings{" + diskKey + ",")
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
                new BibEntryTypesManager(),
                undoManager,
                stateManager(),
                libraryTab,
                mock(NativeDesktop.class));

        monitor.applyResolvedChanges(List.of(diskChange), true, null);

        assertTrue(undoManager.hasChanged());
        verify(libraryTab, never()).resetChangedProperties(nullable(FileSnapshot.class));
    }

    /// Editing the title on both sides offers a review; the file is then reverted before the review is opened.
    @ParameterizedTest
    @CsvSource({"true", "false"})
    void reviewIsWithdrawnWhenTheFileIsReverted(boolean synchronizing, @TempDir Path tempDir) throws Exception {
        Path path = tempDir.resolve("library.bib");
        String original = "@article{Key,\n  title = {Title}\n}\n";
        writeLibrary(path, original);
        BibDatabaseContext context = loadLibrary(path);
        context.getMetaData().setSynchronizeWithFile(synchronizing);
        DatabaseChangeMonitor monitor = createMonitor(context, mock(LibraryTab.class), new JabRefUndoManager());
        BibEntry entry = context.getDatabase().getEntryByCitationKey("Key").orElseThrow();
        if (synchronizing) {
            entry.setField(StandardField.TITLE, "Memory title");
        }

        writeLibrary(path, original.replace("Title", "Title on disk"));
        monitor.fileUpdated();
        assertNotNull(monitor.getActiveNotification());

        writeLibrary(path, original);
        monitor.fileUpdated();

        assertNull(monitor.getActiveNotification());
    }

    /// The publisher changed on disk only and is merged; the title changed on both sides and needs a review.
    @Test
    void reviewIsPendingUntilItIsRemoved(@TempDir Path tempDir) throws Exception {
        Path path = tempDir.resolve("library.bib");
        writeLibrary(path, "@article{Key,\n  title = {Title}\n}\n");
        BibDatabaseContext context = loadLibrary(path);
        context.getMetaData().setSynchronizeWithFile(true);
        NotificationGroup<Path, Notifications.FileNotification> notifications = new NotificationGroup<>("Files");
        DialogService dialogService = mock(DialogService.class);
        doAnswer(invocation -> notifications.getNotifications().add(invocation.getArgument(0)))
                .when(dialogService).notify(any(Notifications.FileNotification.class));
        DatabaseChangeMonitor monitor = createMonitor(context, mock(LibraryTab.class), new JabRefUndoManager(), dialogService);
        BibEntry entry = context.getDatabase().getEntryByCitationKey("Key").orElseThrow();
        entry.setField(StandardField.TITLE, "Memory title");
        assertFalse(monitor.isReviewPending());

        writeLibrary(path, "@article{Key,\n  title = {Disk title},\n  publisher = {Disk publisher}\n}\n");
        monitor.fileUpdated();

        assertEquals(Optional.of("Disk publisher"), entry.getField(StandardField.PUBLISHER));
        assertTrue(monitor.isReviewPending());

        notifications.getNotifications().clear();

        assertFalse(monitor.isReviewPending());
    }

    /// Saving must be able to tell, also if external changes are not merged automatically.
    @Test
    void reviewIsPendingWithoutAutomaticMergingUntilItIsWithdrawn(@TempDir Path tempDir) throws Exception {
        Path path = tempDir.resolve("library.bib");
        writeLibrary(path, "@article{Key,\n  title = {Title}\n}\n");
        BibDatabaseContext context = loadLibrary(path);
        context.getMetaData().setSynchronizeWithFile(false);
        NotificationGroup<Path, Notifications.FileNotification> notifications = new NotificationGroup<>("Files");
        DialogService dialogService = mock(DialogService.class);
        doAnswer(invocation -> notifications.getNotifications().add(invocation.getArgument(0)))
                .when(dialogService).notify(any(Notifications.FileNotification.class));
        DatabaseChangeMonitor monitor = createMonitor(context, mock(LibraryTab.class), new JabRefUndoManager(), dialogService);
        writeLibrary(path, "@article{Key,\n  title = {Disk title}\n}\n");
        monitor.fileUpdated();
        assertTrue(monitor.isReviewPending());

        notifications.getNotifications().getFirst().remove();

        assertFalse(monitor.isReviewPending());
        assertEquals(List.of(), notifications.getNotifications());
    }

    @Test
    void changeMadeWhileLoadingIsNotRevertedByAnExternalChange(@TempDir Path tempDir) throws Exception {
        Path path = tempDir.resolve("library.bib");
        String original = "@article{Key,\n  title = {Title},\n  year = {2020}\n}\n";
        writeLibrary(path, original);
        BibDatabaseContext context = loadLibrary(path);
        context.getMetaData().setSynchronizeWithFile(true);
        BibEntry entry = context.getDatabase().getEntryByCitationKey("Key").orElseThrow();
        entry.setField(StandardField.TITLE, "Migrated title");
        DatabaseChangeMonitor monitor = createMonitor(context, mock(LibraryTab.class), new JabRefUndoManager());
        monitor.forgetBaseline();

        writeLibrary(path, original.replace("2020", "2021"));
        monitor.fileUpdated();

        assertEquals(Optional.of("Migrated title"), entry.getField(StandardField.TITLE));
        assertNotNull(monitor.getActiveNotification());
    }

    @Test
    void stringTakingOverTheContentOfARemovedStringFollowsLaterExternalChanges(@TempDir Path tempDir) throws Exception {
        Path path = tempDir.resolve("library.bib");
        String original = "@String{alpha = {Alpha Press}}\n@String{beta = {Beta Press}}\n";
        writeLibrary(path, original);
        BibDatabaseContext context = loadLibrary(path);
        context.getMetaData().setSynchronizeWithFile(true);
        LibraryTab libraryTab = mock(LibraryTab.class);
        DatabaseChangeMonitor monitor = createMonitor(context, libraryTab, new JabRefUndoManager());
        doAnswer(_ -> {
            monitor.markConsistentWithDisk(null);
            return null;
        }).when(libraryTab).resetChangedProperties(nullable(FileSnapshot.class));

        writeLibrary(path, "@String{beta = {Alpha Press}}\n");
        monitor.fileUpdated();
        assertNull(monitor.getActiveNotification());

        writeLibrary(path, original);
        monitor.fileUpdated();

        assertEquals(Map.of("alpha", "Alpha Press", "beta", "Beta Press"),
                context.getDatabase().getStringValues().stream().collect(Collectors.toMap(BibtexString::getName, BibtexString::getContent)));
    }

    static Stream<Arguments> externalGroupChangesAreMerged() {
        return Stream.of(
                Arguments.argumentSet("added", List.of(GROUPS.getFirst(), GROUPS.get(1), staticGroup(2, "Poems", ""), GROUPS.get(2), GROUPS.get(3), GROUPS.get(4))),
                Arguments.argumentSet("renamed", List.of(GROUPS.getFirst(), staticGroup(2, "Fiction", ""), GROUPS.get(2), GROUPS.get(3), GROUPS.get(4))),
                Arguments.argumentSet("recolored", List.of(GROUPS.getFirst(), GROUPS.get(1), staticGroup(1, "Papers", "0xff0000ff"), GROUPS.get(3), GROUPS.get(4))),
                Arguments.argumentSet("moved to another parent", List.of(GROUPS.getFirst(), GROUPS.get(2), GROUPS.get(1), GROUPS.get(3), GROUPS.get(4))),
                Arguments.argumentSet("moved to the top level", List.of(GROUPS.getFirst(), staticGroup(1, "Novels", ""), GROUPS.get(2), GROUPS.get(3), GROUPS.get(4))),
                Arguments.argumentSet("reordered", List.of(GROUPS.get(2), GROUPS.get(3), GROUPS.getFirst(), GROUPS.get(1), GROUPS.get(4))),
                Arguments.argumentSet("deleted with subgroup", List.of(GROUPS.get(2), GROUPS.get(3), GROUPS.get(4))),
                Arguments.argumentSet("search query changed", List.of(GROUPS.getFirst(), GROUPS.get(1), GROUPS.get(2), searchGroup("Recent", "year > 2010", ""), GROUPS.get(4))),
                Arguments.argumentSet("search group recolored", List.of(GROUPS.getFirst(), GROUPS.get(1), GROUPS.get(2), searchGroup("Recent", "year > 2000", "0xff0000ff"), GROUPS.get(4))),
                Arguments.argumentSet("keyword group recolored", List.of(GROUPS.getFirst(), GROUPS.get(1), GROUPS.get(2), GROUPS.get(3), keywordGroup("Physics", "0xff0000ff"))));
    }

    @ParameterizedTest
    @MethodSource
    void externalGroupChangesAreMerged(List<String> groupsOnDisk, @TempDir Path tempDir) throws Exception {
        Path path = tempDir.resolve("library.bib");
        writeLibrary(path, libraryWithGroups("Papers", GROUPS));
        BibDatabaseContext context = loadLibrary(path);
        context.getMetaData().setSynchronizeWithFile(true);
        JabRefUndoManager undoManager = new JabRefUndoManager();
        DatabaseChangeMonitor monitor = createMonitor(context, mock(LibraryTab.class), undoManager);
        List<String> groupsBefore = serializedGroups(context);

        writeLibrary(path, libraryWithGroups("Papers", groupsOnDisk));
        monitor.fileUpdated();

        assertNull(monitor.getActiveNotification());
        assertEquals(serializedGroups(loadLibrary(path)), serializedGroups(context));

        undoManager.undo().orElseThrow();
        assertEquals(groupsBefore, serializedGroups(context));
    }

    @Test
    void externallyRenamedGroupKeepsItsEntries(@TempDir Path tempDir) throws Exception {
        Path path = tempDir.resolve("library.bib");
        writeLibrary(path, libraryWithGroups("Papers", GROUPS));
        BibDatabaseContext context = loadLibrary(path);
        context.getMetaData().setSynchronizeWithFile(true);
        DatabaseChangeMonitor monitor = createMonitor(context, mock(LibraryTab.class), new JabRefUndoManager());

        writeLibrary(path, libraryWithGroups("Articles", List.of(GROUPS.getFirst(), GROUPS.get(1), staticGroup(1, "Articles", ""), GROUPS.get(3), GROUPS.get(4))));
        monitor.fileUpdated();

        BibEntry entry = context.getDatabase().getEntryByCitationKey("Key").orElseThrow();
        GroupTreeNode renamedGroup = context.getMetaData().getGroups().orElseThrow().getChildren().get(1);
        assertEquals("Articles", renamedGroup.getName());
        assertEquals(List.of(entry), renamedGroup.findMatches(context.getDatabase()));
    }

    @Test
    void groupsChangedInMemoryAndOnDiskAreOfferedForReview(@TempDir Path tempDir) throws Exception {
        Path path = tempDir.resolve("library.bib");
        writeLibrary(path, libraryWithGroups("Papers", GROUPS));
        BibDatabaseContext context = loadLibrary(path);
        context.getMetaData().setSynchronizeWithFile(true);
        DatabaseChangeMonitor monitor = createMonitor(context, mock(LibraryTab.class), new JabRefUndoManager());
        context.getMetaData().getGroups().orElseThrow().addSubgroup(new ExplicitGroup("Unsaved", GroupHierarchyType.INDEPENDENT, ','));
        List<String> groupsInMemory = serializedGroups(context);

        writeLibrary(path, libraryWithGroups("Papers", GROUPS.subList(2, 4)));
        monitor.fileUpdated();

        assertNotNull(monitor.getActiveNotification());
        assertEquals(groupsInMemory, serializedGroups(context));
    }

    @Test
    void unsavedGroupSurvivesAnExternalEntryChange(@TempDir Path tempDir) throws Exception {
        Path path = tempDir.resolve("library.bib");
        String original = libraryWithGroups("Papers", GROUPS);
        writeLibrary(path, original);
        BibDatabaseContext context = loadLibrary(path);
        context.getMetaData().setSynchronizeWithFile(true);
        DatabaseChangeMonitor monitor = createMonitor(context, mock(LibraryTab.class), new JabRefUndoManager());
        context.getMetaData().getGroups().orElseThrow().addSubgroup(new ExplicitGroup("Unsaved", GroupHierarchyType.INDEPENDENT, ','));
        List<String> groupsInMemory = serializedGroups(context);

        writeLibrary(path, original.replace("2020", "2021"));
        monitor.fileUpdated();

        assertNull(monitor.getActiveNotification());
        assertEquals(groupsInMemory, serializedGroups(context));
        assertEquals(Optional.of("2021"), context.getDatabase().getEntryByCitationKey("Key").orElseThrow().getField(StandardField.YEAR));
    }

    private static String libraryWithGroups(String groupOfEntry, List<String> groups) {
        return """
                @article{Key,
                  title = {Title},
                  year = {2020},
                  groups = {%s},
                }

                @Comment{jabref-meta: grouping:
                0 AllEntriesGroup:;
                %s
                }
                """.formatted(groupOfEntry, String.join("\n", groups));
    }

    private static String staticGroup(int level, String name, String color) {
        return "%d StaticGroup:%s\\;0\\;1\\;%s\\;\\;\\;;".formatted(level, name, color);
    }

    private static String searchGroup(String name, String query, String color) {
        return "1 SearchGroup:%s\\;0\\;%s\\;0\\;0\\;1\\;%s\\;\\;\\;;".formatted(name, query, color);
    }

    private static String keywordGroup(String name, String color) {
        return "1 KeywordGroup:%s\\;0\\;keywords\\;physics\\;0\\;0\\;1\\;%s\\;\\;\\;;".formatted(name, color);
    }

    /// Unlike the equality of groups, the serialization covers details such as the color.
    private static List<String> serializedGroups(BibDatabaseContext context) {
        return new GroupSerializer().serializeTree(context.getMetaData().getGroups().orElseThrow());
    }

    /// A background save holds the lock of the context while it waits for the JavaFX thread. The merge runs on that
    /// thread, so waiting for the lock would freeze JabRef.
    @Test
    void mergeDoesNotWaitForTheLockHeldByASave(@TempDir Path tempDir) throws Exception {
        Path path = tempDir.resolve("library.bib");
        writeLibrary(path, "@article{Key,\n  title = {Title}\n}\n");
        BibDatabaseContext context = loadLibrary(path);
        context.getMetaData().setSynchronizeWithFile(true);
        DatabaseChangeMonitor monitor = createMonitor(context, mock(LibraryTab.class), new JabRefUndoManager());
        writeLibrary(path, "@article{Key,\n  title = {Disk title}\n}\n");

        synchronized (context) {
            // Runs in another thread, which does not own the lock
            assertTimeoutPreemptively(Duration.ofSeconds(20), () -> {
                monitor.fileUpdated();
                monitor.isReviewPending();
                monitor.unregister();
            });
        }

        assertEquals(Optional.of("Disk title"), context.getDatabase().getEntryByCitationKey("Key").orElseThrow().getField(StandardField.TITLE));
    }

    // [utest->req~ux.external-library-changes.after-save~1]
    @ParameterizedTest
    @CsvSource({"true, Title", "false, Disk title"})
    void scanFinishingDuringASaveIsRepeatedUnlessTheSaveSucceeds(boolean saveSucceeds, String expectedTitle, @TempDir Path tempDir) throws Exception {
        Path path = tempDir.resolve("library.bib");
        writeLibrary(path, "@article{Key,\n  title = {Title}\n}\n");
        BibDatabaseContext context = loadLibrary(path);
        context.getMetaData().setSynchronizeWithFile(true);
        QueuedTaskExecutor taskExecutor = new QueuedTaskExecutor();
        DatabaseChangeMonitor monitor = createMonitor(context, mock(LibraryTab.class), new JabRefUndoManager(), mock(DialogService.class), taskExecutor);
        BibEntry entry = context.getDatabase().getEntryByCitationKey("Key").orElseThrow();
        writeLibrary(path, "@article{Key,\n  title = {Disk title}\n}\n");
        monitor.fileUpdated();

        taskExecutor.runStabilityChecks();
        monitor.suspendChangeDetection();
        taskExecutor.runNext();
        assertEquals(Optional.of("Title"), entry.getField(StandardField.TITLE));
        if (saveSucceeds) {
            monitor.markConsistentWithDisk(snapshot(path));
        }
        monitor.resumeChangeDetection();
        if (!saveSucceeds) {
            taskExecutor.runStabilityChecks();
            taskExecutor.runNext();
        }

        assertEquals(Optional.of(expectedTitle), entry.getField(StandardField.TITLE));
    }

    @Test
    void unrelatedMetadataChangeKeepsThePendingReview(@TempDir Path tempDir) throws Exception {
        Path path = tempDir.resolve("library.bib");
        writeLibrary(path, "@article{Key,\n  title = {Title}\n}\n");
        BibDatabaseContext context = loadLibrary(path);
        context.getMetaData().setSynchronizeWithFile(true);
        DatabaseChangeMonitor monitor = createMonitor(context, mock(LibraryTab.class), new JabRefUndoManager());
        context.getDatabase().getEntryByCitationKey("Key").orElseThrow().setField(StandardField.TITLE, "Memory title");
        writeLibrary(path, "@article{Key,\n  title = {Disk title}\n}\n");
        monitor.fileUpdated();
        Object review = monitor.getActiveNotification();
        assertNotNull(review);

        context.getMetaData().setMode(BibDatabaseMode.BIBLATEX);

        assertSame(review, monitor.getActiveNotification());
    }

    /// The user's own unsaved edit is not an external change: nothing is reported, and it survives later merges.
    @Test
    void switchingOnKeepsUnsavedEditsWithoutAReview(@TempDir Path tempDir) throws Exception {
        Path path = tempDir.resolve("library.bib");
        String original = "@article{Key,\n  title = {Title},\n  year = {2020}\n}\n";
        writeLibrary(path, original);
        BibDatabaseContext context = loadLibrary(path);
        BibEntry entry = context.getDatabase().getEntryByCitationKey("Key").orElseThrow();
        LibraryTab libraryTab = mock(LibraryTab.class);
        when(libraryTab.isModified()).thenReturn(true);
        DatabaseChangeMonitor monitor = createMonitor(context, libraryTab, new JabRefUndoManager());
        entry.setField(StandardField.TITLE, "Memory title");

        context.getMetaData().setSynchronizeWithFile(true);
        assertNull(monitor.getActiveNotification());

        writeLibrary(path, original.replace("2020", "2021 and later"));
        monitor.fileUpdated();

        assertNull(monitor.getActiveNotification());
        assertEquals(Optional.of("Memory title"), entry.getField(StandardField.TITLE));
        assertEquals(Optional.of("2021 and later"), entry.getField(StandardField.YEAR));
    }

    /// Git writes conflict markers into the file; saving must not replace them unseen.
    // [utest->req~ux.external-library-changes.save-with-pending-review~1]
    @ParameterizedTest
    @CsvSource({"true", "false"})
    void unreadableFileIsReportedUntilItCanBeReadAgain(boolean synchronizing, @TempDir Path tempDir) throws Exception {
        Path path = tempDir.resolve("library.bib");
        writeLibrary(path, "@article{Key,\n  title = {Title}\n}\n");
        BibDatabaseContext context = loadLibrary(path);
        context.getMetaData().setSynchronizeWithFile(synchronizing);
        BibEntry entry = context.getDatabase().getEntryByCitationKey("Key").orElseThrow();
        NotificationGroup<Path, Notifications.FileNotification> notifications = new NotificationGroup<>("Files");
        DialogService dialogService = mock(DialogService.class);
        doAnswer(invocation -> notifications.getNotifications().add(invocation.getArgument(0)))
                .when(dialogService).notify(any(Notifications.FileNotification.class));
        DatabaseChangeMonitor monitor = createMonitor(context, mock(LibraryTab.class), new JabRefUndoManager(), dialogService);

        writeLibrary(path, "@article{Key,\n<<<<<<< HEAD\n  title = {Ours}\n=======\n  title = {Theirs}\n>>>>>>> branch\n}\n");
        monitor.fileUpdated();

        assertTrue(monitor.isReviewPending());
        assertEquals(Optional.of("Title"), entry.getField(StandardField.TITLE));

        writeLibrary(path, "@article{Key,\n  title = {Title}\n}\n");
        monitor.fileUpdated();

        assertFalse(monitor.isReviewPending());
    }

    /// Without a baseline, the external change of a pending review cannot be told from an unsaved edit.
    @Test
    void switchingOnOffersAPendingReviewAgain(@TempDir Path tempDir) throws Exception {
        Path path = tempDir.resolve("library.bib");
        writeLibrary(path, "@article{Key,\n  title = {Title}\n}\n");
        BibDatabaseContext context = loadLibrary(path);
        BibEntry entry = context.getDatabase().getEntryByCitationKey("Key").orElseThrow();
        LibraryTab libraryTab = mock(LibraryTab.class);
        when(libraryTab.isModified()).thenReturn(true);
        NotificationGroup<Path, Notifications.FileNotification> notifications = new NotificationGroup<>("Files");
        DialogService dialogService = mock(DialogService.class);
        doAnswer(invocation -> notifications.getNotifications().add(invocation.getArgument(0)))
                .when(dialogService).notify(any(Notifications.FileNotification.class));
        DatabaseChangeMonitor monitor = createMonitor(context, libraryTab, new JabRefUndoManager(), dialogService);
        writeLibrary(path, "@article{Key,\n  title = {Disk title}\n}\n");
        monitor.fileUpdated();
        assertTrue(monitor.isReviewPending());

        context.getMetaData().setSynchronizeWithFile(true);

        assertTrue(monitor.isReviewPending());
        assertEquals(Optional.of("Title"), entry.getField(StandardField.TITLE));
    }

    /// A rewrite of the same size within the timestamp granularity of the file system is indistinguishable from no
    /// change ([org.jabref.logic.util.io.FileSnapshot]), so the modification time is moved on.
    private static void writeLibrary(Path path, String content) throws IOException {
        Optional<FileTime> previous = Files.exists(path) ? Optional.of(Files.getLastModifiedTime(path)) : Optional.empty();
        Files.writeString(path, content);
        if (previous.isPresent()) {
            Files.setLastModifiedTime(path, FileTime.from(previous.get().toInstant().plusSeconds(1)));
        }
    }

    /// A group changed in the file gets a new node; the group panel shows the stored selection.
    @ParameterizedTest
    @CsvSource({"Recent, year > 2010, 0xff0000ff", "Renamed, year > 2000, ''"})
    void groupChangedOnDiskStaysSelected(String name, String query, String color, @TempDir Path tempDir) throws Exception {
        Path path = tempDir.resolve("library.bib");
        writeLibrary(path, libraryWithGroups("Papers", GROUPS));
        BibDatabaseContext context = loadLibrary(path);
        context.getMetaData().setSynchronizeWithFile(true);
        StateManager stateManager = stateManager();
        DatabaseChangeMonitor monitor = createMonitor(context, mock(LibraryTab.class), new JabRefUndoManager(), mock(DialogService.class), new CurrentThreadTaskExecutor(), stateManager);
        GroupTreeNode root = context.getMetaData().getGroups().orElseThrow();
        stateManager.setSelectedGroups(context, List.of(root.getChildByPath("Recent").orElseThrow()));

        writeLibrary(path, libraryWithGroups("Papers", List.of(
                staticGroup(1, "Books", ""),
                staticGroup(2, "Novels", ""),
                staticGroup(1, "Papers", ""),
                searchGroup(name, query, color),
                keywordGroup("Physics", ""))));
        monitor.fileUpdated();

        GroupTreeNode selected = stateManager.getSelectedGroups(context).getFirst();
        assertEquals(name, selected.getName());
        assertSame(root, selected.getRoot());
    }

    private static StateManager stateManager() {
        StateManager stateManager = mock(StateManager.class);
        ObservableList<GroupTreeNode> selectedGroups = FXCollections.observableArrayList();
        when(stateManager.getSelectedGroups(any())).thenReturn(selectedGroups);
        doAnswer(invocation -> selectedGroups.setAll(invocation.<List<GroupTreeNode>>getArgument(1)))
                .when(stateManager).setSelectedGroups(any(), any());
        return stateManager;
    }

    private static BibDatabaseContext loadLibrary(Path path) throws IOException {
        GuiPreferences preferences = mock(GuiPreferences.class, RETURNS_DEEP_STUBS);
        return OpenDatabase.loadDatabase(path, preferences.getImportFormatPreferences(), new DummyFileUpdateMonitor()).getDatabaseContext();
    }

    private static DatabaseChangeMonitor createMonitor(BibDatabaseContext context, LibraryTab libraryTab, UndoManager undoManager) {
        return createMonitor(context, libraryTab, undoManager, mock(DialogService.class));
    }

    private static DatabaseChangeMonitor createMonitor(BibDatabaseContext context, LibraryTab libraryTab, UndoManager undoManager, DialogService dialogService) {
        return createMonitor(context, libraryTab, undoManager, dialogService, new CurrentThreadTaskExecutor());
    }

    private static DatabaseChangeMonitor createMonitor(BibDatabaseContext context, LibraryTab libraryTab, UndoManager undoManager, DialogService dialogService, TaskExecutor taskExecutor) {
        return createMonitor(context, libraryTab, undoManager, dialogService, taskExecutor, stateManager());
    }

    private static DatabaseChangeMonitor createMonitor(BibDatabaseContext context, LibraryTab libraryTab, UndoManager undoManager, DialogService dialogService, TaskExecutor taskExecutor, StateManager stateManager) {
        GuiPreferences preferences = mock(GuiPreferences.class, RETURNS_DEEP_STUBS);
        when(preferences.getCitationKeyPatternPreferences().getKeyPatterns()).thenReturn(GlobalCitationKeyPatterns.fromPattern("[auth][year]"));
        return new DatabaseChangeMonitor(
                context,
                mock(FileUpdateMonitor.class),
                taskExecutor,
                dialogService,
                preferences,
                new BibEntryTypesManager(),
                undoManager,
                stateManager,
                libraryTab,
                mock(NativeDesktop.class));
    }

    /// Every field edit would reach the shared database as an update of its own.
    @Test
    void changeInASharedLibraryReplacesTheEntryAtOnce() {
        BibEntry entry = new BibEntry().withCitationKey("Key").withField(StandardField.TITLE, "Title").withField(StandardField.YEAR, "2020");
        BibDatabase database = new BibDatabase(List.of(entry));
        BibDatabaseContext context = mock(BibDatabaseContext.class);
        when(context.getDatabase()).thenReturn(database);
        when(context.getLocation()).thenReturn(DatabaseLocation.SHARED);
        BibEntry diskEntry = new BibEntry(entry).withField(StandardField.TITLE, "Disk title").withField(StandardField.YEAR, "2021");
        CompoundEdit edit = new CompoundEdit("test");

        new EntryChange(entry, diskEntry, context).applyChange(edit);

        assertEquals(List.of(new UndoableReplaceEntry(database, entry, diskEntry)), edit.toChangeSet().changes());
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
                stateManager(),
                mock(LibraryTab.class),
                mock(NativeDesktop.class));

        DatabaseChange firstChange = new EntryAdd(new BibEntry().withCitationKey("first"), new BibDatabaseContext(), null);
        DatabaseChange secondChange = new EntryAdd(new BibEntry().withCitationKey("second"), new BibDatabaseContext(), null);

        monitor.notifyExternalChanges(List.of(firstChange), snapshot(monitoredPath), Map.of());
        monitor.notifyExternalChanges(List.of(secondChange), snapshot(monitoredPath), Map.of());

        assertEquals(1, fileNotifications.getNotifications().size());
    }

    /// A monitor with synchronization on, whose background work runs immediately on the calling thread
    private DatabaseChangeMonitor createSynchronizingMonitor(BibDatabaseContext databaseContext, DialogService dialogService) {
        return createSynchronizingMonitor(databaseContext, dialogService, new CurrentThreadTaskExecutor());
    }

    private DatabaseChangeMonitor createSynchronizingMonitor(BibDatabaseContext databaseContext, DialogService dialogService, TaskExecutor taskExecutor) {
        return createSynchronizingMonitor(databaseContext, dialogService, taskExecutor, new JabRefUndoManager());
    }

    private DatabaseChangeMonitor createSynchronizingMonitor(BibDatabaseContext databaseContext, DialogService dialogService,
                                                             TaskExecutor taskExecutor, UndoManager undoManager) {
        return createSynchronizingMonitor(databaseContext, dialogService, taskExecutor, undoManager, mock(FileUpdateMonitor.class));
    }

    private DatabaseChangeMonitor createSynchronizingMonitor(BibDatabaseContext databaseContext, DialogService dialogService,
                                                             TaskExecutor taskExecutor, UndoManager undoManager, FileUpdateMonitor fileMonitor) {
        GuiPreferences preferences = mock(GuiPreferences.class, Answers.RETURNS_DEEP_STUBS);
        when(preferences.getLibraryPreferences().shouldSynchronizeWithFile()).thenReturn(true);
        when(preferences.getLibraryPreferences().shouldMergeConflictedCopies()).thenReturn(true);
        when(preferences.getCitationKeyPatternPreferences().getKeyPatterns()).thenReturn(GlobalCitationKeyPatterns.fromPattern("[auth][year]"));
        when(preferences.getImportFormatPreferences().bibEntryPreferences().getKeywordSeparator()).thenReturn(',');
        return new DatabaseChangeMonitor(
                databaseContext,
                fileMonitor,
                taskExecutor,
                dialogService,
                preferences,
                new BibEntryTypesManager(),
                undoManager,
                stateManager(),
                mock(LibraryTab.class),
                mock(NativeDesktop.class));
    }

    // [utest->req~ux.external-library-changes.review-empty-library~1]
    @ParameterizedTest
    @ValueSource(strings = {"", "% Placeholder without entries"})
    void emptyExternalLibraryRequiresReviewBeforeDeletingEntries(String contents, @TempDir Path tempDir) throws IOException {
        Path library = tempDir.resolve("library.bib");
        Files.writeString(library, "@Article{a, title = {A}}");
        BibDatabaseContext context = loadLibrary(library);
        BibEntry original = context.getEntries().getFirst();
        DatabaseChangeMonitor monitor = createSynchronizingMonitor(context, mock(DialogService.class));
        Optional<FileSnapshot> autosaveState = monitor.getAutosaveFileState();

        Files.writeString(library, contents);
        monitor.fileUpdated();

        assertEquals(List.of(original), context.getEntries());
        assertEquals(contents, Files.readString(library));
        assertEquals(autosaveState, monitor.getAutosaveFileState());
        DatabaseChangeMonitor.ExternalLibraryChangeNotification notification = monitor.getActiveNotification();
        assertNotNull(notification);
        List<DatabaseChange> pendingChanges = notification.getPendingChanges();
        assertEquals(1, pendingChanges.size());
        assertEquals(original, assertInstanceOf(EntryDelete.class, pendingChanges.getFirst()).getDeletedEntry());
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

    // [utest->req~ux.external-library-changes.conflicted-copies~2]
    @Test
    void aNewCopyMergesWithoutAMainFileUpdate(@TempDir Path tempDir) throws IOException {
        Path library = tempDir.resolve("library.bib");
        Path copy = tempDir.resolve("library (conflicted copy 2026-09-03).bib");
        Files.writeString(library, "@Article{a, title = {A}}");
        BibDatabaseContext context = loadLibrary(library);
        DialogService dialogService = mock(DialogService.class);
        FileUpdateMonitor fileMonitor = mock(FileUpdateMonitor.class);
        ArgumentCaptor<Consumer<Path>> listener = ArgumentCaptor.captor();
        DatabaseChangeMonitor monitor = createSynchronizingMonitor(context, dialogService, new CurrentThreadTaskExecutor(), new JabRefUndoManager(), fileMonitor);
        verify(fileMonitor).addListenerForDirectory(eq(tempDir), listener.capture());

        Files.writeString(copy, "@Article{a, title = {A}}\n@Article{b, title = {B}}");
        listener.getValue().accept(copy);

        assertEquals(Optional.of("B"), context.getDatabase().getEntryByCitationKey("b").orElseThrow().getField(StandardField.TITLE));
        monitor.unregister();
        verify(fileMonitor).removeDirectoryListener(tempDir, listener.getValue());
    }

    // [utest->req~ux.external-library-changes.conflicted-copies~2]
    @Test
    void undoingCopyMergeBeforeSaveWithdrawsReceiptAndDeletionOffer(@TempDir Path tempDir) throws IOException {
        Path library = tempDir.resolve("library.bib");
        Path copy = tempDir.resolve("library (conflicted copy 2026-09-03).bib");
        Files.writeString(library, "@Article{a, title = {A}}");
        Files.writeString(copy, "@Article{a, title = {A}}\n@Article{b, title = {B}}");
        BibDatabaseContext context = loadLibrary(library);
        DialogService dialogService = mock(DialogService.class);
        JabRefUndoManager undoManager = new JabRefUndoManager();
        DatabaseChangeMonitor monitor = createSynchronizingMonitor(context, dialogService, new CurrentThreadTaskExecutor(), undoManager);

        assertEquals(2, context.getEntries().size());
        undoManager.undo().orElseThrow();
        monitor.offerDeletionOfSavedConflictedCopies(library);
        JavaFxExtension.awaitEvents();

        assertEquals(1, context.getEntries().size());
        assertEquals(List.of(), context.getMetaData().getMergedConflictedCopyVersions());
        assertTrue(Files.exists(copy));
        verify(dialogService, never()).notify(any(Notifications.FileNotification.class));
    }

    // [utest->req~ux.external-library-changes.conflicted-copies~2]
    @Test
    void deleteCopyIsOfferedOnlyAfterSavingTheMonitoredLibrary(@TempDir Path tempDir) throws IOException {
        Path library = tempDir.resolve("library.bib");
        Path copy = tempDir.resolve("library (conflicted copy 2026-09-03).bib");
        Files.writeString(library, "@Article{a, title = {Original}}");
        String mergedContents = "@Article{a, title = {Original}}\n@Article{b, title = {Copy addition}}";
        Files.writeString(copy, mergedContents);
        DialogService dialogService = mock(DialogService.class);
        DatabaseChangeMonitor monitor = createSynchronizingMonitor(loadLibrary(library), dialogService);

        verify(dialogService, never()).notify(any(Notifications.FileNotification.class));
        assertEquals(mergedContents, Files.readString(copy));
        monitor.suspendChangeDetection();
        monitor.resumeChangeDetection();
        monitor.offerDeletionOfSavedConflictedCopies(tempDir.resolve("other.bib"));
        verify(dialogService, never()).notify(any(Notifications.FileNotification.class));

        Files.writeString(library, mergedContents);
        monitor.offerDeletionOfSavedConflictedCopies(library);
        JavaFxExtension.awaitEvents();

        ArgumentCaptor<Notifications.FileNotification> notification = ArgumentCaptor.forClass(Notifications.FileNotification.class);
        verify(dialogService).notify(notification.capture());
        assertEquals(Localization.lang("Conflicted copy merged"), notification.getValue().getTitle());
        JavaFxExtension.invokeAndWait(() -> assertEquals(OnClickBehaviour.REMOVE,
                notification.getValue().getActions().getFirst().getOnAction().call(notification.getValue())));
        assertFalse(Files.exists(copy));
        assertEquals(mergedContents, Files.readString(library));
    }

    @Test
    void deletionOfferLeavesAReplacementCopyUntouched(@TempDir Path tempDir) throws IOException {
        Path library = tempDir.resolve("library.bib");
        Path copy = tempDir.resolve("library (conflicted copy 2026-09-03).bib");
        String original = "@Article{a, title = {A}}";
        String merged = original + "\n@Article{b, title = {B}}";
        Files.writeString(library, original);
        Files.writeString(copy, merged);
        DialogService dialogService = mock(DialogService.class);
        DatabaseChangeMonitor monitor = createSynchronizingMonitor(loadLibrary(library), dialogService);
        Files.writeString(library, merged);
        monitor.offerDeletionOfSavedConflictedCopies(library);
        JavaFxExtension.awaitEvents();
        ArgumentCaptor<Notifications.FileNotification> notification = ArgumentCaptor.forClass(Notifications.FileNotification.class);
        verify(dialogService).notify(notification.capture());

        String replacement = merged + "\n@Article{c, title = {New entry}}";
        Files.writeString(copy, replacement);
        JavaFxExtension.invokeAndWait(() -> assertEquals(OnClickBehaviour.REMOVE,
                notification.getValue().getActions().getFirst().getOnAction().call(notification.getValue())));

        assertEquals(replacement, Files.readString(copy));
    }

    @Test
    void dismissedCopyCanBeOfferedAgainAfterALibraryCheck(@TempDir Path tempDir) throws IOException {
        Path library = tempDir.resolve("library.bib");
        Path copy = tempDir.resolve("library (conflicted copy 2026-09-03).bib");
        Files.writeString(library, "@Article{a, title = {A}}");
        Files.writeString(copy, "@Article{a, title = {B}}");
        DialogService dialogService = mock(DialogService.class);
        DatabaseChangeMonitor monitor = createSynchronizingMonitor(loadLibrary(library), dialogService);
        ArgumentCaptor<Notifications.FileNotification> notification = ArgumentCaptor.forClass(Notifications.FileNotification.class);
        verify(dialogService).notify(notification.capture());

        JavaFxExtension.invokeAndWait(() -> assertEquals(OnClickBehaviour.REMOVE,
                notification.getValue().getActions().getFirst().getOnAction().call(notification.getValue())));
        monitor.fileUpdated();

        verify(dialogService, times(2)).notify(any(Notifications.FileNotification.class));
    }

    @Test
    void conflictedCopyComparisonRetriesAfterAnEntryIsAdded(@TempDir Path tempDir) throws Exception {
        Path library = tempDir.resolve("library.bib");
        Files.writeString(library, "@Article{a, title = {Original}}");
        Files.writeString(tempDir.resolve("library (conflicted copy 2026-09-03).bib"),
                "@Article{a, title = {Original}}\n@Article{b, title = {Copy addition}}");
        BibDatabaseContext context = loadLibrary(library);
        QueuedTaskExecutor executor = new QueuedTaskExecutor();
        UndoManager undoManager = new JabRefUndoManager();
        createSynchronizingMonitor(context, mock(DialogService.class), executor, undoManager);
        executor.runNext();

        BibEntry imported = new BibEntry(StandardEntryType.Article).withCitationKey("b").withField(StandardField.TITLE, "Copy addition");
        executor.runNextBeforeSuccess(() -> undoManager.applyEdit(new UndoableInsertEntries(context.getDatabase(), imported)));
        assertEquals(List.of("a", "b"), context.getEntries().stream().map(entry -> entry.getCitationKey().orElseThrow()).toList());
        executor.runNext();
        assertEquals(List.of("a", "b"), context.getEntries().stream().map(entry -> entry.getCitationKey().orElseThrow()).toList());
    }

    @Test
    void disablingCopyMergingPreventsApplyingAPreviousReview(@TempDir Path tempDir) throws IOException {
        Path library = tempDir.resolve("library.bib");
        Path copy = tempDir.resolve("library (conflicted copy 2026-09-03).bib");
        Files.writeString(library, "@Article{a, title = {A}}");
        Files.writeString(copy, "@Article{a, title = {B}}");
        BibDatabaseContext context = loadLibrary(library);
        DatabaseChangeMonitor monitor = createSynchronizingMonitor(context, mock(DialogService.class));
        List<DatabaseChange> changes = DatabaseChangeList.compareAndGetChanges(context, loadLibrary(copy), new BibEntryTypesManager(), null);
        changes.forEach(DatabaseChange::accept);

        context.getMetaData().setMergeConflictedCopies(false);

        assertFalse(monitor.applyCopyReview(copy, snapshot(copy), changes));
        assertEquals(1, context.getEntries().size());
        assertEquals(List.of(), context.getMetaData().getMergedConflictedCopyVersions());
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
        Path copyFile = tempDir.resolve("library (conflicted copy 2026-09-03).bib");
        Files.writeString(copyFile, "@Article{a, title = {Copy}}");
        FileSnapshot copyState = Optional.ofNullable(FileSnapshot.read(copyFile)).orElseThrow();

        // The rejected change stays in the copy and the in-memory title stays the same.
        assertTrue(monitor.applyCopyReview(copyFile, copyState, triage.bothSides()));
        assertEquals(Optional.of("Memory"), entry.getField(StandardField.TITLE));
        monitor.offerDeletionOfSavedConflictedCopies(library);
        JavaFxExtension.awaitEvents();
        ChangeTriage.Triage again = ChangeTriage.triage(monitor.getBaseline(), DatabaseChangeList.compareAndGetChanges(databaseContext, copy, new BibEntryTypesManager(), null), databaseContext, null);
        assertEquals(1, again.bothSides().size());

        // accepted: the copy's value is applied and no longer a divergence
        again.bothSides().getFirst().accept();
        assertTrue(monitor.applyCopyReview(copyFile, copyState, again.bothSides()));
        assertEquals(Optional.of("Copy"), entry.getField(StandardField.TITLE));
        ChangeTriage.Triage settled = ChangeTriage.triage(monitor.getBaseline(), DatabaseChangeList.compareAndGetChanges(databaseContext, copy, new BibEntryTypesManager(), null), databaseContext, null);
        assertEquals(List.of(), settled.bothSides());
        monitor.offerDeletionOfSavedConflictedCopies(library);
        JavaFxExtension.awaitEvents();
        // the user is told whether everything of the copy is in the library, which decides whether deleting it loses something
        ArgumentCaptor<Notifications.FileNotification> notifications = ArgumentCaptor.forClass(Notifications.FileNotification.class);
        verify(dialogService, times(2)).notify(notifications.capture());
        assertEquals(List.of(
                        Localization.lang("Review of '%0' is complete. The changes you rejected exist only in the copy.", copyFile.getFileName().toString()),
                        Localization.lang("All changes of '%0' are in the library.", copyFile.getFileName().toString())),
                notifications.getAllValues().stream().map(Notifications.FileNotification::getSummary).toList());
    }

    // [utest->req~ux.external-library-changes.conflicted-copies~2]
    @ParameterizedTest
    @ValueSource(strings = {"", "% Placeholder without entries", "@String{example = {Example}}"})
    void copyWithoutEntriesIsIgnored(String contents, @TempDir Path tempDir) throws IOException {
        Path library = tempDir.resolve("library.bib");
        Files.writeString(library, "@Article{a, title = {A}}");
        Path copy = tempDir.resolve("library (conflicted copy 2026-09-03).bib");
        Files.writeString(copy, contents);
        BibEntry original = new BibEntry().withCitationKey("a").withField(StandardField.TITLE, "A");
        BibDatabase database = new BibDatabase(List.of(original));
        BibDatabaseContext databaseContext = new BibDatabaseContext(database);
        databaseContext.setDatabasePath(library);
        DialogService dialogService = mock(DialogService.class);

        createSynchronizingMonitor(databaseContext, dialogService);

        assertEquals(List.of(original), database.getEntries());
        assertEquals(contents, Files.readString(copy));
        verifyNoInteractions(dialogService);
    }

    // [utest->req~ux.external-library-changes.conflicted-copies~2]
    @Test
    void conflictedCopyDiscoveryRunsInTheBackground(@TempDir Path tempDir) throws IOException {
        Path library = tempDir.resolve("library.bib");
        Files.writeString(library, "@Article{a, title = {Original}}");
        BibDatabaseContext context = loadLibrary(library);
        QueuedTaskExecutor executor = new QueuedTaskExecutor();

        createSynchronizingMonitor(context, mock(DialogService.class), executor);
        Files.writeString(tempDir.resolve("library (conflicted copy 2026-09-03).bib"), "@Article{a, title = {Original}}\n@Article{b, title = {Copy addition}}");
        executor.runNext();
        assertEquals(1, context.getEntries().size());
        executor.runNext();

        assertEquals(Optional.of("Copy addition"), context.getDatabase().getEntryByCitationKey("b").orElseThrow().getField(StandardField.TITLE));
    }

    // [utest->req~ux.external-library-changes.conflicted-copies~2]
    @Test
    void savedCopyReceiptPreventsReapplyingTheSameCopyOnReopen(@TempDir Path tempDir) throws IOException {
        Path library = tempDir.resolve("library.bib");
        Path copy = tempDir.resolve("library (conflicted copy 2026-09-03).bib");
        Files.writeString(library, "@Article{a, title = {Original}}");
        Files.writeString(copy, "@Article{a, title = {Original}}\n@Article{b, title = {Copy addition}}");
        BibDatabaseContext context = loadLibrary(library);
        DatabaseChangeMonitor monitor = createSynchronizingMonitor(context, mock(DialogService.class));
        assertEquals(Optional.of("Copy addition"), context.getDatabase().getEntryByCitationKey("b").orElseThrow().getField(StandardField.TITLE));
        monitor.unregister();

        String receipt = MetaDataSerializer.getSerializedStringMap(context.getMetaData(), GlobalCitationKeyPatterns.fromPattern("[auth][year]"))
                                           .get(MetaData.MERGED_CONFLICTED_COPY_VERSIONS);
        assertNotNull(receipt);
        Files.writeString(library, "@Article{a, title = {Original}}\n@Article{b, title = {Later saved title}}\n@Comment{" + MetaData.META_FLAG
                + MetaData.MERGED_CONFLICTED_COPY_VERSIONS + ":" + receipt + "}");
        BibDatabaseContext reopened = loadLibrary(library);
        DialogService dialogService = mock(DialogService.class);
        DatabaseChangeMonitor reopenedMonitor = createSynchronizingMonitor(reopened, dialogService);

        assertEquals(Optional.of("Later saved title"), reopened.getDatabase().getEntryByCitationKey("b").orElseThrow().getField(StandardField.TITLE));
        verify(dialogService, never()).notify(any(Notifications.FileNotification.class));
        reopenedMonitor.unregister();

        Files.writeString(copy, "@Article{a, title = {Original}}\n@Article{b, title = {Copy addition}}\n@Article{c, title = {New copy addition}}");
        BibDatabaseContext reopenedWithNewCopy = loadLibrary(library);
        createSynchronizingMonitor(reopenedWithNewCopy, mock(DialogService.class));

        assertEquals(Optional.of("New copy addition"), reopenedWithNewCopy.getDatabase().getEntryByCitationKey("c").orElseThrow().getField(StandardField.TITLE));
    }

    // [utest->req~ux.external-library-changes.conflicted-copies~2]
    @Test
    void olderCopyCannotRestoreAnEntryOrStringDeletedBeforeSaving(@TempDir Path tempDir) throws IOException {
        Path library = tempDir.resolve("library.bib");
        Path copy = tempDir.resolve("library (conflicted copy 2026-09-03).bib");
        String original = "@Article{a, title = {A}}\n@Article{b, title = {B}}\n@String{removed = {Old value}}";
        Files.writeString(library, original);
        BibDatabaseContext context = loadLibrary(library);
        DatabaseChangeMonitor monitor = createSynchronizingMonitor(context, mock(DialogService.class));
        context.getDatabase().removeEntries(List.of(context.getDatabase().getEntryByCitationKey("b").orElseThrow()), EntriesEventSource.LOCAL);
        context.getDatabase().removeString(context.getDatabase().getStringByName("removed").orElseThrow().getId());
        monitor.rememberDeletedCopyItems();
        String deletedItems = MetaDataSerializer.getSerializedStringMap(context.getMetaData(), GlobalCitationKeyPatterns.fromPattern("[auth][year]"))
                                                .get(MetaData.DELETED_COPY_ITEMS);
        assertNotNull(deletedItems);
        monitor.unregister();

        Files.writeString(library, "@Article{a, title = {A}}\n@Comment{" + MetaData.META_FLAG + MetaData.DELETED_COPY_ITEMS + ":" + deletedItems + "}");
        Files.writeString(copy, original + "\n@Article{c, title = {New entry}}");
        BibDatabaseContext reopened = loadLibrary(library);
        DialogService dialogService = mock(DialogService.class);
        createSynchronizingMonitor(reopened, dialogService);

        verify(dialogService).notify(any(Notifications.FileNotification.class));
        assertEquals(Optional.empty(), reopened.getDatabase().getEntryByCitationKey("b"));
        assertEquals(Optional.empty(), reopened.getDatabase().getStringByName("removed"));
        assertEquals(Optional.of("New entry"), reopened.getDatabase().getEntryByCitationKey("c").orElseThrow().getField(StandardField.TITLE));
    }

    // [utest->req~ux.external-library-changes.conflicted-copies~2]
    @Test
    void olderCopyCannotSilentlyReplaceOrRemoveSavedEntries(@TempDir Path tempDir) throws IOException {
        Path library = tempDir.resolve("library.bib");
        Files.writeString(library, "@Article{a, title = {Saved title}}\n@Article{b, title = {Saved addition}}");
        Files.writeString(tempDir.resolve("library (conflicted copy 2026-09-03).bib"), "@Article{a, title = {Older title}}");
        BibDatabaseContext context = loadLibrary(library);
        DialogService dialogService = mock(DialogService.class);

        createSynchronizingMonitor(context, dialogService);

        assertEquals(2, context.getEntries().size());
        assertEquals(Optional.of("Saved title"), context.getDatabase().getEntryByCitationKey("a").orElseThrow().getField(StandardField.TITLE));
        ArgumentCaptor<Notifications.FileNotification> notification = ArgumentCaptor.forClass(Notifications.FileNotification.class);
        verify(dialogService).notify(notification.capture());
        assertEquals(Localization.lang("External changes detected"), notification.getValue().getTitle());
    }

    // [utest->req~ux.external-library-changes.conflicted-copies~2]
    @Test
    void unreadableCopyWarnsOncePerVersionAcrossScansAndReopening(@TempDir Path tempDir) throws IOException {
        Path library = tempDir.resolve("library.bib");
        String original = "@Article{a, title = {A}}";
        writeLibrary(library, original);
        Path copy = tempDir.resolve("library (conflicted copy 2026-09-03).bib");
        String broken = "@article{a,\n<<<<<<< HEAD\n  title = {A}\n=======\n  title = {B}\n>>>>>>> branch\n}\n";
        writeLibrary(copy, broken);
        DialogService dialogService = mock(DialogService.class);
        String warning = Localization.lang("Could not read the conflicted copy '%0'.", copy.getFileName().toString());
        DatabaseChangeMonitor monitor = createSynchronizingMonitor(loadLibrary(library), dialogService);
        verify(dialogService).notify(warning);

        writeLibrary(library, original);
        monitor.fileUpdated();
        verify(dialogService).notify(warning);
        monitor.unregister();

        BibDatabaseContext reopened = loadLibrary(library);
        DatabaseChangeMonitor reopenedMonitor = createSynchronizingMonitor(reopened, dialogService);
        verify(dialogService).notify(warning);

        writeLibrary(copy, broken.replace("title = {B}", "title = {Another title}"));
        writeLibrary(library, original);
        reopenedMonitor.fileUpdated();
        verify(dialogService, times(2)).notify(warning);
        verify(dialogService, never()).notify(any(Notifications.FileNotification.class));

        writeLibrary(copy, original + "\n@Article{b, title = {Recovered addition}}");
        writeLibrary(library, original);
        reopenedMonitor.fileUpdated();
        assertEquals(Optional.of("Recovered addition"), reopened.getDatabase().getEntryByCitationKey("b").orElseThrow().getField(StandardField.TITLE));
        verify(dialogService, times(2)).notify(warning);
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

    // [utest->req~ux.external-library-changes.skipped-entries~1]
    @Test
    void partlyParsedExternalFileDoesNotOfferDeletions(@TempDir Path tempDir) throws IOException {
        ReviewFixture fixture = createReviewFixture(tempDir.resolve("library.bib"));
        Files.writeString(fixture.path(), "@article{Other, title={Intact}}\n@article{Key, title={Unclosed");

        fixture.monitor().fileUpdated();
        fixture.executor().runNext();

        assertTrue(fixture.monitor().hasUnreadableExternalChanges());
        assertEquals(List.of(), fixture.comparisons());
        assertEquals(Optional.of("Original"), fixture.entry().getField(StandardField.TITLE));
    }

    // [utest->req~ux.external-library-changes.later-edits~1]
    @Test
    void automaticMergeRetriesInBackgroundWithoutRepeatingStabilityChecks(@TempDir Path tempDir) throws Exception {
        ReviewFixture fixture = createAutomaticMergeFixture(tempDir.resolve("library.bib"));
        fixture.write("First disk edit");
        fixture.monitor().fileUpdated();
        BibEntry localAddition = new BibEntry().withCitationKey("Local");
        fixture.executor().runStabilityChecks();
        fixture.executor().runNextBeforeSuccess(() -> fixture.undoManager().applyEdit(
                new UndoableInsertEntries(fixture.context().getDatabase(), localAddition)));

        assertEquals(1, fixture.executor().pending.size());
        assertEquals(Optional.of("Original"), fixture.entry().getField(StandardField.TITLE));
        fixture.executor().runNextBeforeSuccess(() -> fixture.undoManager().applyEdit(
                new UndoableFieldChange(fixture.entry(), StandardField.YEAR, "2020", "2025")));

        assertEquals(1, fixture.executor().pending.size());
        assertEquals(Optional.of("Original"), fixture.entry().getField(StandardField.TITLE));
        fixture.executor().runNext();
        assertEquals(List.of(250L, 250L), fixture.executor().scheduledDelaysMillis);
        assertEquals(Optional.of("First disk edit"), fixture.entry().getField(StandardField.TITLE));
        fixture.write("Second disk edit");
        fixture.monitor().fileUpdated();
        fixture.executor().runStabilityChecks();
        fixture.executor().runNext();

        assertEquals(List.of(fixture.entry(), localAddition), fixture.context().getEntries());
        assertEquals(Optional.of("Second disk edit"), fixture.entry().getField(StandardField.TITLE));
        assertEquals(Optional.of("2025"), fixture.entry().getField(StandardField.YEAR));
    }

    @Test
    void enablingAutomaticMergeRetriesAdoptingTheBaselineAfterAnEdit(@TempDir Path tempDir) throws Exception {
        ReviewFixture fixture = createReviewFixture(tempDir.resolve("library.bib"));
        when(fixture.libraryTab().isModified()).thenReturn(true);
        fixture.context().getMetaData().setSynchronizeWithFile(true);

        fixture.executor().runStabilityChecks();
        fixture.executor().runNextBeforeSuccess(() -> fixture.undoManager().applyEdit(
                new UndoableFieldChange(fixture.entry(), StandardField.YEAR, "2020", "2025")));

        assertEquals(1, fixture.executor().pending.size());
        fixture.executor().runNext();
        assertEquals(List.of(250L, 250L), fixture.executor().scheduledDelaysMillis);
        fixture.write("Disk edit");
        fixture.monitor().fileUpdated();
        fixture.executor().runStabilityChecks();
        fixture.executor().runNext();

        assertEquals(Optional.of("2025"), fixture.entry().getField(StandardField.YEAR));
        assertEquals(Optional.of("Disk edit"), fixture.entry().getField(StandardField.TITLE));
    }

    // [utest->req~ux.external-library-changes.retry-unverified-scan~1]
    @Test
    void unstableSampleRetriesEvenIfTheOriginalSnapshotReturns(@TempDir Path tempDir) throws Exception {
        Path path = tempDir.resolve("library.bib");
        ReviewFixture fixture = createAutomaticMergeFixture(path);
        fixture.write("First disk edit");
        String firstVersion = Files.readString(path);
        FileTime firstModifiedTime = Files.getLastModifiedTime(path);
        fixture.monitor().fileUpdated();
        fixture.write("Second disk edit");

        fixture.executor().runNextBeforeSuccess(() -> assertDoesNotThrow(() -> {
            Files.writeString(path, firstVersion);
            Files.setLastModifiedTime(path, firstModifiedTime);
        }));

        assertFalse(fixture.monitor().hasUnreadableExternalChanges());
        fixture.executor().runNext();
        fixture.executor().runStabilityChecks();
        fixture.executor().runNext();
        assertEquals(Optional.of("First disk edit"), fixture.entry().getField(StandardField.TITLE));
    }

    @Test
    void supersededStabilityCheckDoesNotQueueMoreWork(@TempDir Path tempDir) throws IOException {
        ReviewFixture fixture = createAutomaticMergeFixture(tempDir.resolve("library.bib"));
        fixture.write("First disk edit");
        fixture.monitor().fileUpdated();
        fixture.executor().runNext();

        fixture.write("Second disk edit");
        fixture.monitor().fileUpdated();
        fixture.executor().runNext();

        assertEquals(1, fixture.executor().pending.size());
        assertEquals(List.of(250L, 250L, 250L), fixture.executor().scheduledDelaysMillis);
        fixture.executor().runStabilityChecks();
        assertEquals(List.of(250L, 250L, 250L, 250L), fixture.executor().scheduledDelaysMillis);
        assertEquals(Optional.of("Original"), fixture.entry().getField(StandardField.TITLE));

        fixture.executor().runNext();
        assertEquals(Optional.of("Second disk edit"), fixture.entry().getField(StandardField.TITLE));
    }

    private ReviewFixture createAutomaticMergeFixture(Path path) throws IOException {
        Files.writeString(path, bibFile("Original") + "\n@Comment{jabref-meta: synchronizeWithFile:true;}");
        return createReviewFixture(path, snapshot(path));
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
                stateManager(), libraryTab, mock(NativeDesktop.class), loadedState);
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
        private final List<Long> scheduledDelaysMillis = new ArrayList<>();

        @Override
        public <V> Future<V> execute(BackgroundTask<V> task) {
            pending.addLast(task);
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public <V> Future<?> schedule(BackgroundTask<V> task, long delay, TimeUnit unit) {
            scheduledDelaysMillis.add(unit.toMillis(delay));
            return execute(task);
        }

        void runStabilityChecks() {
            runNext();
            runNext();
        }

        void runNext() {
            super.execute(pending.removeFirst());
        }

        void runNextBeforeSuccess(Runnable interveningEdit) throws Exception {
            runBeforeSuccess(pending.removeFirst(), interveningEdit);
        }

        private <V> void runBeforeSuccess(BackgroundTask<V> task, Runnable interveningEdit) throws Exception {
            V result = task.call();
            interveningEdit.run();
            task.getOnSuccess().accept(result);
        }

        void runLatest() {
            super.execute(pending.removeLast());
        }

        void failNext(Exception exception) {
            pending.removeFirst().getOnException().accept(exception);
        }
    }
}
