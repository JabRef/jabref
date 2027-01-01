package org.jabref.logic.shared;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import javafx.collections.FXCollections;

import org.jabref.logic.bibtex.FieldPreferences;
import org.jabref.logic.citationkeypattern.GlobalCitationKeyPatterns;
import org.jabref.logic.cleanup.FieldFormatterCleanup;
import org.jabref.logic.cleanup.FieldFormatterCleanupActions;
import org.jabref.logic.exporter.MetaDataSerializer;
import org.jabref.logic.formatter.casechanger.LowerCaseFormatter;
import org.jabref.logic.shared.exception.OfflineLockException;
import org.jabref.logic.shared.exception.SharedEntryNotPresentException;
import org.jabref.logic.shared.notifications.FieldChange;
import org.jabref.logic.util.VirtualThreadTaskExecutor;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.database.BibDatabaseMode;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.event.EntriesEventSource;
import org.jabref.model.entry.event.FieldChangedEvent;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.field.UnknownField;
import org.jabref.model.entry.types.StandardEntryType;
import org.jabref.model.groups.ExplicitGroup;
import org.jabref.model.groups.GroupHierarchyType;
import org.jabref.model.groups.GroupTreeNode;
import org.jabref.model.groups.event.GroupUpdatedEvent;
import org.jabref.model.metadata.MetaData;
import org.jabref.model.undo.UndoableReplaceEntry;
import org.jabref.model.util.DummyFileUpdateMonitor;
import org.jabref.support.DatabaseTest;

import com.google.common.eventbus.Subscribe;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/// More tests are located at [org.jabref.logic.shared.SynchronizationSimulatorTest] and [org.jabref.logic.shared.DBMSProcessorTest].
@DatabaseTest
@Execution(ExecutionMode.SAME_THREAD)
class DBMSSynchronizerTest {

    @TempDir
    Path offlineChangesDirectory;

    private DBMSSynchronizer dbmsSynchronizer;
    private BibDatabase bibDatabase;
    private final GlobalCitationKeyPatterns pattern = GlobalCitationKeyPatterns.fromPattern("[auth][year]");
    private DBMSConnection dbmsConnection;
    private DBMSProcessor dbmsProcessor;
    private ConnectorTest connectorTest;

    private BibEntry createExampleBibEntry(int index) {
        BibEntry bibEntry = new BibEntry(StandardEntryType.Book)
                .withField(StandardField.AUTHOR, "Wirthlin, Michael J" + index)
                .withField(StandardField.TITLE, "The nano processor" + index);
        bibEntry.getSharedBibEntryData().setSharedId(index);
        return bibEntry;
    }

    @BeforeEach
    void setup() throws Exception {
        this.connectorTest = new ConnectorTest();
        this.dbmsConnection = connectorTest.getTestDBMSConnection();
        this.dbmsProcessor = new DBMSProcessor(this.dbmsConnection);
        TestManager.clearTables(this.dbmsConnection);
        this.dbmsProcessor.setupSharedDatabase();

        bibDatabase = new BibDatabase();
        BibDatabaseContext context = new BibDatabaseContext(bibDatabase);

        FieldPreferences fieldPreferences = mock(FieldPreferences.class);
        when(fieldPreferences.getNonWrappableFields()).thenReturn(FXCollections.observableArrayList());

        dbmsSynchronizer = new DBMSSynchronizer(context, dbmsConnection, ',', fieldPreferences, pattern, new DummyFileUpdateMonitor(), "UserAndHost", new VirtualThreadTaskExecutor());
        bibDatabase.registerListener(dbmsSynchronizer);

        dbmsSynchronizer.openSharedDatabase();
    }

    @AfterEach
    void closeDbmsConnection() throws Exception {
        dbmsSynchronizer.closeSharedDatabase();
        connectorTest.close();
    }

    @Test
    void closingBeforeOpeningReleasesTheConnection() throws Exception {
        DBMSConnection connection = connectorTest.getTestDBMSConnection();
        DBMSSynchronizer synchronizer = new DBMSSynchronizer(
                new BibDatabaseContext(), connection, ',', mock(FieldPreferences.class), pattern,
                new DummyFileUpdateMonitor(), "UserAndHost", new VirtualThreadTaskExecutor());

        synchronizer.closeSharedDatabase();

        assertTrue(connection.getConnection().isClosed());
    }

    @ParameterizedTest
    @EnumSource(value = EntriesEventSource.class, names = {"LOCAL", "LOCAL_FILE_IMPORT"})
    void entryAddedEventListener(EntriesEventSource source) throws SQLException {
        BibEntry expectedEntry = createExampleBibEntry(1);
        BibEntry furtherEntry = createExampleBibEntry(1);

        bibDatabase.insertEntry(expectedEntry, source);
        // should not add into shared database.
        bibDatabase.insertEntry(furtherEntry, EntriesEventSource.SHARED);

        List<BibEntry> actualEntries = dbmsProcessor.getSharedEntries();

        assertEquals(List.of(expectedEntry), actualEntries);
    }

    @Test
    void canCloseBeforeOpeningSharedDatabase() {
        BibDatabaseContext context = new BibDatabaseContext();
        FieldPreferences fieldPreferences = mock(FieldPreferences.class);
        when(fieldPreferences.getNonWrappableFields()).thenReturn(FXCollections.observableArrayList());
        DBMSSynchronizer synchronizer = new DBMSSynchronizer(
                context,
                dbmsConnection,
                ',',
                fieldPreferences,
                pattern,
                new DummyFileUpdateMonitor(),
                "UserAndHost",
                new VirtualThreadTaskExecutor());

        assertDoesNotThrow(synchronizer::closeSharedDatabase);
    }

    @Test
    void preparedCloseAppliesSaveActionsBeforeFlushingBufferedEdit() throws Exception {
        BibEntry entry = createExampleBibEntry(1);
        bibDatabase.insertEntry(entry);
        int sharedId = entry.getSharedBibEntryData().getSharedIdAsInt();
        DBMSProcessor reader = new DBMSProcessor(connectorTest.getTestDBMSConnection());
        MetaData saveActions = new MetaData();
        saveActions.setSaveActions(new FieldFormatterCleanupActions(true, List.of(new FieldFormatterCleanup(StandardField.AUTHOR, new LowerCaseFormatter()))));
        dbmsSynchronizer.setMetaData(saveActions);
        entry.setField(StandardField.AUTHOR, "NEW AUTHOR", EntriesEventSource.SHARED);
        FieldChangedEvent edit = new FieldChangedEvent(entry, StandardField.AUTHOR, "Wirthlin, Michael J1", "NEW AUTHOR");
        edit.setFiltered(true);
        dbmsSynchronizer.listen(edit);

        dbmsSynchronizer.prepareForClose();
        assertEquals(Optional.of("new author"), entry.getField(StandardField.AUTHOR));
        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            executor.submit(dbmsSynchronizer::finishClose).get(10, TimeUnit.SECONDS);
        }

        assertEquals(Optional.of("new author"), reader.getSharedEntry(sharedId).flatMap(saved -> saved.getField(StandardField.AUTHOR)));
    }

    @Test
    void twoLocalFieldChangesAreSynchronizedCorrectly() throws SQLException {
        BibEntry expectedEntry = createExampleBibEntry(1);
        expectedEntry.registerListener(dbmsSynchronizer);

        bibDatabase.insertEntry(expectedEntry);

        expectedEntry.setField(StandardField.AUTHOR, "Brad L and Gilson");
        expectedEntry.setField(StandardField.TITLE, "The micro multiplexer");

        List<BibEntry> actualEntries = dbmsProcessor.getSharedEntries();
        assertEquals(List.of(expectedEntry), actualEntries);
    }

    @Test
    void oneLocalAndOneSharedFieldChangeIsSynchronizedCorrectly() throws SQLException {
        BibEntry exampleBibEntry = createExampleBibEntry(1);
        exampleBibEntry.registerListener(dbmsSynchronizer);

        bibDatabase.insertEntry(exampleBibEntry);
        exampleBibEntry.setField(StandardField.AUTHOR, "Brad L and Gilson");
        // shared updates are not synchronized back to the remote database
        exampleBibEntry.setField(StandardField.TITLE, "The micro multiplexer", EntriesEventSource.SHARED);

        List<BibEntry> actualEntries = dbmsProcessor.getSharedEntries();

        BibEntry expectedBibEntry = createExampleBibEntry(1)
                .withField(StandardField.AUTHOR, "Brad L and Gilson");

        assertEquals(List.of(expectedBibEntry), actualEntries);
    }

    @Test
    void remoteFieldChangeIsAppliedOnConfiguredExecutor() throws Exception {
        List<Runnable> remoteUpdates = new ArrayList<>();
        BibDatabase remoteDatabase = new BibDatabase();
        BibDatabaseContext remoteContext = new BibDatabaseContext(remoteDatabase);
        FieldPreferences fieldPreferences = mock(FieldPreferences.class);
        when(fieldPreferences.getNonWrappableFields()).thenReturn(FXCollections.observableArrayList());
        DBMSSynchronizer remoteSynchronizer = new DBMSSynchronizer(
                remoteContext,
                connectorTest.getTestDBMSConnection(),
                ',',
                fieldPreferences,
                pattern,
                new DummyFileUpdateMonitor(),
                "UserAndHost",
                new VirtualThreadTaskExecutor(),
                remoteUpdates::add);
        remoteDatabase.registerListener(remoteSynchronizer);
        remoteSynchronizer.openSharedDatabase();

        try {
            BibEntry localEntry = createExampleBibEntry(1);
            remoteDatabase.insertEntry(localEntry);

            String oldTitle = localEntry.getField(StandardField.TITLE).orElseThrow();
            remoteSynchronizer.handleRemoteFieldChange(new FieldChange(
                    "remote",
                    localEntry.getSharedBibEntryData().getSharedIdAsString(),
                    StandardField.TITLE.getName(),
                    oldTitle,
                    "Updated title",
                    localEntry.getSharedBibEntryData().getVersion() + 1));

            assertEquals(1, remoteUpdates.size());
            assertEquals(oldTitle, localEntry.getField(StandardField.TITLE).orElseThrow());

            remoteUpdates.getFirst().run();

            assertEquals("Updated title", localEntry.getField(StandardField.TITLE).orElseThrow());
        } finally {
            remoteSynchronizer.closeSharedDatabase();
        }
    }

    @Test
    void queuedRemoteFieldChangeDoesNotMutateClosedLibrary() throws Exception {
        List<Runnable> remoteUpdates = new ArrayList<>();
        BibDatabase remoteDatabase = new BibDatabase();
        FieldPreferences fieldPreferences = mock(FieldPreferences.class);
        when(fieldPreferences.getNonWrappableFields()).thenReturn(FXCollections.observableArrayList());
        DBMSSynchronizer synchronizer = new DBMSSynchronizer(
                new BibDatabaseContext(remoteDatabase), connectorTest.getTestDBMSConnection(), ',', fieldPreferences, pattern, new DummyFileUpdateMonitor(),
                "UserAndHost", new VirtualThreadTaskExecutor(), remoteUpdates::add, Runnable::run, offlineChangesDirectory);
        remoteDatabase.registerListener(synchronizer);
        synchronizer.openSharedDatabase();
        try {
            BibEntry entry = createExampleBibEntry(1);
            remoteDatabase.insertEntry(entry);
            String originalTitle = entry.getField(StandardField.TITLE).orElseThrow();
            synchronizer.handleRemoteFieldChange(new FieldChange(
                    "remote", entry.getSharedBibEntryData().getSharedIdAsString(), StandardField.TITLE.getName(),
                    originalTitle, "Stale remote title", entry.getSharedBibEntryData().getVersion() + 1));

            synchronizer.prepareForClose();
            remoteUpdates.getFirst().run();

            assertEquals(Optional.of(originalTitle), entry.getField(StandardField.TITLE));
        } finally {
            synchronizer.finishClose();
        }
    }

    @Test
    void metadataNotificationsAreCoalesced() throws Exception {
        List<Runnable> pendingDatabaseTasks = new ArrayList<>();
        BibDatabase remoteDatabase = new BibDatabase();
        BibDatabaseContext remoteContext = new BibDatabaseContext(remoteDatabase);
        FieldPreferences fieldPreferences = mock(FieldPreferences.class);
        when(fieldPreferences.getNonWrappableFields()).thenReturn(FXCollections.observableArrayList());
        DBMSSynchronizer remoteSynchronizer = new DBMSSynchronizer(
                remoteContext,
                connectorTest.getTestDBMSConnection(),
                ',',
                fieldPreferences,
                pattern,
                new DummyFileUpdateMonitor(),
                "UserAndHost",
                new VirtualThreadTaskExecutor(),
                Runnable::run,
                pendingDatabaseTasks::add,
                offlineChangesDirectory);
        remoteDatabase.registerListener(remoteSynchronizer);
        remoteSynchronizer.openSharedDatabase();

        try {
            remoteSynchronizer.handleRemoteMetaDataChange();
            remoteSynchronizer.handleRemoteMetaDataChange();

            assertEquals(1, pendingDatabaseTasks.size());

            pendingDatabaseTasks.getFirst().run();
            remoteSynchronizer.handleRemoteMetaDataChange();

            assertEquals(2, pendingDatabaseTasks.size());
        } finally {
            remoteSynchronizer.closeSharedDatabase();
        }
    }

    @Test
    void metadataNotificationDuringReadSchedulesFollowUp() throws Exception {
        CountDownLatch firstMetadataReadFinished = new CountDownLatch(1);
        CountDownLatch allowFirstMetadataReadToReturn = new CountDownLatch(1);
        CountDownLatch secondMetadataReadFinished = new CountDownLatch(1);
        AtomicInteger metadataReadCount = new AtomicInteger();
        AtomicInteger groupApplicationCount = new AtomicInteger();
        BlockingQueue<Runnable> pendingDatabaseTasks = new LinkedBlockingQueue<>();
        BibDatabase remoteDatabase = new BibDatabase();
        BibDatabaseContext remoteContext = new BibDatabaseContext(remoteDatabase);
        GroupTreeNode groupRoot = new GroupTreeNode(new ExplicitGroup("All entries", GroupHierarchyType.INDEPENDENT, ','));
        groupRoot.addSubgroup(new ExplicitGroup("Group A", GroupHierarchyType.INDEPENDENT, ','));
        MetaData groupMetaData = new MetaData();
        groupMetaData.setGroups(groupRoot);
        Map<String, String> groupSnapshot = MetaDataSerializer.getSerializedStringMap(groupMetaData, pattern);
        FieldPreferences fieldPreferences = mock(FieldPreferences.class);
        when(fieldPreferences.getNonWrappableFields()).thenReturn(FXCollections.observableArrayList());

        try (ExecutorService taskExecutor = Executors.newVirtualThreadPerTaskExecutor()) {
            DBMSSynchronizer remoteSynchronizer = new DBMSSynchronizer(
                    remoteContext,
                    connectorTest.getTestDBMSConnection(),
                    ',',
                    fieldPreferences,
                    pattern,
                    new DummyFileUpdateMonitor(),
                    "UserAndHost",
                    new VirtualThreadTaskExecutor(),
                    Runnable::run,
                    pendingDatabaseTasks::add,
                    offlineChangesDirectory) {
                @Override
                Map<String, String> readSharedMetaData() throws SQLException {
                    if (metadataReadCount.incrementAndGet() == 1) {
                        firstMetadataReadFinished.countDown();
                        try {
                            if (!allowFirstMetadataReadToReturn.await(5, TimeUnit.SECONDS)) {
                                throw new SQLException("Timed out waiting to resume the first metadata read");
                            }
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            throw new SQLException("Interrupted while holding the first metadata read", e);
                        }
                    } else {
                        secondMetadataReadFinished.countDown();
                    }
                    return groupSnapshot;
                }
            };
            remoteDatabase.registerListener(remoteSynchronizer);
            remoteSynchronizer.openSharedDatabase();
            remoteContext.getMetaData().registerListener(new Object() {
                @Subscribe
                public void onGroupUpdated(GroupUpdatedEvent event) {
                    groupApplicationCount.incrementAndGet();
                }
            });

            try {
                remoteSynchronizer.handleRemoteMetaDataChange();
                Runnable firstDatabaseTask = pendingDatabaseTasks.poll(5, TimeUnit.SECONDS);
                assertNotNull(firstDatabaseTask);
                Future<?> firstRead = taskExecutor.submit(firstDatabaseTask);
                assertTrue(firstMetadataReadFinished.await(5, TimeUnit.SECONDS));

                remoteSynchronizer.handleRemoteMetaDataChange();
                allowFirstMetadataReadToReturn.countDown();

                firstRead.get(5, TimeUnit.SECONDS);
                assertEquals(1, pendingDatabaseTasks.size());
                Runnable secondDatabaseTask = pendingDatabaseTasks.poll(5, TimeUnit.SECONDS);
                assertNotNull(secondDatabaseTask);
                taskExecutor.submit(secondDatabaseTask).get(5, TimeUnit.SECONDS);
                assertTrue(secondMetadataReadFinished.await(5, TimeUnit.SECONDS));
                assertEquals(2, metadataReadCount.get());
                assertEquals(Optional.of(groupRoot), remoteContext.getMetaData().getGroups());
                assertEquals(1, groupApplicationCount.get());
            } finally {
                allowFirstMetadataReadToReturn.countDown();
                remoteSynchronizer.closeSharedDatabase();
            }
        }
    }

    @Test
    void remoteGroupDeletionIsAppliedAfterLocalGroupWrite() throws Exception {
        BlockingQueue<Runnable> pendingDatabaseTasks = new LinkedBlockingQueue<>();
        BibDatabaseContext remoteContext = new BibDatabaseContext();
        FieldPreferences fieldPreferences = mock(FieldPreferences.class);
        when(fieldPreferences.getNonWrappableFields()).thenReturn(FXCollections.observableArrayList());
        DBMSSynchronizer remoteSynchronizer = new DBMSSynchronizer(
                remoteContext,
                connectorTest.getTestDBMSConnection(),
                ',',
                fieldPreferences,
                pattern,
                new DummyFileUpdateMonitor(),
                "UserAndHost",
                new VirtualThreadTaskExecutor(),
                Runnable::run,
                pendingDatabaseTasks::add,
                offlineChangesDirectory);
        remoteContext.getMetaData().registerListener(remoteSynchronizer);
        remoteSynchronizer.openSharedDatabase();

        try {
            Map<String, String> initialSnapshot = dbmsProcessor.getSharedMetaData();
            GroupTreeNode groupRoot = new GroupTreeNode(new ExplicitGroup("All entries", GroupHierarchyType.INDEPENDENT, ','));
            groupRoot.addSubgroup(new ExplicitGroup("Group A", GroupHierarchyType.INDEPENDENT, ','));
            remoteContext.getMetaData().setGroups(groupRoot);
            String expectedGroupTree = MetaDataSerializer.getSerializedStringMap(remoteContext.getMetaData(), pattern).get(MetaData.GROUPSTREE);
            assertNotNull(expectedGroupTree);

            Runnable localWrite = pendingDatabaseTasks.poll(5, TimeUnit.SECONDS);
            assertNotNull(localWrite);
            localWrite.run();
            assertEquals(expectedGroupTree, dbmsProcessor.getSharedMetaData().get(MetaData.GROUPSTREE));

            dbmsProcessor.setSharedMetaData(initialSnapshot);
            remoteSynchronizer.handleRemoteMetaDataChange();
            Runnable remotePull = pendingDatabaseTasks.poll(5, TimeUnit.SECONDS);
            assertNotNull(remotePull);
            remotePull.run();

            assertEquals(Optional.empty(), remoteContext.getMetaData().getGroups());
        } finally {
            remoteSynchronizer.closeSharedDatabase();
        }
    }

    @Test
    void remoteSnapshotReadBeforeLocalGroupCreationDoesNotClearTheGroup() throws Exception {
        BlockingQueue<Runnable> pendingModelUpdates = new LinkedBlockingQueue<>();
        BibDatabaseContext remoteContext = new BibDatabaseContext();
        FieldPreferences fieldPreferences = mock(FieldPreferences.class);
        when(fieldPreferences.getNonWrappableFields()).thenReturn(FXCollections.observableArrayList());
        DBMSSynchronizer remoteSynchronizer = new DBMSSynchronizer(
                remoteContext,
                connectorTest.getTestDBMSConnection(),
                ',',
                fieldPreferences,
                pattern,
                new DummyFileUpdateMonitor(),
                "UserAndHost",
                new VirtualThreadTaskExecutor(),
                pendingModelUpdates::add,
                Runnable::run,
                offlineChangesDirectory);
        remoteContext.getMetaData().registerListener(remoteSynchronizer);
        remoteSynchronizer.openSharedDatabase();

        try {
            Map<String, String> changedSnapshot = new HashMap<>(dbmsProcessor.getSharedMetaData());
            changedSnapshot.put(MetaData.DATABASE_TYPE, "biblatex;");
            dbmsProcessor.setSharedMetaData(changedSnapshot);
            remoteSynchronizer.handleRemoteMetaDataChange();
            Runnable staleModelUpdate = pendingModelUpdates.poll(5, TimeUnit.SECONDS);
            assertNotNull(staleModelUpdate);

            GroupTreeNode groupRoot = new GroupTreeNode(new ExplicitGroup("All entries", GroupHierarchyType.INDEPENDENT, ','));
            groupRoot.addSubgroup(new ExplicitGroup("Group A", GroupHierarchyType.INDEPENDENT, ','));
            remoteContext.getMetaData().setGroups(groupRoot);
            String expectedGroupTree = MetaDataSerializer.getSerializedStringMap(remoteContext.getMetaData(), pattern).get(MetaData.GROUPSTREE);
            assertNotNull(expectedGroupTree);

            staleModelUpdate.run();
            assertEquals(Optional.of(groupRoot), remoteContext.getMetaData().getGroups());

            remoteContext.getMetaData().setMode(BibDatabaseMode.BIBTEX);
            assertEquals(expectedGroupTree, dbmsProcessor.getSharedMetaData().get(MetaData.GROUPSTREE));
        } finally {
            remoteSynchronizer.closeSharedDatabase();
        }
    }

    @Test
    void remoteSnapshotWithoutGroupsKeepsGroupsWhoseWriteFailed() throws Exception {
        BlockingQueue<Runnable> pendingDatabaseTasks = new LinkedBlockingQueue<>();
        BibDatabaseContext remoteContext = new BibDatabaseContext();
        FieldPreferences fieldPreferences = mock(FieldPreferences.class);
        when(fieldPreferences.getNonWrappableFields()).thenReturn(FXCollections.observableArrayList());
        DBMSSynchronizer remoteSynchronizer = new DBMSSynchronizer(
                remoteContext,
                connectorTest.getTestDBMSConnection(),
                ',',
                fieldPreferences,
                pattern,
                new DummyFileUpdateMonitor(),
                "UserAndHost",
                new VirtualThreadTaskExecutor(),
                Runnable::run,
                pendingDatabaseTasks::add,
                offlineChangesDirectory) {
            @Override
            void writeSharedMetaDataToDatabase(Map<String, String> serializedMetaData) throws SQLException {
                throw new SQLException("Simulated write failure on a live connection");
            }
        };
        remoteContext.getMetaData().registerListener(remoteSynchronizer);
        remoteSynchronizer.openSharedDatabase();

        try {
            GroupTreeNode groupRoot = new GroupTreeNode(new ExplicitGroup("All entries", GroupHierarchyType.INDEPENDENT, ','));
            groupRoot.addSubgroup(new ExplicitGroup("Group A", GroupHierarchyType.INDEPENDENT, ','));
            remoteContext.getMetaData().setGroups(groupRoot);
            Runnable failingLocalWrite = pendingDatabaseTasks.poll(5, TimeUnit.SECONDS);
            assertNotNull(failingLocalWrite);
            failingLocalWrite.run();

            Map<String, String> changedSnapshot = new HashMap<>(dbmsProcessor.getSharedMetaData());
            changedSnapshot.put(MetaData.DATABASE_TYPE, "biblatex;");
            dbmsProcessor.setSharedMetaData(changedSnapshot);
            remoteSynchronizer.handleRemoteMetaDataChange();
            Runnable remotePull = pendingDatabaseTasks.poll(5, TimeUnit.SECONDS);
            assertNotNull(remotePull);
            remotePull.run();

            assertEquals(Optional.of(BibDatabaseMode.BIBLATEX), remoteContext.getMetaData().getMode());
            assertEquals(Optional.of(groupRoot), remoteContext.getMetaData().getGroups());
        } finally {
            remoteSynchronizer.closeSharedDatabase();
        }
    }

    @Test
    void entriesRemovedEventListener() throws SQLException {
        BibEntry bibEntry = createExampleBibEntry(1);
        bibDatabase.insertEntry(bibEntry);

        List<BibEntry> actualEntries = dbmsProcessor.getSharedEntries();
        assertEquals(1, actualEntries.size());
        assertEquals(bibEntry, actualEntries.getFirst());

        bibDatabase.removeEntry(bibEntry);
        actualEntries = dbmsProcessor.getSharedEntries();

        assertEquals(0, actualEntries.size());

        bibDatabase.insertEntry(bibEntry);
        bibDatabase.removeEntry(bibEntry, EntriesEventSource.SHARED);

        actualEntries = dbmsProcessor.getSharedEntries();
        assertEquals(1, actualEntries.size());
        assertEquals(bibEntry, actualEntries.getFirst());
    }

    // [utest->req~shared-database.atomic-entry-replacement~1]
    @Test
    void replacingEntryUpdatesTheExistingSharedEntry() throws SQLException {
        BibEntry entry = createExampleBibEntry(1);
        bibDatabase.insertEntry(entry);
        int sharedId = entry.getSharedBibEntryData().getSharedIdAsInt();
        BibEntry original = new BibEntry(entry);
        BibEntry replacement = new BibEntry(entry).withField(StandardField.TITLE, "Accepted title");
        UndoableReplaceEntry change = new UndoableReplaceEntry(bibDatabase, entry, replacement);

        change.apply();
        assertEquals(List.of(replacement), dbmsProcessor.getSharedEntries());
        assertEquals(Map.of(sharedId, 2), dbmsProcessor.getSharedIDVersionMapping());

        change.inverted().apply();
        assertEquals(List.of(original), dbmsProcessor.getSharedEntries());
        assertEquals(Map.of(sharedId, 3), dbmsProcessor.getSharedIDVersionMapping());

        change.apply();
        assertEquals(List.of(replacement), dbmsProcessor.getSharedEntries());
        assertEquals(Map.of(sharedId, 4), dbmsProcessor.getSharedIDVersionMapping());
    }

    // [utest->req~shared-database.atomic-entry-replacement~1]
    @Test
    void replacingEntryWithOutdatedVersionIsReportedAsConflict() throws Exception {
        BibEntry entry = createExampleBibEntry(1);
        bibDatabase.insertEntry(entry);
        BibEntry remoteEntry = dbmsProcessor.getSharedEntries().getFirst();
        remoteEntry.setField(StandardField.TITLE, "Changed by another client");
        dbmsProcessor.updateEntry(remoteEntry);
        SynchronizationEventListenerTest events = new SynchronizationEventListenerTest();
        dbmsSynchronizer.registerListener(events);
        BibEntry replacement = new BibEntry(entry).withField(StandardField.TITLE, "Accepted title");

        new UndoableReplaceEntry(bibDatabase, entry, replacement).apply();

        assertEquals(List.of(remoteEntry), dbmsProcessor.getSharedEntries());
        assertEquals(List.of(replacement), bibDatabase.getEntries());
        assertNotNull(events.getUpdateRefusedEvent());
        assertEquals(replacement, events.getUpdateRefusedEvent().localBibEntry());
        assertEquals(remoteEntry, events.getUpdateRefusedEvent().sharedBibEntry());
    }

    // [utest->req~shared-database.atomic-entry-replacement~1]
    @Test
    void undoingReplacementKeepsPulledChangeOfAnotherClient() throws Exception {
        BibEntry entry = createExampleBibEntry(1);
        bibDatabase.insertEntry(entry);
        BibEntry replacement = new BibEntry(entry).withField(StandardField.TITLE, "Accepted title");
        UndoableReplaceEntry change = new UndoableReplaceEntry(bibDatabase, entry, replacement);
        change.apply();
        BibEntry remoteEntry = dbmsProcessor.getSharedEntries().getFirst();
        remoteEntry.setField(StandardField.TITLE, "Changed by another client");
        dbmsProcessor.updateEntry(remoteEntry);
        dbmsSynchronizer.synchronizeLocalDatabase();

        assertFalse(change.inverted().apply().complete());

        assertEquals(List.of(remoteEntry), bibDatabase.getEntries());
        assertEquals(List.of(remoteEntry), dbmsProcessor.getSharedEntries());
    }

    // [utest->req~shared-database.atomic-entry-replacement~1]
    @Test
    void replacingEntriesWhileDisconnectedIsSynchronizedAfterReconnect() throws Exception {
        BibDatabase database = new BibDatabase();
        DBMSConnection connection = connectorTest.getTestDBMSConnection();
        DBMSSynchronizer synchronizer = newSynchronousSynchronizer(new BibDatabaseContext(database), connection);
        synchronizer.openSharedDatabase();
        try {
            BibEntry sharedEntry = createExampleBibEntry(1);
            database.insertEntry(sharedEntry);
            int sharedId = sharedEntry.getSharedBibEntryData().getSharedIdAsInt();
            connection.getConnection().close();
            BibEntry unsharedEntry = new BibEntry(StandardEntryType.Book).withField(StandardField.TITLE, "Added offline");
            database.insertEntry(unsharedEntry);

            BibEntry sharedReplacement = new BibEntry(sharedEntry).withField(StandardField.TITLE, "Accepted title");
            BibEntry unsharedReplacement = new BibEntry(unsharedEntry).withField(StandardField.TITLE, "Accepted offline title");
            new UndoableReplaceEntry(database, sharedEntry, sharedReplacement).apply();
            new UndoableReplaceEntry(database, unsharedEntry, unsharedReplacement).apply();

            waitUntil(() -> OfflineChanges.load(offlineChangesDirectory, connection.getProperties()).isEmpty());
            assertEquals(List.of(sharedReplacement, unsharedReplacement), dbmsProcessor.getSharedEntries());
            assertEquals(Optional.of(sharedReplacement), dbmsProcessor.getSharedEntry(sharedId));
            assertEquals(List.of(sharedReplacement, unsharedReplacement), database.getEntries());
        } finally {
            synchronizer.closeSharedDatabase();
        }
    }

    @Test
    void metaDataChangedEventListener() throws SQLException {
        MetaData testMetaData = new MetaData();
        testMetaData.registerListener(dbmsSynchronizer);
        dbmsSynchronizer.setMetaData(testMetaData);
        testMetaData.setMode(BibDatabaseMode.BIBTEX);

        Map<String, String> expectedMap = MetaDataSerializer.getSerializedStringMap(testMetaData, pattern);
        // A metadata notification can apply the database-owned schema version before this assertion.
        // It is not part of the local metadata change tested here.
        expectedMap.remove(MetaData.VERSION_DB_STRUCT);
        Map<String, String> actualMap = dbmsProcessor.getSharedMetaData();
        actualMap.remove(MetaData.VERSION_DB_STRUCT);

        assertEquals(expectedMap, actualMap);
    }

    @Test
    void initializeDatabases() throws DatabaseNotSupportedException, SQLException {
        dbmsSynchronizer.initializeDatabases();
        assertTrue(dbmsProcessor.checkBaseIntegrity());
        dbmsSynchronizer.initializeDatabases();
        assertTrue(dbmsProcessor.checkBaseIntegrity());
    }

    @Test
    void synchronizeLocalDatabaseWithEntryRemoval() throws SQLException {
        List<BibEntry> expectedBibEntries = Arrays.asList(createExampleBibEntry(1), createExampleBibEntry(2));

        dbmsProcessor.insertEntry(expectedBibEntries.getFirst());
        dbmsProcessor.insertEntry(expectedBibEntries.get(1));

        assertTrue(bibDatabase.getEntries().isEmpty());

        dbmsSynchronizer.synchronizeLocalDatabase();

        assertEquals(expectedBibEntries, bibDatabase.getEntries());

        dbmsProcessor.removeEntries(List.of(expectedBibEntries.getFirst()));

        expectedBibEntries = List.of(expectedBibEntries.get(1));

        dbmsSynchronizer.synchronizeLocalDatabase();

        assertEquals(expectedBibEntries, bibDatabase.getEntries());
    }

    @Test
    void synchronizeLocalDatabaseWithEntryUpdate() throws SQLException, OfflineLockException, SharedEntryNotPresentException {
        BibEntry bibEntry = createExampleBibEntry(1);
        bibDatabase.insertEntry(bibEntry);
        assertEquals(List.of(bibEntry), bibDatabase.getEntries());

        BibEntry modifiedBibEntry = createExampleBibEntry(1)
                .withField(new UnknownField("custom"), "custom value");
        modifiedBibEntry.clearField(StandardField.TITLE);
        modifiedBibEntry.setType(StandardEntryType.Article);

        dbmsProcessor.updateEntry(modifiedBibEntry);
        assertEquals(1, modifiedBibEntry.getSharedBibEntryData().getSharedIdAsInt());
        dbmsSynchronizer.synchronizeLocalDatabase();

        assertEquals(List.of(modifiedBibEntry), bibDatabase.getEntries());
        assertEquals(List.of(modifiedBibEntry), dbmsProcessor.getSharedEntries());
    }

    @Test
    void updateEntryDoesNotModifyLocalDatabase() throws SQLException, OfflineLockException, SharedEntryNotPresentException {
        BibEntry bibEntry = createExampleBibEntry(1);
        bibDatabase.insertEntry(bibEntry);
        assertEquals(List.of(bibEntry), bibDatabase.getEntries());

        BibEntry modifiedBibEntry = createExampleBibEntry(1)
                .withField(new UnknownField("custom"), "custom value");
        modifiedBibEntry.clearField(StandardField.TITLE);
        modifiedBibEntry.setType(StandardEntryType.Article);

        dbmsProcessor.updateEntry(modifiedBibEntry);

        assertEquals(List.of(bibEntry), bibDatabase.getEntries());
        assertEquals(List.of(modifiedBibEntry), dbmsProcessor.getSharedEntries());
    }

    @Test
    void applyMetaData() {
        BibEntry bibEntry = createExampleBibEntry(1);
        bibDatabase.insertEntry(bibEntry);

        MetaData testMetaData = new MetaData();
        testMetaData.setSaveActions(new FieldFormatterCleanupActions(true, List.of(new FieldFormatterCleanup(StandardField.AUTHOR, new LowerCaseFormatter()))));
        dbmsSynchronizer.setMetaData(testMetaData);

        dbmsSynchronizer.applyMetaData();

        assertEquals("wirthlin, michael j1", bibEntry.getField(StandardField.AUTHOR).get());
    }

    @Test
    void failedPullKeepsLocalEntries() throws SQLException {
        BibEntry bibEntry = createExampleBibEntry(1);
        bibDatabase.insertEntry(bibEntry);

        // Make the pull's query fail although the connection itself is fine
        dbmsConnection.getConnection().createStatement().executeUpdate("ALTER TABLE jabref.entry RENAME TO entry_unavailable");
        dbmsSynchronizer.synchronizeLocalDatabase();

        assertEquals(List.of(bibEntry), bibDatabase.getEntries());
    }

    @Test
    void pullDoesNotRemoveEntryInsertedWhileApplying() throws Exception {
        List<Runnable> remoteUpdates = new ArrayList<>();
        BibDatabase database = new BibDatabase();
        BibDatabaseContext context = new BibDatabaseContext(database);
        FieldPreferences fieldPreferences = mock(FieldPreferences.class);
        when(fieldPreferences.getNonWrappableFields()).thenReturn(FXCollections.observableArrayList());
        // Database work synchronous, model updates captured
        DBMSSynchronizer synchronizer = new DBMSSynchronizer(context, connectorTest.getTestDBMSConnection(), ',', fieldPreferences, pattern, new DummyFileUpdateMonitor(), "UserAndHost", new VirtualThreadTaskExecutor(), remoteUpdates::add, Runnable::run, offlineChangesDirectory);
        database.registerListener(synchronizer);
        synchronizer.openSharedDatabase();

        try {
            // The fetch happens now, the apply is captured
            synchronizer.synchronizeLocalDatabase();
            assertEquals(1, remoteUpdates.size());

            // Meanwhile the user adds an entry, which reaches the database before the apply runs
            BibEntry newEntry = createExampleBibEntry(1);
            database.insertEntry(newEntry);
            assertEquals(1, dbmsProcessor.getSharedEntries().size());

            remoteUpdates.getFirst().run();

            assertEquals(List.of(newEntry), database.getEntries());
        } finally {
            synchronizer.closeSharedDatabase();
        }
    }

    /// Awaits an asynchronously arriving state change (reconnect-thread work) with a bounded deadline.
    private static void waitUntil(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.currentTimeMillis() + Duration.ofSeconds(15).toMillis();
        while (!condition.getAsBoolean() && (System.currentTimeMillis() < deadline)) {
            Thread.sleep(50);
        }
    }

    private DBMSSynchronizer newSynchronousSynchronizer(BibDatabaseContext context, DatabaseConnection connection) {
        FieldPreferences fieldPreferences = mock(FieldPreferences.class);
        when(fieldPreferences.getNonWrappableFields()).thenReturn(FXCollections.observableArrayList());
        DBMSSynchronizer synchronizer = new DBMSSynchronizer(context, connection, ',', fieldPreferences, pattern, new DummyFileUpdateMonitor(), "UserAndHost", new VirtualThreadTaskExecutor(), Runnable::run, Runnable::run, offlineChangesDirectory);
        context.getDatabase().registerListener(synchronizer);
        return synchronizer;
    }

    @Test
    void changesMadeWhileDisconnectedAreSynchronizedAfterReconnect() throws Exception {
        BibDatabase database = new BibDatabase();
        DBMSConnection connection = connectorTest.getTestDBMSConnection();
        DBMSSynchronizer synchronizer = newSynchronousSynchronizer(new BibDatabaseContext(database), connection);
        synchronizer.openSharedDatabase();
        try {
            BibEntry entry = createExampleBibEntry(1);
            database.insertEntry(entry);
            int sharedId = entry.getSharedBibEntryData().getSharedIdAsInt();

            // The connection dies underneath the synchronizer
            connection.getConnection().close();
            entry.setField(StandardField.TITLE, "Edited while disconnected");
            BibEntry added = createExampleBibEntry(2);
            database.insertEntry(added);

            // Both changes are recorded on disk, not written
            assertTrue(Files.exists(offlineChangesDirectory.resolve(OfflineChanges.fileName(connection.getProperties()))));
            assertEquals(Optional.of("The nano processor1"), dbmsProcessor.getSharedEntry(sharedId).map(shared -> shared.getField(StandardField.TITLE).orElseThrow()));

            // Typing after the record: the GUI marks such micro-edits as filtered, they stay buffered
            entry.setField(StandardField.TITLE, "Typed after the record", EntriesEventSource.SHARED);
            FieldChangedEvent microEdit = new FieldChangedEvent(entry, StandardField.TITLE, "Edited while disconnected", "Typed after the record");
            microEdit.setFiltered(true);
            synchronizer.listen(microEdit);

            // The reconnect loop finds the database again and writes them; the pending records are
            // dropped one by one as they are written.
            waitUntil(() -> OfflineChanges.load(offlineChangesDirectory, connection.getProperties()).isEmpty());
            assertTrue(OfflineChanges.load(offlineChangesDirectory, connection.getProperties()).isEmpty());
            // The local entry (including what was typed since the record) is what reaches the database
            assertEquals(Optional.of("Typed after the record"), dbmsProcessor.getSharedEntry(sharedId).map(shared -> shared.getField(StandardField.TITLE).orElseThrow()));
            assertEquals(2, dbmsProcessor.getSharedEntries().size());
        } finally {
            synchronizer.closeSharedDatabase();
        }
    }

    @Test
    void recordedChangesAreSynchronizedOnNextConnect() throws Exception {
        BibEntry sharedEntry = createExampleBibEntry(1);
        dbmsProcessor.insertEntry(sharedEntry);
        int sharedId = sharedEntry.getSharedBibEntryData().getSharedIdAsInt();

        // What an earlier session left behind: an edit against version 1 and a new entry
        DBMSConnection connection = connectorTest.getTestDBMSConnection();
        OfflineChanges recorded = OfflineChanges.load(offlineChangesDirectory, connection.getProperties());
        BibEntry editedOffline = createExampleBibEntry(1).withField(StandardField.TITLE, "Edited in an earlier session");
        recorded.recordChange(editedOffline);
        recorded.recordInsert(List.of(createExampleBibEntry(2)));

        BibDatabase database = new BibDatabase();
        DBMSSynchronizer synchronizer = newSynchronousSynchronizer(new BibDatabaseContext(database), connection);
        synchronizer.openSharedDatabase();
        try {
            assertEquals(2, database.getEntryCount());
            assertEquals(Optional.of("Edited in an earlier session"), dbmsProcessor.getSharedEntry(sharedId).map(shared -> shared.getField(StandardField.TITLE).orElseThrow()));
            assertEquals(2, dbmsProcessor.getSharedEntries().size());
            assertTrue(OfflineChanges.load(offlineChangesDirectory, connection.getProperties()).isEmpty());
        } finally {
            synchronizer.closeSharedDatabase();
        }
    }

    @Test
    void recordedChangeAgainstOutdatedVersionIsReportedAsConflict() throws Exception {
        BibEntry sharedEntry = createExampleBibEntry(1);
        dbmsProcessor.insertEntry(sharedEntry);
        // Recorded against version 1 ...
        DBMSConnection connection = connectorTest.getTestDBMSConnection();
        OfflineChanges.load(offlineChangesDirectory, connection.getProperties())
                      .recordChange(createExampleBibEntry(1).withField(StandardField.TITLE, "Edited offline"));
        // ... but another client changed the entry meanwhile
        sharedEntry.setField(StandardField.TITLE, "Changed by another client");
        dbmsProcessor.updateEntry(sharedEntry);

        BibDatabase database = new BibDatabase();
        DBMSSynchronizer synchronizer = newSynchronousSynchronizer(new BibDatabaseContext(database), connection);
        SynchronizationEventListenerTest events = new SynchronizationEventListenerTest();
        synchronizer.registerListener(events);
        synchronizer.openSharedDatabase();
        try {
            assertNotNull(events.getUpdateRefusedEvent());
            assertEquals(Optional.of("Edited offline"), events.getUpdateRefusedEvent().localBibEntry().getField(StandardField.TITLE));
            assertEquals(Optional.of("Changed by another client"), events.getUpdateRefusedEvent().sharedBibEntry().getField(StandardField.TITLE));
            // The local entry keeps the offline edit for the merge
            assertEquals(Optional.of("Edited offline"), database.getEntries().getFirst().getField(StandardField.TITLE));
        } finally {
            synchronizer.closeSharedDatabase();
        }
    }

    @Test
    void recordedGroupDeletionIsAppliedLocallyOnNextConnect() throws Exception {
        MetaData groupedMetaData = new MetaData();
        GroupTreeNode groupRoot = new GroupTreeNode(new ExplicitGroup("All entries", GroupHierarchyType.INDEPENDENT, ','));
        groupRoot.addSubgroup(new ExplicitGroup("Group A", GroupHierarchyType.INDEPENDENT, ','));
        groupedMetaData.setGroups(groupRoot);
        Map<String, String> base = Map.of("databaseType", "bibtex;",
                MetaData.GROUPSTREE, MetaDataSerializer.getSerializedStringMap(groupedMetaData, pattern).get(MetaData.GROUPSTREE));
        dbmsProcessor.setSharedMetaData(base);
        DBMSConnection connection = connectorTest.getTestDBMSConnection();
        // An earlier session deleted all groups while offline
        OfflineChanges.load(offlineChangesDirectory, connection.getProperties())
                      .recordMetaData(Map.of("databaseType", "bibtex;"), base);

        BibDatabaseContext context = new BibDatabaseContext(new BibDatabase());
        DBMSSynchronizer synchronizer = newSynchronousSynchronizer(context, connection);
        synchronizer.openSharedDatabase();
        try {
            assertFalse(dbmsProcessor.getSharedMetaData().containsKey(MetaData.GROUPSTREE));
            assertEquals(Optional.empty(), context.getMetaData().getGroups());
        } finally {
            synchronizer.closeSharedDatabase();
        }
    }

    @Test
    void remoteGroupAndMigrationChoiceDeletionBeforeRestartIsAppliedLocally() throws Exception {
        GroupTreeNode groupRoot = new GroupTreeNode(new ExplicitGroup("All entries", GroupHierarchyType.INDEPENDENT, ','));
        groupRoot.addSubgroup(new ExplicitGroup("Group A", GroupHierarchyType.INDEPENDENT, ','));
        MetaData groupedMetaData = new MetaData();
        groupedMetaData.setGroups(groupRoot);
        groupedMetaData.setSkippedMigrations(List.of("markings"));
        Map<String, String> groupedSnapshot = MetaDataSerializer.getSerializedStringMap(groupedMetaData, pattern);
        dbmsProcessor.setSharedMetaData(groupedSnapshot);

        DBMSSynchronizer initialSynchronizer = newSynchronousSynchronizer(new BibDatabaseContext(new BibDatabase()), connectorTest.getTestDBMSConnection());
        try {
            initialSynchronizer.openSharedDatabase();
        } finally {
            initialSynchronizer.closeSharedDatabase();
        }

        BibDatabaseContext context = new BibDatabaseContext(new BibDatabase());
        context.getMetaData().setGroups(groupRoot);
        context.getMetaData().setSkippedMigrations(List.of("markings"));
        // Another client deletes the groups while this library is closed.
        dbmsProcessor.setSharedMetaData(Map.of("databaseType", "bibtex;"));

        DBMSConnection connection = connectorTest.getTestDBMSConnection();
        DBMSSynchronizer synchronizer = newSynchronousSynchronizer(context, connection);
        synchronizer.openSharedDatabase();
        try {
            assertEquals(Optional.empty(), context.getMetaData().getGroups());
            assertEquals(List.of(), context.getMetaData().getSkippedMigrations());
        } finally {
            synchronizer.closeSharedDatabase();
        }
    }

    @Test
    void recordedMetaDataIsMergedWithWhatOtherClientsChangedMeanwhile() throws Exception {
        Map<String, String> base = Map.of("databaseType", "bibtex;");
        dbmsProcessor.setSharedMetaData(base);
        DBMSConnection connection = connectorTest.getTestDBMSConnection();
        // An earlier session protected the library while offline ...
        OfflineChanges.load(offlineChangesDirectory, connection.getProperties())
                      .recordMetaData(Map.of("databaseType", "bibtex;", "protectedFlag", "true;"), base);
        // ... while another client set a citation key pattern
        dbmsProcessor.setSharedMetaData(Map.of("databaseType", "bibtex;", "keypatterndefault", "[auth];"));

        BibDatabaseContext context = new BibDatabaseContext(new BibDatabase());
        DBMSSynchronizer synchronizer = newSynchronousSynchronizer(context, connection);
        synchronizer.openSharedDatabase();
        try {
            Map<String, String> sharedMetaData = new HashMap<>(dbmsProcessor.getSharedMetaData());
            sharedMetaData.remove("VersionDBStructure");
            assertEquals(Map.of("databaseType", "bibtex;", "protectedFlag", "true;", "keypatterndefault", "[auth];"), sharedMetaData);
            assertTrue(context.getMetaData().isProtected());
            assertEquals(Optional.of("[auth]"), context.getMetaData().getDefaultCiteKeyPattern());
            assertTrue(OfflineChanges.load(offlineChangesDirectory, connection.getProperties()).isEmpty());
        } finally {
            synchronizer.closeSharedDatabase();
        }
    }
}
