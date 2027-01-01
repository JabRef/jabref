package org.jabref.gui;

import java.io.IOException;
import java.lang.ref.Reference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;
import java.util.stream.IntStream;

import javafx.application.Platform;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.layout.HBox;

import org.jabref.gui.clipboard.ClipBoardManager;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.dialogs.AutosaveUiManager;
import org.jabref.gui.exporter.SaveDatabaseAction;
import org.jabref.gui.externalfiletype.ExternalFileTypes;
import org.jabref.gui.frame.ExternalApplicationsPreferences;
import org.jabref.gui.groups.GroupsPreferences;
import org.jabref.gui.keyboard.KeyBindingRepository;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.preferences.JabRefGuiPreferences;
import org.jabref.gui.search.SearchType;
import org.jabref.gui.testutils.JavaFxExtension;
import org.jabref.gui.undo.GuiUndoManager;
import org.jabref.gui.undo.RedoAction;
import org.jabref.gui.undo.UndoAction;
import org.jabref.gui.util.BindingsHelper;
import org.jabref.logic.ai.AiService;
import org.jabref.logic.citationkeypattern.GlobalCitationKeyPatterns;
import org.jabref.logic.cleanup.FieldFormatterCleanup;
import org.jabref.logic.cleanup.FieldFormatterCleanupActions;
import org.jabref.logic.formatter.casechanger.LowerCaseFormatter;
import org.jabref.logic.git.util.GitHandlerRegistry;
import org.jabref.logic.importer.ParserResult;
import org.jabref.logic.journals.JournalAbbreviationRepository;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.search.sqlbased.PostgresServer;
import org.jabref.logic.shared.DBMSConnectionPropertiesBuilder;
import org.jabref.logic.shared.DatabaseLocation;
import org.jabref.logic.shared.DatabaseSynchronizer;
import org.jabref.logic.undo.JabRefUndoManager;
import org.jabref.logic.undo.UndoManager;
import org.jabref.logic.util.BackgroundTask;
import org.jabref.logic.util.CurrentThreadTaskExecutor;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.logic.util.io.FileSnapshot;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryTypesManager;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.types.StandardEntryType;
import org.jabref.model.search.SearchDisplayMode;
import org.jabref.model.search.query.SearchQuery;
import org.jabref.model.undo.UndoableFieldChange;
import org.jabref.model.util.DummyFileUpdateMonitor;
import org.jabref.model.util.FileUpdateMonitor;

import com.airhacks.afterburner.injection.Injector;
import com.tobiasdiez.easybind.Subscription;
import one.jpro.jmemorybuddy.JMemoryBuddy;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Answers;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/// Closing a library has to release the tab that showed it.
///
/// The [StateManager] outlives every library, so whatever it still points at after a close stays for
/// the rest of the session - the tab, its table model, its [BibDatabaseContext] and all its entries.
/// [LibraryTab#onClosed] is what has to prevent that.
@NullMarked
@ExtendWith(JavaFxExtension.class)
class LibraryTabRetentionTest {

    private GuiPreferences preferences;
    private StateManager stateManager;
    private TabPane tabPane;
    private int libraryCount;
    private DialogService dialogService = mock(DialogService.class);
    private TaskExecutor taskExecutor = new CurrentThreadTaskExecutor();
    /// Whether the state manager holds an undo manager; meaningful in tests opening one library only
    private volatile boolean hasUndoManager;

    @BeforeEach
    void setUp() {
        preferences = mock(GuiPreferences.class, Answers.RETURNS_DEEP_STUBS);
        when(preferences.getOwnerPreferences().getDefaultOwner()).thenReturn("owner");
        when(preferences.getAutoCompletePreferences().shouldAutoComplete()).thenReturn(true);
        when(preferences.getSearchPreferences().usePostgresSearchProperty()).thenReturn(new SimpleBooleanProperty(false));
        when(preferences.getSearchPreferences().isFulltext()).thenReturn(false);
        when(preferences.getFilePreferences().shouldCreateBackup()).thenReturn(false);
        ExternalApplicationsPreferences externalApplicationsPreferences = mock(ExternalApplicationsPreferences.class);
        when(externalApplicationsPreferences.getExternalFileTypes())
                .thenReturn(FXCollections.observableSet(new TreeSet<>(ExternalFileTypes.getDefaultExternalFileTypes())));
        when(preferences.getExternalApplicationsPreferences()).thenReturn(externalApplicationsPreferences);
        when(preferences.getKeyBindingRepository()).thenReturn(new KeyBindingRepository());
        when(preferences.getImporterPreferences().getCustomImporters()).thenReturn(FXCollections.observableSet());
        when(preferences.getMainTablePreferences().getColumnPreferences().getColumnSortOrder()).thenReturn(FXCollections.observableArrayList());
        when(preferences.getMainTablePreferences().getColumnPreferences().getColumns()).thenReturn(FXCollections.observableArrayList());

        // Real properties wherever the code under test registers a listener: a mock remembers the
        // listener it was handed, and Mockito's bookkeeping would then root everything that listener
        // captures - the very objects this test asserts are gone.
        when(preferences.getSearchPreferences().searchDisplayModeProperty()).thenReturn(new SimpleObjectProperty<>(SearchDisplayMode.FILTER));
        when(preferences.getGroupsPreferences()).thenReturn(GroupsPreferences.getDefault());
        when(preferences.getWorkspacePreferences()).thenReturn(WorkspacePreferences.getDefault());
        when(preferences.getFilePreferences().fulltextIndexLinkedFilesProperty()).thenReturn(new SimpleBooleanProperty(false));
        when(preferences.getMainTablePreferences().resizeColumnsToFitProperty()).thenReturn(new SimpleBooleanProperty(false));

        stateManager = new JabRefGuiStateManager() {
            @Override
            public GuiUndoManager getUndoManager(BibDatabaseContext context) {
                hasUndoManager = true;
                return super.getUndoManager(context);
            }

            @Override
            public void removeUndoManager(BibDatabaseContext context) {
                super.removeUndoManager(context);
                hasUndoManager = false;
            }
        };

        Injector.setModelOrService(TaskExecutor.class, new CurrentThreadTaskExecutor());
        Injector.setModelOrService(GuiPreferences.class, preferences);
        Injector.setModelOrService(DialogService.class, mock(DialogService.class));
        Injector.setModelOrService(NativeDesktop.class, mock(NativeDesktop.class));
        Injector.setModelOrService(StateManager.class, stateManager);
        Injector.setModelOrService(UndoManager.class, new JabRefUndoManager());
        Injector.setModelOrService(UndoAction.class, mock(UndoAction.class));
        Injector.setModelOrService(RedoAction.class, mock(RedoAction.class));
        Injector.setModelOrService(ClipBoardManager.class, mock(ClipBoardManager.class));
        Injector.setModelOrService(KeyBindingRepository.class, new KeyBindingRepository());
        Injector.setModelOrService(BibEntryTypesManager.class, new BibEntryTypesManager());
        Injector.setModelOrService(JournalAbbreviationRepository.class, mock(JournalAbbreviationRepository.class));
        Injector.setModelOrService(FileUpdateMonitor.class, new DummyFileUpdateMonitor());
        Injector.setModelOrService(GitHandlerRegistry.class, mock(GitHandlerRegistry.class));
    }

    @AfterEach
    void tearDown() {
        Injector.forgetAll();
    }

    /// Mirrors [org.jabref.gui.frame.JabRefFrame#initBindings]: the libraries the [StateManager]
    /// reports as open are the library tabs of the tab pane.
    private void setUpTabPane() {
        JavaFxExtension.invokeAndWait(() -> {
            tabPane = new TabPane();
            BindingsHelper.bindContentFiltered(tabPane.getTabs(), stateManager.getOpenDatabases(), LibraryTab.class::isInstance);
            // ... and the active library follows the selected tab, so closing one hands the state
            // manager the tab that takes over instead of leaving the closed one behind.
            com.tobiasdiez.easybind.EasyBind.subscribe(tabPane.getSelectionModel().selectedItemProperty(), selected -> {
                if (selected instanceof LibraryTab libraryTab) {
                    stateManager.setActiveDatabase(libraryTab.getBibDatabaseContext());
                    stateManager.activeTabProperty().set(Optional.of(libraryTab));
                    // The frame also binds the normal search result count to the selected library's table.
                    stateManager.searchResultSize(SearchType.NORMAL_SEARCH).bind(libraryTab.resultSizeProperty());
                } else {
                    stateManager.setActiveDatabase(null);
                    stateManager.activeTabProperty().set(Optional.empty());
                    stateManager.searchResultSize(SearchType.NORMAL_SEARCH).unbind();
                    stateManager.searchResultSize(SearchType.NORMAL_SEARCH).set(0);
                }
            });
        });
    }

    @Test
    void searchRunsInMemoryIfPostgresIsEnabledButNotRunning() throws SQLException {
        PostgresServer postgresServer = mock(PostgresServer.class);
        when(postgresServer.getConnection()).thenThrow(new SQLException("Postgres server is not running"));
        Injector.setModelOrService(PostgresServer.class, postgresServer);
        when(preferences.getSearchPreferences().usePostgresSearchProperty()).thenReturn(new SimpleBooleanProperty(true));
        setUpTabPane();

        LibraryTab tab = openTab();

        BibEntry entry = tab.getBibDatabaseContext().getEntries().getFirst();
        assertTrue(tab.getSearchContext().isEntryMatched(entry, new SearchQuery("title = Title")));
        closeTab(tab);
    }

    private LibraryTab openTab() {
        return openTab(false);
    }

    /// @param closeImmediately closes the tab in the same JavaFX pulse that created it, before the
    ///                         listener registrations it queued with `Platform.runLater` have run
    private LibraryTab openTab(boolean closeImmediately) {
        LibraryTabContainer tabContainer = mock(LibraryTabContainer.class);
        when(tabContainer.getLibraryTabs()).thenReturn(FXCollections.observableArrayList());

        BibDatabase database = new BibDatabase(List.of(
                new BibEntry(StandardEntryType.Article)
                        // Distinct content per library: BibDatabaseContext#equals compares content,
                        // and the open-database list removes by equality when a tab closes.
                        .withCitationKey("Author2021_" + libraryCount++)
                        .withField(StandardField.AUTHOR, "Author, A.")
                        .withField(StandardField.TITLE, "Title")));
        return openTab(new BibDatabaseContext(database), tabContainer, closeImmediately);
    }

    private LibraryTab openTab(BibDatabaseContext context, LibraryTabContainer tabContainer, boolean closeImmediately) {
        @Nullable LibraryTab[] created = new LibraryTab[1];
        JavaFxExtension.invokeAndWait(() -> {
            LibraryTab tab = LibraryTab.createLibraryTab(
                    context,
                    tabContainer,
                    dialogService,
                    mock(AiService.class, Answers.RETURNS_DEEP_STUBS),
                    preferences,
                    stateManager,
                    new DummyFileUpdateMonitor(),
                    new BibEntryTypesManager(),
                    mock(ClipBoardManager.class),
                    taskExecutor,
                    mock(GitHandlerRegistry.class));
            tabPane.getTabs().add(tab);
            tabPane.getSelectionModel().select(tab);
            if (closeImmediately) {
                tabPane.getTabs().remove(tab);
                Event.fireEvent(tab, new Event(tabPane, tab, Tab.CLOSED_EVENT));
            }
            created[0] = tab;
        });
        // Part of the tab's listeners are registered from a Platform.runLater, so let that run
        JavaFxExtension.awaitEvents();
        return created[0];
    }

    /// Mirrors [org.jabref.gui.frame.JabRefFrame#closeTabs].
    private void closeTab(LibraryTab tab) {
        JavaFxExtension.invokeAndWait(() -> {
            tabPane.getTabs().remove(tab);
            Event.fireEvent(tab, new Event(tabPane, tab, Tab.CLOSED_EVENT));
        });
        JavaFxExtension.awaitEvents();
    }

    /// Mockito keeps the last invocation per mock plus a per-thread "ongoing stubbing", and both
    /// hold on to the arguments they saw. Deep stubs record on whichever thread called them, so the
    /// JavaFX thread has state of its own. Left in place, that roots the objects under test and the
    /// assertions below would be measuring the harness instead of the code.
    private static void releaseMocks() {
        JavaFxExtension.invokeAndWait(Mockito::validateMockitoUsage);
        Mockito.validateMockitoUsage();
        Mockito.framework().clearInlineMocks();
    }

    /// Removing many entries replaces all rows, for which the table clears its selection.
    @Test
    void selectionSurvivesRemovalOfManyOtherEntries() {
        setUpTabPane();
        LibraryTab tab = openTab();
        BibDatabase database = tab.getBibDatabaseContext().getDatabase();
        List<BibEntry> entries = IntStream.range(0, 40).mapToObj(i -> new BibEntry().withCitationKey("Entry" + i)).toList();
        List<List<BibEntry>> reportedSelections = new ArrayList<>();
        JavaFxExtension.invokeAndWait(() -> {
            database.insertEntries(entries);
            tab.clearAndSelect(List.of(entries.get(30), entries.get(35)));
            stateManager.getSelectedEntries().addListener((ListChangeListener<BibEntry>) change -> reportedSelections.add(List.copyOf(change.getList())));

            tab.suspendSelectionUpdates();
            database.removeEntries(entries.subList(0, 20));
            tab.resumeSelectionUpdates();

            assertEquals(List.of(entries.get(30), entries.get(35)), tab.getSelectedEntries());
            assertEquals(List.of(), reportedSelections);
        });
    }

    @Test
    void removingTheOnlySelectedEntryClearsSelectionEvenWhenASecondRowRemains() {
        setUpTabPane();
        LibraryTab tab = openTab();
        BibDatabase database = tab.getBibDatabaseContext().getDatabase();
        BibEntry first = new BibEntry().withCitationKey("First");
        BibEntry second = new BibEntry().withCitationKey("Second");
        JavaFxExtension.invokeAndWait(() -> {
            database.insertEntries(first, second);
            tab.clearAndSelect(List.of(first));

            tab.suspendSelectionUpdates();
            database.removeEntry(first);
            tab.resumeSelectionUpdates();

            assertEquals(List.of(), tab.getSelectedEntries());
            assertEquals(List.of(), stateManager.getSelectedEntries());
        });
    }

    @Test
    void removedEntryIsNoLongerSelected() {
        setUpTabPane();
        LibraryTab tab = openTab();
        BibDatabase database = tab.getBibDatabaseContext().getDatabase();
        List<BibEntry> entries = IntStream.range(0, 40).mapToObj(i -> new BibEntry().withCitationKey("Entry" + i)).toList();
        JavaFxExtension.invokeAndWait(() -> {
            database.insertEntries(entries);
            tab.clearAndSelect(List.of(entries.get(5), entries.get(30)));

            tab.suspendSelectionUpdates();
            database.removeEntries(entries.subList(0, 20));
            tab.resumeSelectionUpdates();

            assertEquals(List.of(entries.get(30)), tab.getSelectedEntries());
            assertEquals(List.of(entries.get(30)), stateManager.getSelectedEntries());
        });
    }

    @Test
    void unsubscribedEntryCountStopsReceivingChanges() {
        JavaFxExtension.invokeAndWait(() -> {
            ObservableList<BibEntry> source = FXCollections.observableArrayList();
            List<Integer> observedSizes = new ArrayList<>();
            Subscription subscription = BindingsHelper.subscribeSizeForUI(source, observedSizes::add);
            source.add(new BibEntry());
            source.clear();
            subscription.unsubscribe();
            source.add(new BibEntry());
            assertEquals(List.of(0, 1, 0), observedSizes);
        });
    }

    @Test
    void unsubscribedEntryCountIsReleasedWhileSourceStaysAlive() {
        ObservableList<BibEntry> source = FXCollections.observableArrayList();
        @Nullable SimpleIntegerProperty[] received = {new SimpleIntegerProperty()};
        JavaFxExtension.invokeAndWait(() -> {
            SimpleIntegerProperty count = received[0];
            Subscription subscription = BindingsHelper.subscribeSizeForUI(source, count::set);
            subscription.unsubscribe();
        });
        JMemoryBuddy.memoryTest(checker -> {
            checker.assertCollectable(received[0]);
            received[0] = null;
        });
        Reference.reachabilityFence(source);
    }

    @Test
    void backgroundEntryCountChangesAreCoalesced() {
        ObservableList<BibEntry> source = FXCollections.synchronizedObservableList(FXCollections.observableArrayList());
        List<Integer> observedSizes = new ArrayList<>();
        Subscription[] subscription = new Subscription[1];
        JavaFxExtension.invokeAndWait(() -> {
            subscription[0] = BindingsHelper.subscribeSizeForUI(source, observedSizes::add);
            // Hold FX until the background caller finishes the burst.
            CompletableFuture.runAsync(() -> {
                for (int i = 0; i < 1000; i++) {
                    source.add(new BibEntry());
                }
            }).orTimeout(10, TimeUnit.SECONDS).join();
        });
        JavaFxExtension.awaitEvents();
        assertEquals(List.of(0, 1000), observedSizes);
        JavaFxExtension.invokeAndWait(subscription[0]::unsubscribe);
    }

    @Test
    void unsubscribingCancelsPendingEntryCountDelivery() {
        ObservableList<BibEntry> source = FXCollections.synchronizedObservableList(FXCollections.observableArrayList());
        List<Integer> observedSizes = new ArrayList<>();
        JavaFxExtension.invokeAndWait(() -> {
            Subscription subscription = BindingsHelper.subscribeSizeForUI(source, observedSizes::add);
            CompletableFuture.runAsync(() -> source.add(new BibEntry())).orTimeout(10, TimeUnit.SECONDS).join();
            subscription.unsubscribe();
        });
        JavaFxExtension.awaitEvents();
        assertEquals(List.of(0), observedSizes);
    }

    @Test
    void closedTabIsReleased() {
        setUpTabPane();

        // Held in a slot the assertion can empty: a local variable, or a lambda capturing one, would
        // keep the tab alive by itself.
        @Nullable LibraryTab[] tab = {openTab()};
        closeTab(tab[0]);
        releaseMocks();

        JMemoryBuddy.memoryTest(checker -> {
            checker.assertCollectable(tab[0]);
            tab[0] = null;
        });
    }

    /// The save action changes the title on the JavaFX thread, so the autosave cannot finish before the tab is closed.
    // [utest->req~jabgui.autosaveandbackup.autosave-shutdown~1]
    @Test
    void autosaveRunningWhileTheTabIsClosedCompletesWithoutLeavingAnUndoManager(@TempDir Path tempDir) throws Exception {
        setUpTabPane();
        Path file = tempDir.resolve("library.bib");
        LibraryTab tab = openTabWithSaveAction(file);
        AutosaveUiManager autosave = createAutosave(tab);
        stateManager.getUndoManager(tab.getBibDatabaseContext()).markChanged();
        JavaFxExtension.awaitEvents();
        List<CompletableFuture<Boolean>> runningAutosave = new ArrayList<>();

        JavaFxExtension.invokeAndWait(() -> {
            runningAutosave.add(CompletableFuture.supplyAsync(autosave::save));
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (!tab.isSaving() && System.nanoTime() < deadline) {
                Thread.onSpinWait();
            }
            assertTrue(tab.isSaving());
            tabPane.getTabs().remove(tab);
            Event.fireEvent(tab, new Event(tabPane, tab, Tab.CLOSED_EVENT));
        });
        assertFalse(runningAutosave.getFirst().get(10, TimeUnit.SECONDS));

        assertTrue(Files.readString(file).contains("{uppercase title}"));
        assertFalse(tab.isSaving());
        assertFalse(hasUndoManager);
    }

    // [utest->req~jabgui.save.skip-unchanged-library~1]
    @Test
    void savingAnEditedLibraryClearsTheModifiedMarkerAndLetsItClose(@TempDir Path tempDir) throws IOException {
        setUpTabPane();
        Path file = tempDir.resolve("library.bib");
        LibraryTab tab = openTabWithSaveAction(file);
        BibDatabaseContext context = tab.getBibDatabaseContext();
        GuiUndoManager journal = stateManager.getUndoManager(context);
        BibEntry entry = context.getEntries().getFirst();
        SaveDatabaseAction save = new SaveDatabaseAction(tab, dialogService, preferences, new BibEntryTypesManager(), stateManager, mock(JournalAbbreviationRepository.class));

        JavaFxExtension.invokeAndWait(() -> {
            journal.applyEdit(new UndoableFieldChange(entry, StandardField.TITLE, "UPPERCASE TITLE", "Edited Title"));
            assertTrue(tab.isModified());
            assertEquals(SaveDatabaseAction.SaveResult.SUCCESS, save.save());
        });
        assertTrue(Files.readString(file).contains("{edited title}"));

        JavaFxExtension.invokeAndWait(() -> {
            assertFalse(tab.isModified());
            assertTrue(tab.requestClose());
            assertEquals(SaveDatabaseAction.SaveResult.SUCCESS, save.save());
        });
        verify(dialogService).notify(Localization.lang("Library saved"));
        verify(dialogService).notify(Localization.lang("No changes to save"));
        closeTab(tab);
    }

    // [utest->req~jabgui.save.skip-unchanged-library~1]
    @Test
    void autosaveWritesAnEditBeforeTheFxDirtyFlagUpdates(@TempDir Path tempDir) throws Exception {
        setUpTabPane();
        Path file = tempDir.resolve("library.bib");
        LibraryTab tab = openTabWithSaveAction(file);
        AutosaveUiManager autosave = createAutosave(tab);
        GuiUndoManager journal = stateManager.getUndoManager(tab.getBibDatabaseContext());
        JavaFxExtension.awaitEvents();
        AtomicReference<CompletableFuture<Boolean>> runningAutosave = new AtomicReference<>();

        JavaFxExtension.invokeAndWait(() -> {
            CompletableFuture.runAsync(journal::markChanged).orTimeout(10, TimeUnit.SECONDS).join();
            assertTrue(journal.hasChanged());
            assertFalse(tab.isModified());

            CompletableFuture<Boolean> save = CompletableFuture.supplyAsync(autosave::save);
            runningAutosave.set(save);
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            // The save action must enter the write path while the FX refresh is still queued.
            while (!tab.isSaving() && !save.isDone() && System.nanoTime() < deadline) {
                Thread.onSpinWait();
            }
            assertTrue(tab.isSaving());
            assertFalse(tab.isModified());
        });

        assertFalse(runningAutosave.get().get(10, TimeUnit.SECONDS));
        assertTrue(Files.readString(file).contains("{uppercase title}"));
    }

    /// The autosave was due, but had not started yet when the tab was closed.
    // [utest->req~jabgui.autosaveandbackup.autosave-shutdown~1]
    @Test
    void autosaveDoesNotStartAfterTheTabIsClosed(@TempDir Path tempDir) throws Exception {
        setUpTabPane();
        Path file = tempDir.resolve("library.bib");
        LibraryTab tab = openTabWithSaveAction(file);
        AutosaveUiManager autosave = createAutosave(tab);
        closeTab(tab);

        assertFalse(CompletableFuture.supplyAsync(autosave::save).get(10, TimeUnit.SECONDS));

        assertEquals("content on disk", Files.readString(file));
        assertFalse(hasUndoManager);
    }

    /// The autosave becomes due while the user is asked what to do with the changes.
    // [utest->req~jabgui.autosaveandbackup.autosave-shutdown~1]
    @ParameterizedTest
    @CsvSource({"NO, true", "CANCEL_CLOSE, false"})
    void autosaveDoesNotStartWhileAskingToSaveBeforeClosing(ButtonBar.ButtonData choice, boolean closes, @TempDir Path tempDir) throws Exception {
        setUpTabPane();
        Path file = tempDir.resolve("library.bib");
        LibraryTab tab = openTabWithSaveAction(file);
        AutosaveUiManager autosave = createAutosave(tab);
        stateManager.getUndoManager(tab.getBibDatabaseContext()).markChanged();
        JavaFxExtension.awaitEvents();
        when(dialogService.showCustomDialogAndWait(any(FXDialog.class))).thenAnswer(invocation -> {
            assertFalse(CompletableFuture.supplyAsync(autosave::save).get(10, TimeUnit.SECONDS));
            FXDialog dialog = invocation.getArgument(0);
            return dialog.getButtonTypes().stream().filter(button -> button.getButtonData() == choice).findFirst();
        });
        AtomicBoolean confirmed = new AtomicBoolean();

        JavaFxExtension.invokeAndWait(() -> confirmed.set(tab.requestClose()));

        assertEquals("content on disk", Files.readString(file));
        assertEquals(closes, confirmed.get());
        assertEquals(closes, tab.isClosingOrClosed());
    }

    /// Resuming starts a scan; the tab must not be closed between the check for that and the start.
    @Test
    void tabIsNotClosedWhileTheChangeMonitorResumes(@TempDir Path tempDir) throws Exception {
        setUpTabPane();
        AtomicReference<Runnable> onScan = new AtomicReference<>(() -> {
        });
        taskExecutor = new CurrentThreadTaskExecutor() {
            @Override
            public <V> Future<V> execute(BackgroundTask<V> task) {
                onScan.get().run();
                return CompletableFuture.completedFuture(null);
            }
        };
        Path file = tempDir.resolve("library.bib");
        LibraryTab tab = openTabWithSaveAction(file);
        tab.suspendChangeMonitor();
        Files.writeString(file, "changed content on disk");
        List<Boolean> closedDuringScanStart = new ArrayList<>();
        onScan.set(() -> {
            CountDownLatch closed = new CountDownLatch(1);
            Platform.runLater(() -> {
                tabPane.getTabs().remove(tab);
                Event.fireEvent(tab, new Event(tabPane, tab, Tab.CLOSED_EVENT));
                closed.countDown();
            });
            try {
                closedDuringScanStart.add(closed.await(500, TimeUnit.MILLISECONDS));
            } catch (InterruptedException _) {
                Thread.currentThread().interrupt();
            }
        });

        CompletableFuture.runAsync(tab::resumeChangeMonitor).get(10, TimeUnit.SECONDS);
        JavaFxExtension.awaitEvents();

        assertEquals(List.of(false), closedDuringScanStart);
        assertTrue(tab.isClosingOrClosed());
    }

    // [utest->req~jabgui.autosaveandbackup.preserve-external-edits~1]
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void editMadeAfterParsingIsNotAuthorizedForAutosave(boolean parsedStateKnown, @TempDir Path tempDir) throws Exception {
        setUpTabPane();
        Path file = tempDir.resolve("library.bib");
        Files.writeString(file, "@article{Key, title = {Original}}");
        Optional<FileSnapshot> parsedState = Optional.ofNullable(FileSnapshot.read(file)).filter(_ -> parsedStateKnown);
        BibDatabaseContext context = new BibDatabaseContext(new BibDatabase(List.of(new BibEntry().withCitationKey("Key"))));
        context.setDatabasePath(file);
        ParserResult result = new ParserResult();
        result.setDatabaseContext(context);
        parsedState.ifPresent(result::setLoadedFileState);
        Files.writeString(file, "@article{Key, title = {Edited while a dialog was open}}");
        LibraryTabContainer tabContainer = mock(LibraryTabContainer.class);
        when(tabContainer.getLibraryTabs()).thenReturn(FXCollections.observableArrayList());
        CompletableFuture<LibraryTab> openedTab = new CompletableFuture<>();
        Deque<Runnable> loadingSteps = new ArrayDeque<>();
        TaskExecutor queueingExecutor = new CurrentThreadTaskExecutor() {
            @Override
            public <V> Future<V> execute(BackgroundTask<V> task) {
                loadingSteps.addLast(() -> super.execute(task));
                return new CompletableFuture<>();
            }
        };
        JavaFxExtension.invokeAndWait(() -> {
            LibraryTab tab = LibraryTab.createLibraryTab(
                    BackgroundTask.wrap(() -> result),
                    file,
                    dialogService,
                    mock(AiService.class, Answers.RETURNS_DEEP_STUBS),
                    preferences,
                    stateManager,
                    tabContainer,
                    new DummyFileUpdateMonitor(),
                    new BibEntryTypesManager(),
                    mock(ClipBoardManager.class),
                    queueingExecutor,
                    mock(GitHandlerRegistry.class));
            tabPane.getTabs().add(tab);
            openedTab.complete(tab);
            while (tab.isLoading()) {
                loadingSteps.removeFirst().run();
            }
        });

        LibraryTab tab = openedTab.get(10, TimeUnit.SECONDS);
        assertSame(context, tab.getBibDatabaseContext());
        assertEquals(parsedState, tab.getAutosaveFileState());
    }

    @Test
    void connectingTabIsNamedAfterItsDatabaseWithoutBeingASharedLibrary() {
        setUpTabPane();

        LibraryTab tab = openConnectingTab(BibDatabaseContext::new);

        assertEquals("literature [" + Localization.lang("shared") + "]", tab.getText());
        assertEquals(DatabaseLocation.LOCAL, tab.getBibDatabaseContext().getLocation());
        closeTab(tab);
    }

    @Test
    void closingAConnectingTabClosesTheConnectionWithoutAsking() {
        DatabaseSynchronizer synchronizer = mock(DatabaseSynchronizer.class);
        BibDatabaseContext connectedContext = new BibDatabaseContext();
        connectedContext.convertToSharedDatabase(synchronizer);
        setUpTabPane();
        AtomicReference<LibraryTab> connectingTab = new AtomicReference<>();
        LibraryTab tab = openConnectingTab(() -> {
            // The user closes the tab while the connection attempt is still running
            LibraryTab closingTab = connectingTab.get();
            assertTrue(closingTab.requestClose());
            tabPane.getTabs().remove(closingTab);
            Event.fireEvent(closingTab, new Event(tabPane, closingTab, Tab.CLOSED_EVENT));
            return connectedContext;
        });
        connectingTab.set(tab);

        JavaFxExtension.invokeAndWait(tab::startDataLoadingTask);
        JavaFxExtension.awaitEvents();

        assertNotSame(connectedContext, tab.getBibDatabaseContext());
        Mockito.verify(synchronizer).closeSharedDatabase();
        Mockito.verifyNoInteractions(dialogService);
    }

    @Test
    void establishedConnectionReplacesThePlaceholder() {
        DatabaseSynchronizer synchronizer = mock(DatabaseSynchronizer.class);
        when(synchronizer.getDBName()).thenReturn("literature");
        when(synchronizer.getConnectionProperties()).thenReturn(new DBMSConnectionPropertiesBuilder().setHost("placeholder-test").setDatabase("literature").createDBMSConnectionProperties());
        BibDatabaseContext connectedContext = new BibDatabaseContext();
        connectedContext.convertToSharedDatabase(synchronizer);
        setUpTabPane();
        LibraryTab tab = openConnectingTab(() -> connectedContext);

        JavaFxExtension.invokeAndWait(tab::startDataLoadingTask);
        JavaFxExtension.awaitEvents();

        assertSame(connectedContext, tab.getBibDatabaseContext());
        assertFalse(tab.isLoading());
        assertEquals("literature [" + Localization.lang("shared") + "]", tab.getText());

        closeTab(tab);
        Mockito.verify(synchronizer).finishClose();
    }

    /// A tab for a shared database whose connection attempt has not been started yet
    private LibraryTab openConnectingTab(Callable<BibDatabaseContext> connectionTask) {
        LibraryTabContainer tabContainer = mock(LibraryTabContainer.class);
        when(tabContainer.getLibraryTabs()).thenReturn(FXCollections.observableArrayList());
        @Nullable LibraryTab[] created = new LibraryTab[1];
        JavaFxExtension.invokeAndWait(() -> {
            LibraryTab tab = LibraryTab.createLibraryTab(
                    connectionTask,
                    new BibDatabaseContext(),
                    "literature",
                    dialogService,
                    mock(AiService.class, Answers.RETURNS_DEEP_STUBS),
                    preferences,
                    stateManager,
                    tabContainer,
                    new DummyFileUpdateMonitor(),
                    new BibEntryTypesManager(),
                    mock(ClipBoardManager.class),
                    taskExecutor,
                    mock(GitHandlerRegistry.class),
                    (_, _) -> {
                    },
                    _ -> {
                    });
            tabPane.getTabs().add(tab);
            created[0] = tab;
        });
        // The title is set from a Platform.runLater
        JavaFxExtension.awaitEvents();
        return created[0];
    }

    private LibraryTab openTabWithSaveAction(Path file) throws IOException {
        Files.writeString(file, "content on disk");
        BibEntry entry = new BibEntry().withCitationKey("Key").withField(StandardField.TITLE, "UPPERCASE TITLE");
        BibDatabaseContext context = new BibDatabaseContext(new BibDatabase(List.of(entry)));
        context.setDatabasePath(file);
        context.getMetaData().setSaveActions(new FieldFormatterCleanupActions(
                true,
                List.of(new FieldFormatterCleanup(StandardField.TITLE, new LowerCaseFormatter()))));
        when(preferences.getFieldPreferences().getNonWrappableFields()).thenReturn(FXCollections.observableArrayList());
        when(preferences.getCitationKeyPatternPreferences().getKeyPatterns()).thenReturn(GlobalCitationKeyPatterns.fromPattern("[auth][year]"));
        LibraryTabContainer tabContainer = mock(LibraryTabContainer.class);
        when(tabContainer.getLibraryTabs()).thenReturn(FXCollections.observableArrayList());
        return openTab(context, tabContainer, false);
    }

    private AutosaveUiManager createAutosave(LibraryTab tab) {
        return new AutosaveUiManager(tab, mock(DialogService.class), preferences, new BibEntryTypesManager(), stateManager, mock(JournalAbbreviationRepository.class));
    }

    @Test
    void entryCountIsHiddenWhenPreferenceIsOff() {
        setUpTabPane();
        LibraryTab tab = openTab();
        HBox tabGraphic = (HBox) tab.getGraphic();
        Node entryCountLabel = tabGraphic.getChildren().get(1);
        assertTrue(entryCountLabel.isVisible());

        JavaFxExtension.invokeAndWait(() -> preferences.getWorkspacePreferences().setShowLibraryTabEntryCount(false));

        assertFalse(entryCountLabel.isVisible());
        assertFalse(entryCountLabel.isManaged());
    }

    @Test
    void closingLastTabReleasesSearchResultBinding() {
        setUpTabPane();

        @Nullable LibraryTab[] tab = {openTab()};
        closeTab(tab[0]);
        releaseMocks();

        assertEquals(0, stateManager.searchResultSize(SearchType.NORMAL_SEARCH).get());
        JMemoryBuddy.memoryTest(checker -> {
            checker.assertCollectable(tab[0].getBibDatabaseContext());
            tab[0] = null;
        });
    }

    @Test
    void tabClosedBeforeItsDeferredSetupRanIsReleased() {
        setUpTabPane();

        @Nullable LibraryTab[] tab = {openTab(true)};
        releaseMocks();

        JMemoryBuddy.memoryTest(checker -> {
            checker.assertCollectable(tab[0]);
            tab[0] = null;
        });
    }

    @Test
    void closedTabIsReleasedWhileAnotherLibraryStaysOpen() {
        setUpTabPane();

        LibraryTab stays = openTab();
        @Nullable LibraryTab[] goes = {openTab()};
        closeTab(goes[0]);
        releaseMocks();

        JMemoryBuddy.memoryTest(checker -> {
            checker.assertCollectable(goes[0]);
            checker.setAsReferenced(stays);
            goes[0] = null;
        });
    }

    @Test
    void closedLibrariesDoNotAccumulate() {
        setUpTabPane();

        List<BibDatabaseContext> contexts = new ArrayList<>();
        for (int round = 0; round < 3; round++) {
            LibraryTab tab = openTab();
            contexts.add(tab.getBibDatabaseContext());
            closeTab(tab);
        }
        releaseMocks();

        JMemoryBuddy.memoryTest(checker -> {
            contexts.forEach(checker::assertCollectable);
            contexts.clear();
        });
    }

    @Test
    void closedTabWithRealWorkspacePreferencesIsReleased() throws BackingStoreException {
        Preferences preferencesNode = Preferences.userRoot().node("/org/jabref-retention-test-" + UUID.randomUUID());
        try {
            JabRefGuiPreferences realPreferences = new JabRefGuiPreferences(preferencesNode);
            when(preferences.getWorkspacePreferences()).thenReturn(realPreferences.getWorkspacePreferences());
            setUpTabPane();

            @Nullable LibraryTab[] tab = {openTab()};
            closeTab(tab[0]);
            releaseMocks();

            JMemoryBuddy.memoryTest(checker -> {
                checker.setAsReferenced(realPreferences);
                checker.assertCollectable(tab[0]);
                tab[0] = null;
            });
        } finally {
            preferencesNode.removeNode();
        }
    }
}
