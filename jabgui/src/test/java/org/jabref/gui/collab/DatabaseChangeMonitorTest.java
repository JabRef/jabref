package org.jabref.gui.collab;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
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
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.logic.citationkeypattern.GlobalCitationKeyPatterns;
import org.jabref.logic.exporter.GroupSerializer;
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
import org.jabref.model.database.BibDatabase;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.database.BibDatabaseMode;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryTypesManager;
import org.jabref.model.entry.BibtexString;
import org.jabref.model.entry.event.EntriesEventSource;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.groups.ExplicitGroup;
import org.jabref.model.groups.GroupHierarchyType;
import org.jabref.model.groups.GroupTreeNode;
import org.jabref.model.metadata.MetaData;
import org.jabref.model.undo.CompoundEdit;
import org.jabref.model.undo.UndoableReplaceEntry;
import org.jabref.model.util.DummyFileUpdateMonitor;
import org.jabref.model.util.FileUpdateListener;
import org.jabref.model.util.FileUpdateMonitor;

import com.dlsc.gemsfx.infocenter.NotificationGroup;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Answers;
import org.mockito.ArgumentCaptor;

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
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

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
                stateManager(),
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
                stateManager(),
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
                stateManager(),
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
                stateManager(),
                libraryTab,
                mock(NativeDesktop.class));

        monitor.applyResolvedChanges(List.of(deniedChange), false);

        assertEquals("Old title", database.getEntryByCitationKey("Key").orElseThrow().getField(StandardField.TITLE).orElseThrow());
        assertFalse(undoManager.canUndo(), "denying a change recorded a step");
        assertTrue(undoManager.hasChanged(), "the library looks saved although the file holds the denied change");
        verify(libraryTab, never()).resetChangedProperties();
    }

    // [utest->req~ux.external-library-changes.refused-changes~1]
    @Test
    void refusedChangeKeepsLibraryDirtyAndIsOfferedAgain() {
        BibEntry sharedEntry = new BibEntry().withCitationKey("Key").withField(StandardField.TITLE, "Old title");
        sharedEntry.getSharedBibEntryData().setSharedId(1);
        BibDatabase database = new BibDatabase(List.of(sharedEntry));
        BibDatabaseContext databaseContext = new BibDatabaseContext(database);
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
                stateManager(),
                libraryTab,
                mock(NativeDesktop.class));

        monitor.applyResolvedChanges(List.of(staleChange, independentChange), true);

        assertEquals(List.of(sharedEntry, addedEntry), database.getEntries());
        assertEquals(Optional.of("Remote title"), sharedEntry.getField(StandardField.TITLE));
        assertTrue(undoManager.hasChanged());
        verify(libraryTab, never()).resetChangedProperties();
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

        monitor.applyResolvedChanges(List.of(diskChange), true);

        assertEquals(1, database.getEntryCount());
        assertEquals("Disk title", database.getEntryByCitationKey("Key").orElseThrow().getField(StandardField.TITLE).orElseThrow());
        assertTrue(undoManager.hasChanged());
        verify(libraryTab).resetChangedProperties();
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
        monitor.applyResolvedChanges(resolver.getResolvedChanges(), resolver.resolvedChangesMatchDisk());

        verify(libraryTab).resetChangedProperties();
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

        monitor.applyResolvedChanges(List.of(diskChange), true);

        assertTrue(undoManager.hasChanged());
        verify(libraryTab, never()).resetChangedProperties();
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

        monitor.withdrawReview();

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
        }).when(libraryTab).resetChangedProperties();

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

    @Test
    void overtakenReviewIsNotApplied() {
        BibEntry entry = new BibEntry().withCitationKey("Key").withField(StandardField.TITLE, "Memory title");
        BibDatabaseContext context = new BibDatabaseContext(new BibDatabase(List.of(entry)));
        DatabaseChangeMonitor monitor = createMonitor(context, mock(LibraryTab.class), new JabRefUndoManager());
        EntryChange change = new EntryChange(entry, new BibEntry(entry).withField(StandardField.TITLE, "Disk title"), context);
        change.accept();
        // A save, just as a later scan, makes the reviewed disk version obsolete
        monitor.markConsistentWithDisk(null);

        assertFalse(monitor.applyReview(0, List.of(change), List.of(change), true));

        assertEquals(Optional.of("Memory title"), entry.getField(StandardField.TITLE));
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

        monitor.suspendChangeDetection();
        taskExecutor.runQueuedTasks();
        assertEquals(Optional.of("Title"), entry.getField(StandardField.TITLE));
        if (saveSucceeds) {
            monitor.markConsistentWithDisk(null);
        }
        monitor.resumeChangeDetection();
        taskExecutor.runQueuedTasks();

        assertEquals(Optional.of(expectedTitle), entry.getField(StandardField.TITLE));
    }

    private static class QueuedTaskExecutor extends CurrentThreadTaskExecutor {
        private final List<BackgroundTask<?>> queuedTasks = new ArrayList<>();

        @Override
        public <V> Future<V> execute(BackgroundTask<V> task) {
            queuedTasks.add(task);
            return CompletableFuture.completedFuture(null);
        }

        void runQueuedTasks() {
            List<BackgroundTask<?>> tasks = List.copyOf(queuedTasks);
            queuedTasks.clear();
            tasks.forEach(super::execute);
        }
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

    private static BibDatabaseContext loadLibrary(Path path) throws Exception {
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
                new BibEntryTypesManager(),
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
        Path copyFile = tempDir.resolve("library (conflicted copy 2026-09-03).bib");

        // rejected: memory wins and the conflict is reported again next time
        assertTrue(monitor.applyCopyReview(copyFile, triage.bothSides()));
        assertEquals(Optional.of("Memory"), entry.getField(StandardField.TITLE));
        ChangeTriage.Triage again = ChangeTriage.triage(monitor.getBaseline(), DatabaseChangeList.compareAndGetChanges(databaseContext, copy, new BibEntryTypesManager(), null), databaseContext, null);
        assertEquals(1, again.bothSides().size());

        // accepted: the copy's value is applied and no longer a divergence
        again.bothSides().getFirst().accept();
        assertTrue(monitor.applyCopyReview(copyFile, again.bothSides()));
        assertEquals(Optional.of("Copy"), entry.getField(StandardField.TITLE));
        ChangeTriage.Triage settled = ChangeTriage.triage(monitor.getBaseline(), DatabaseChangeList.compareAndGetChanges(databaseContext, copy, new BibEntryTypesManager(), null), databaseContext, null);
        assertEquals(List.of(), settled.bothSides());
        // the user is told whether everything of the copy is in the library, which decides whether deleting it loses something
        ArgumentCaptor<Notifications.FileNotification> notifications = ArgumentCaptor.forClass(Notifications.FileNotification.class);
        verify(dialogService, times(2)).notify(notifications.capture());
        assertEquals(List.of(
                        Localization.lang("Review of '%0' is complete. The changes you rejected exist only in the copy.", copyFile.getFileName().toString()),
                        Localization.lang("All changes of '%0' are in the library.", copyFile.getFileName().toString())),
                notifications.getAllValues().stream().map(Notifications.FileNotification::getSummary).toList());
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
