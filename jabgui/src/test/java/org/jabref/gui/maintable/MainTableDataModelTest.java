package org.jabref.gui.maintable;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.IntStream;

import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.beans.binding.Bindings;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleListProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleSetProperty;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.collections.transformation.SortedList;
import javafx.scene.control.TableView;

import org.jabref.gui.StateManager;
import org.jabref.gui.collab.DatabaseChange;
import org.jabref.gui.collab.entrychange.EntryChange;
import org.jabref.gui.groups.GroupNodeViewModel;
import org.jabref.gui.groups.GroupViewMode;
import org.jabref.gui.groups.GroupsPreferences;
import org.jabref.gui.maintable.columns.NameColumn;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.testutils.JavaFxExtension;
import org.jabref.gui.util.CustomLocalDragboard;
import org.jabref.logic.FilePreferences;
import org.jabref.logic.bibtex.comparator.EntryComparator;
import org.jabref.logic.search.NoOpSearchBackend;
import org.jabref.logic.search.SearchContext;
import org.jabref.logic.search.SearchPreferences;
import org.jabref.logic.search.inmemory.InMemoryLuceneSearchBackend;
import org.jabref.logic.search.inmemory.InMemorySearchBackend;
import org.jabref.logic.undo.JabRefUndoManager;
import org.jabref.logic.util.BackgroundTask;
import org.jabref.logic.util.CurrentThreadTaskExecutor;
import org.jabref.logic.util.OptionalObjectProperty;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.database.event.EntriesAddedEvent;
import org.jabref.model.database.event.EntriesRemovedEvent;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryPreferences;
import org.jabref.model.entry.BibtexString;
import org.jabref.model.entry.event.FieldChangedEvent;
import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.field.FieldFactory;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.groups.AllEntriesGroup;
import org.jabref.model.groups.GroupHierarchyType;
import org.jabref.model.groups.GroupTreeNode;
import org.jabref.model.groups.SearchGroup;
import org.jabref.model.groups.WordKeywordGroup;
import org.jabref.model.search.SearchDisplayMode;
import org.jabref.model.search.SearchFlags;
import org.jabref.model.search.event.IndexAddedOrUpdatedEvent;
import org.jabref.model.search.query.SearchQuery;
import org.jabref.model.search.query.SearchResults;

import com.google.common.eventbus.Subscribe;
import com.tobiasdiez.easybind.EasyBind;
import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

@ExtendWith(JavaFxExtension.class)
class MainTableDataModelTest {

    // [utest->req~groups.search-membership-updates~1]
    @Test
    void externalFieldMergeRefreshesSelectedInMemorySearchGroup(@TempDir Path tempDir) {
        BibDatabaseContext context = spy(new BibDatabaseContext());
        when(context.getFulltextIndexPath()).thenReturn(tempDir.resolve("index"));
        BibEntry entry = new BibEntry().withCitationKey("Paper").withField(StandardField.YEAR, "1995");
        context.getDatabase().insertEntries(entry);
        GuiPreferences preferences = mock(GuiPreferences.class);
        GroupsPreferences groupsPreferences = mock(GroupsPreferences.class);
        EnumSet<GroupViewMode> groupViewMode = EnumSet.of(GroupViewMode.FILTER);
        when(groupsPreferences.getGroupViewMode()).thenReturn(groupViewMode);
        when(groupsPreferences.groupViewModeProperty()).thenReturn(new SimpleSetProperty<>(FXCollections.observableSet(groupViewMode)));
        when(preferences.getGroupsPreferences()).thenReturn(groupsPreferences);
        SearchPreferences searchPreferences = mock(SearchPreferences.class);
        when(searchPreferences.getSearchDisplayMode()).thenReturn(SearchDisplayMode.FILTER);
        when(searchPreferences.searchDisplayModeProperty()).thenReturn(new SimpleObjectProperty<>(SearchDisplayMode.FILTER));
        when(preferences.getSearchPreferences()).thenReturn(searchPreferences);
        NameDisplayPreferences nameDisplayPreferences = mock(NameDisplayPreferences.class);
        when(nameDisplayPreferences.getDisplayStyle()).thenReturn(NameDisplayPreferences.DisplayStyle.AS_IS);
        when(nameDisplayPreferences.getAbbreviationStyle()).thenReturn(NameDisplayPreferences.AbbreviationStyle.FULL);
        when(preferences.getNameDisplayPreferences()).thenReturn(nameDisplayPreferences);
        StateManager stateManager = mock(StateManager.class);
        var selected = new SimpleListProperty<GroupTreeNode>(FXCollections.observableArrayList());
        when(stateManager.getSelectedEntries()).thenReturn(FXCollections.emptyObservableList());
        when(stateManager.getSelectedGroups(context)).thenReturn(selected);

        var executor = new CurrentThreadTaskExecutor();
        var metadataExecutor = new CurrentThreadTaskExecutor() {
            @Override
            public <V> Future<V> execute(BackgroundTask<V> task) {
                var deferred = new FutureTask<>(() -> super.execute(task).get());
                // EntriesAddedEvent is posted before insertion. Metadata notifications run on the next JavaFX turn.
                Platform.runLater(deferred);
                return deferred;
            }
        };
        FilePreferences filePreferences = FilePreferences.getDefault();
        filePreferences.fulltextIndexLinkedFilesProperty().set(false);
        SearchContext searchContext = new SearchContext(new SimpleBooleanProperty(false), NoOpSearchBackend::new,
                () -> new InMemoryLuceneSearchBackend(context, BibEntryPreferences.getDefault(), filePreferences, metadataExecutor));
        when(stateManager.getSearchContext(context)).thenReturn(searchContext);
        context.getDatabase().registerListener(new InMemorySearchUpdates(searchContext));
        var group = new SearchGroup("Recent", GroupHierarchyType.INDEPENDENT, "year=2025", EnumSet.noneOf(SearchFlags.class));
        var undoManager = new JabRefUndoManager();
        var tableReady = new CompletableFuture<MainTableDataModel>();
        try {
            JavaFxExtension.invokeAndWait(() -> {
                var groupViewModel = new GroupNodeViewModel(context, stateManager, executor, group, new CustomLocalDragboard(), preferences);
                var table = new MainTableDataModel(context, preferences, executor, searchContext,
                        selected, OptionalObjectProperty.empty(), new SimpleIntegerProperty());
                selected.add(groupViewModel.getGroupNode());
                tableReady.complete(table);
            });
            var table = tableReady.join();
            try {
                JavaFxExtension.invokeAndWait(() -> {
                    assertEquals(List.of(), table.getEntriesFilteredAndSorted());
                    var change = new EntryChange(entry, new BibEntry(entry).withField(StandardField.YEAR, "2025"), context);
                    change.accept();
                    assertTrue(DatabaseChange.applyAcceptedChanges(List.of(change), undoManager));
                });
                JavaFxExtension.awaitEvents();
                JavaFxExtension.invokeAndWait(() -> {
                    assertEquals(List.of(entry), table.getEntriesFilteredAndSorted().stream().map(BibEntryTableViewModel::getEntry).toList());
                    assertTrue(group.contains(entry));
                    undoManager.undo().orElseThrow();
                });
                JavaFxExtension.awaitEvents();
                BibEntry matching = new BibEntry().withCitationKey("New").withField(StandardField.YEAR, "2025");
                BibEntry nonMatching = new BibEntry().withCitationKey("Other").withField(StandardField.YEAR, "1994");
                JavaFxExtension.invokeAndWait(() -> {
                    assertEquals(List.of(), table.getEntriesFilteredAndSorted());
                    assertFalse(group.contains(entry));
                    context.getDatabase().insertEntries(List.of(matching, nonMatching));
                });
                JavaFxExtension.awaitEvents();
                JavaFxExtension.invokeAndWait(() -> {
                    assertEquals(List.of(matching), table.getEntriesFilteredAndSorted().stream().map(BibEntryTableViewModel::getEntry).toList());
                    context.getDatabase().removeEntry(matching);
                });
                JavaFxExtension.awaitEvents();
                JavaFxExtension.invokeAndWait(() -> {
                    assertEquals(List.of(), table.getEntriesFilteredAndSorted());
                    assertFalse(group.contains(matching));
                });
            } finally {
                JavaFxExtension.invokeAndWait(table::unbind);
            }
        } finally {
            searchContext.close();
            metadataExecutor.shutdown();
            executor.shutdown();
        }
    }

    @NullMarked
    private record InMemorySearchUpdates(SearchContext searchContext) {
        @Subscribe
        public void listen(FieldChangedEvent event) {
            searchContext.updateEntry(event);
        }

        @Subscribe
        public void listen(EntriesAddedEvent event) {
            searchContext.addToIndex(event.getBibEntries());
        }

        @Subscribe
        public void listen(EntriesRemovedEvent event) {
            searchContext.removeFromIndex(event.getBibEntries());
        }
    }

    @Test
    void formatterRefreshReportsAllRowsInSourceOrder() {
        List<Integer> updatedIndices = new ArrayList<>();
        JavaFxExtension.invokeAndWait(() -> {
            BibDatabaseContext context = new BibDatabaseContext();
            var formatter = new SimpleObjectProperty<>(new MainTableFieldValueFormatter(NameDisplayPreferences.getDefault(), context));
            ObservableList<BibEntryTableViewModel> source = FXCollections.observableArrayList();
            for (int index = 0; index < 10_000; index++) {
                source.add(new BibEntryTableViewModel(new BibEntry().withField(StandardField.TITLE, "Title " + index), context, formatter));
            }
            for (BibEntryTableViewModel row : source.reversed()) {
                row.getFields(FieldFactory.parseOrFields("title")).getValue();
            }
            var updates = new RowValueUpdatesList(source);
            updates.addListener((ListChangeListener<BibEntryTableViewModel>) change -> {
                while (change.next()) {
                    if (change.wasUpdated()) {
                        for (int index = change.getFrom(); index < change.getTo(); index++) {
                            updatedIndices.add(index);
                        }
                    }
                }
            });

            formatter.set(new MainTableFieldValueFormatter(NameDisplayPreferences.getDefault(), context));
        });
        JavaFxExtension.invokeAndWait(() -> assertEquals(IntStream.range(0, 10_000).boxed().toList(), updatedIndices));
    }

    @Test
    void nameBindingIsReusedAndUpdatesWhenSourceChangesWithoutChangingDisplay() {
        JavaFxExtension.invokeAndWait(() -> {
            BibDatabaseContext context = new BibDatabaseContext();
            var formatter = new SimpleObjectProperty<>(new MainTableFieldValueFormatter(NameDisplayPreferences.getDefault(), context));
            BibEntry entry = new BibEntry().withField(StandardField.EDITOR, "family=Doe, given=Jane");
            BibEntryTableViewModel row = new BibEntryTableViewModel(entry, context, formatter);
            var binding = row.getNameFields(FieldFactory.parseOrFields("author/editor"));

            assertEquals("Doe", binding.getValue().display());
            assertEquals("family=Doe, given=Jane", binding.getValue().source());

            entry.setField(StandardField.AUTHOR, "family=Doe, given=Janet");

            assertSame(binding, row.getNameFields(FieldFactory.parseOrFields("author/editor")));
            assertEquals("Doe", binding.getValue().display());
            assertEquals("family=Doe, given=Janet", binding.getValue().source());
        });
    }

    @Test
    void reusedNameBindingRefreshesDisplayAndSortOrderAfterStringMacroEdit() {
        JavaFxExtension.invokeAndWait(() -> {
            BibDatabaseContext context = new BibDatabaseContext();
            BibtexString author = new BibtexString("author", "Jane Doe");
            context.getDatabase().addString(author);
            var formatter = new SimpleObjectProperty<>(new MainTableFieldValueFormatter(NameDisplayPreferences.getDefault(), context));
            BibEntry entry = new BibEntry().withField(StandardField.AUTHOR, "#author#");
            BibEntryTableViewModel row = new BibEntryTableViewModel(entry, context, formatter);
            NameColumn column = createNameColumn("author");
            BibEntryTableViewModel reference = new BibEntryTableViewModel(
                    new BibEntry().withField(StandardField.AUTHOR, "Jane Miller"), context, formatter);
            var binding = column.getCellObservableValue(row);
            List<String> displayChanges = new ArrayList<>();
            binding.addListener((_, _, value) -> displayChanges.add(value.display()));

            assertEquals("Doe", binding.getValue().display());
            assertEquals(-1, Integer.signum(column.getComparator().compare(binding.getValue(), column.getCellData(reference))));

            author.setContent("Jane Roe");

            assertEquals(1, Integer.signum(column.getComparator().compare(column.getCellData(row), column.getCellData(reference))));
            assertEquals(List.of("Roe"), displayChanges);
            assertEquals("Roe", binding.getValue().display());
            assertEquals("Jane Roe", binding.getValue().source());
        });
    }

    @Test
    void reusedNameBindingRefreshesDisplayAndSortOrderAfterXDataEdit() {
        JavaFxExtension.invokeAndWait(() -> {
            BibDatabaseContext context = new BibDatabaseContext();
            BibEntry parent = new BibEntry().withCitationKey("names").withField(StandardField.AUTHOR, "Jane Doe");
            context.getDatabase().insertEntries(parent);
            var formatter = new SimpleObjectProperty<>(new MainTableFieldValueFormatter(NameDisplayPreferences.getDefault(), context));
            BibEntry entry = new BibEntry().withField(StandardField.XDATA, "names");
            BibEntryTableViewModel row = new BibEntryTableViewModel(entry, context, formatter);
            NameColumn column = createNameColumn("author");
            BibEntryTableViewModel reference = new BibEntryTableViewModel(
                    new BibEntry().withField(StandardField.AUTHOR, "Jane Miller"), context, formatter);
            var binding = column.getCellObservableValue(row);
            List<String> displayChanges = new ArrayList<>();
            binding.addListener((_, _, value) -> displayChanges.add(value.display()));

            assertEquals("Doe", binding.getValue().display());
            assertEquals(-1, Integer.signum(column.getComparator().compare(binding.getValue(), column.getCellData(reference))));

            parent.setField(StandardField.AUTHOR, "Jane Roe");

            assertEquals(1, Integer.signum(column.getComparator().compare(column.getCellData(row), column.getCellData(reference))));
            assertEquals(List.of("Roe"), displayChanges);
            assertEquals("Roe", binding.getValue().display());
            assertEquals("Jane Roe", binding.getValue().source());
        });
    }

    @Test
    void authorTitleColumnSortsByFamilyNameOrFullTitle() {
        JavaFxExtension.invokeAndWait(() -> {
            BibDatabaseContext context = new BibDatabaseContext();
            var formatter = new SimpleObjectProperty<>(new MainTableFieldValueFormatter(NameDisplayPreferences.getDefault(), context));
            NameColumn column = createNameColumn("author/title");
            var rows = List.of(
                                   new BibEntry().withField(StandardField.TITLE, "Machine Intelligence"),
                                   new BibEntry().withField(StandardField.AUTHOR, "Nash, John"),
                                   new BibEntry().withField(StandardField.TITLE, "Library Services"),
                                   new BibEntry().withField(StandardField.AUTHOR, "Smith, Ann"))
                           .stream()
                           .map(entry -> new BibEntryTableViewModel(entry, context, formatter));

            var sorted = rows.map(column::getCellData).sorted(column.getComparator()).map(BibEntryTableViewModel.NameValue::display).toList();

            assertEquals(List.of("Library Services", "Machine Intelligence", "Nash", "Smith"), sorted);
        });
    }

    private static NameColumn createNameColumn(String qualifier) {
        TableView<BibEntryTableViewModel> table = new TableView<>();
        NameColumn column = new NameColumn(new MainTableColumnModel(MainTableColumnModel.Type.NORMALFIELD, qualifier),
                mock(MainTableTooltip.class));
        table.getColumns().add(column);
        return column;
    }

    @Test
    void additionToObservableMapTriggersUpdate() {
        BibDatabaseContext bibDatabaseContext = new BibDatabaseContext();
        ObservableList<BibEntry> entries = FXCollections.synchronizedObservableList(FXCollections.observableArrayList(BibEntry::getObservables));
        ObservableList<BibEntry> allEntries = FXCollections.unmodifiableObservableList(entries);
        NameDisplayPreferences nameDisplayPreferences = new NameDisplayPreferences(NameDisplayPreferences.DisplayStyle.AS_IS, NameDisplayPreferences.AbbreviationStyle.FULL);
        SimpleObjectProperty<MainTableFieldValueFormatter> fieldValueFormatter = new SimpleObjectProperty<>(new MainTableFieldValueFormatter(nameDisplayPreferences, bibDatabaseContext));
        ObservableList<BibEntryTableViewModel> entriesViewModel = EasyBind.mapBacked(allEntries, entry ->
                new BibEntryTableViewModel(entry, bibDatabaseContext, fieldValueFormatter));
        FilteredList<BibEntryTableViewModel> entriesFiltered = new FilteredList<>(entriesViewModel);
        IntegerProperty resultSize = new SimpleIntegerProperty();
        resultSize.bind(Bindings.size(entriesFiltered));
        SortedList<BibEntryTableViewModel> entriesFilteredAndSorted = new SortedList<>(entriesFiltered);
        EntryComparator entryComparator = new EntryComparator(false, false, StandardField.AUTHOR);
        entriesFilteredAndSorted.setComparator((o1, o2) -> entryComparator.compare(o1.getEntry(), o2.getEntry()));

        final boolean[] changed = {false};

        entriesFilteredAndSorted.addListener((InvalidationListener) _ -> changed[0] = true);

        BibEntry bibEntryAuthorT = new BibEntry().withField(StandardField.AUTHOR, "T");
        entries.add(bibEntryAuthorT);

        List<BibEntry> result = entriesFilteredAndSorted.stream().map(BibEntryTableViewModel::getEntry).toList();
        assertEquals(List.of(bibEntryAuthorT), result);

        BibEntry bibEntryNothingToZ = new BibEntry();
        entries.add(bibEntryNothingToZ);
        result = entriesFilteredAndSorted.stream().map(BibEntryTableViewModel::getEntry).toList();
        assertEquals(List.of(bibEntryNothingToZ, bibEntryAuthorT), result);

        changed[0] = false;
        bibEntryNothingToZ.setField(StandardField.AUTHOR, "Z");
        assertTrue(changed[0]);
        result = entriesFilteredAndSorted.stream().map(BibEntryTableViewModel::getEntry).toList();
        assertEquals(List.of(bibEntryAuthorT, bibEntryNothingToZ), result);
    }

    @Test
    void sequentialSearchWithNoMatchesClearsPreviousSearchMatches() {
        BibDatabaseContext bibDatabaseContext = new BibDatabaseContext();

        BibEntry bibEntryA = new BibEntry()
                .withCitationKey("A")
                .withField(StandardField.AUTHOR, "Alice");

        BibEntry bibEntryB = new BibEntry()
                .withCitationKey("B")
                .withField(StandardField.AUTHOR, "Bob");

        bibDatabaseContext.getDatabase().insertEntries(List.of(bibEntryA, bibEntryB));

        GuiPreferences preferences = mock(GuiPreferences.class);
        when(preferences.getGroupsPreferences()).thenReturn(GroupsPreferences.getDefault());
        when(preferences.getSearchPreferences()).thenReturn(
                new SearchPreferences(SearchDisplayMode.FILTER, false, false, false, false, false, false, 0, 0, 0));
        when(preferences.getNameDisplayPreferences()).thenReturn(NameDisplayPreferences.getDefault());

        SimpleBooleanProperty usePostgres = new SimpleBooleanProperty(false);
        SearchContext searchContext = new SearchContext(
                usePostgres,
                () -> new InMemorySearchBackend(bibDatabaseContext, new BibEntryPreferences(',')),
                () -> new InMemorySearchBackend(bibDatabaseContext, new BibEntryPreferences(',')));

        CurrentThreadTaskExecutor taskExecutor = new CurrentThreadTaskExecutor();

        SimpleListProperty<GroupTreeNode> selectedGroups = new SimpleListProperty<>(FXCollections.observableArrayList());
        OptionalObjectProperty<SearchQuery> searchQueryProperty = OptionalObjectProperty.empty();
        IntegerProperty resultSize = new SimpleIntegerProperty();

        MainTableDataModel model = new MainTableDataModel(
                bibDatabaseContext,
                preferences,
                taskExecutor,
                searchContext,
                selectedGroups,
                searchQueryProperty,
                resultSize);

        BibEntryTableViewModel vmA = model.getViewModelByCitationKey("A").orElseThrow();
        BibEntryTableViewModel vmB = model.getViewModelByCitationKey("B").orElseThrow();

        JavaFxExtension.invokeAndWait(() -> {
            // First search matches Alice only.
            searchQueryProperty.setValue(Optional.of(new SearchQuery("author=Alice")));

            assertEquals(Set.of(bibEntryA.getId()), model.searchResultsProperty().get().orElseThrow().getMatchedEntries());
            assertTrue(vmA.isMatchedBySearch());
            assertFalse(vmB.isMatchedBySearch());
            assertTrue(vmA.isVisibleBySearch());
            assertFalse(vmB.isVisibleBySearch());
            assertEquals(1, resultSize.get());

            // Second search matches no entries. The old Alice result should not remain visible.
            searchQueryProperty.setValue(Optional.of(new SearchQuery("author=Charlie")));

            assertFalse(vmA.isMatchedBySearch());
            assertFalse(vmB.isMatchedBySearch());
            assertFalse(vmA.isVisibleBySearch());
            assertFalse(vmB.isVisibleBySearch());
            assertEquals(0, resultSize.get());
        });
    }

    @Test
    void searchResultsVersionBumpsOncePerAppliedQueryAndNotAfterUnbind() throws Exception {
        BibDatabaseContext bibDatabaseContext = new BibDatabaseContext();
        bibDatabaseContext.getDatabase().insertEntries(List.of(new BibEntry().withCitationKey("A").withField(StandardField.AUTHOR, "Alice")));

        GuiPreferences preferences = mock(GuiPreferences.class);
        when(preferences.getGroupsPreferences()).thenReturn(GroupsPreferences.getDefault());
        when(preferences.getSearchPreferences()).thenReturn(
                new SearchPreferences(SearchDisplayMode.FLOAT, false, false, false, false, false, false, 0, 0, 0));
        when(preferences.getNameDisplayPreferences()).thenReturn(NameDisplayPreferences.getDefault());

        SearchContext searchContext = new SearchContext(
                new SimpleBooleanProperty(false),
                () -> new InMemorySearchBackend(bibDatabaseContext, new BibEntryPreferences(',')),
                () -> new InMemorySearchBackend(bibDatabaseContext, new BibEntryPreferences(',')));

        // Tasks are collected instead of run, so that a search can be completed after the model was unbound
        List<BackgroundTask<?>> pendingTasks = new ArrayList<>();
        TaskExecutor taskExecutor = mock(TaskExecutor.class);
        when(taskExecutor.execute(any())).thenAnswer(invocation -> {
            pendingTasks.add(invocation.getArgument(0));
            return null;
        });

        OptionalObjectProperty<SearchQuery> searchQueryProperty = OptionalObjectProperty.empty();
        MainTableDataModel model = new MainTableDataModel(
                bibDatabaseContext,
                preferences,
                taskExecutor,
                searchContext,
                new SimpleListProperty<>(FXCollections.observableArrayList()),
                searchQueryProperty,
                new SimpleIntegerProperty());
        int initialVersion = model.searchResultsVersionProperty().get();

        searchQueryProperty.setValue(Optional.of(new SearchQuery("author=Alice")));
        executeTask(pendingTasks.removeLast());
        assertEquals(initialVersion + 1, model.searchResultsVersionProperty().get());

        searchQueryProperty.setValue(Optional.of(new SearchQuery("author=Bob")));
        model.unbind();
        executeTask(pendingTasks.removeLast());
        assertEquals(initialVersion + 1, model.searchResultsVersionProperty().get());
    }

    @Test
    void overlappingSearchCompletionKeepsLatestResults() throws Exception {
        BibDatabaseContext bibDatabaseContext = new BibDatabaseContext();

        BibEntry quantumEntry = new BibEntry()
                .withCitationKey("quantum")
                .withField(StandardField.TITLE, "Quantum Physics");

        BibEntry organicEntry = new BibEntry()
                .withCitationKey("organic")
                .withField(StandardField.TITLE, "Organic Chemistry");

        bibDatabaseContext.getDatabase().insertEntries(
                List.of(quantumEntry, organicEntry));

        GuiPreferences preferences = mock(GuiPreferences.class);
        when(preferences.getGroupsPreferences())
                .thenReturn(GroupsPreferences.getDefault());
        when(preferences.getSearchPreferences())
                .thenReturn(new SearchPreferences(
                        SearchDisplayMode.FILTER,
                        false,
                        false,
                        false,
                        false,
                        false,
                        false,
                        0,
                        0,
                        0));
        when(preferences.getNameDisplayPreferences())
                .thenReturn(NameDisplayPreferences.getDefault());

        CompletableFuture<Void> firstSearchInProgress = new CompletableFuture<>();
        CompletableFuture<Void> allowFirstSearchToFinish = new CompletableFuture<>();

        SimpleBooleanProperty usePostgres = new SimpleBooleanProperty(false);
        SearchContext searchContext = new SearchContext(
                usePostgres,
                () -> new InMemorySearchBackend(
                        bibDatabaseContext,
                        new BibEntryPreferences(',')),
                () -> new InMemorySearchBackend(
                        bibDatabaseContext,
                        new BibEntryPreferences(','))) {
            @Override
            public SearchResults search(SearchQuery query) {
                SearchResults results = super.search(query);

                if (query.getSearchExpression().contains("Quantum")) {
                    firstSearchInProgress.complete(null);
                    allowFirstSearchToFinish.join();
                }

                return results;
            }
        };

        ExecutorService executorService = Executors.newFixedThreadPool(2);
        List<Future<?>> submittedTasks = new ArrayList<>();
        TaskExecutor taskExecutor = mock(TaskExecutor.class);

        when(taskExecutor.execute(any())).thenAnswer(invocation -> {
            BackgroundTask<?> task = invocation.getArgument(0);
            Future<?> future = executorService.submit(() -> {
                executeTask(task);
                return null;
            });
            submittedTasks.add(future);
            return future;
        });

        SimpleListProperty<GroupTreeNode> selectedGroups =
                new SimpleListProperty<>(FXCollections.observableArrayList());

        OptionalObjectProperty<SearchQuery> searchQueryProperty =
                OptionalObjectProperty.empty();

        IntegerProperty resultSize = new SimpleIntegerProperty();

        MainTableDataModel model = new MainTableDataModel(
                bibDatabaseContext,
                preferences,
                taskExecutor,
                searchContext,
                selectedGroups,
                searchQueryProperty,
                resultSize);

        BibEntryTableViewModel quantumViewModel =
                model.getViewModelByCitationKey("quantum").orElseThrow();

        BibEntryTableViewModel organicViewModel =
                model.getViewModelByCitationKey("organic").orElseThrow();

        try {
            searchQueryProperty.setValue(
                    Optional.of(new SearchQuery("title=Quantum")));

            firstSearchInProgress.get(5, TimeUnit.SECONDS);

            searchQueryProperty.setValue(
                    Optional.of(new SearchQuery("title=Organic")));

            assertEquals(2, submittedTasks.size());

            submittedTasks.getLast().get(5, TimeUnit.SECONDS);

            assertFalse(submittedTasks.getFirst().isDone());
            assertFalse(quantumViewModel.isMatchedBySearch());
            assertTrue(organicViewModel.isMatchedBySearch());
            assertEquals(1, resultSize.get());
            assertEquals(Set.of(organicEntry.getId()), model.searchResultsProperty().get().orElseThrow().getMatchedEntries());

            allowFirstSearchToFinish.complete(null);
            submittedTasks.getFirst().get(5, TimeUnit.SECONDS);

            assertFalse(quantumViewModel.isMatchedBySearch());
            assertTrue(organicViewModel.isMatchedBySearch());
            assertEquals(1, resultSize.get());
            assertEquals(Set.of(organicEntry.getId()), model.searchResultsProperty().get().orElseThrow().getMatchedEntries());
        } finally {
            allowFirstSearchToFinish.complete(null);
            executorService.shutdownNow();
        }
    }

    @Test
    void selectingGroupUpdatesMatchesAndVisibility() {
        BibDatabaseContext bibDatabaseContext = new BibDatabaseContext();

        BibEntry bibEntryA = new BibEntry()
                .withCitationKey("A")
                .withField(StandardField.AUTHOR, "Alice");

        BibEntry bibEntryB = new BibEntry()
                .withCitationKey("B")
                .withField(StandardField.AUTHOR, "Bob");

        bibDatabaseContext.getDatabase().insertEntries(List.of(bibEntryA, bibEntryB));

        GuiPreferences preferences = mock(GuiPreferences.class);
        when(preferences.getGroupsPreferences()).thenReturn(GroupsPreferences.getDefault());
        when(preferences.getSearchPreferences()).thenReturn(
                new SearchPreferences(SearchDisplayMode.FILTER, false, false, false, false, false, false, 0, 0, 0));
        when(preferences.getNameDisplayPreferences()).thenReturn(NameDisplayPreferences.getDefault());

        CurrentThreadTaskExecutor taskExecutor = new CurrentThreadTaskExecutor();

        SimpleListProperty<GroupTreeNode> selectedGroups = new SimpleListProperty<>(FXCollections.observableArrayList());
        OptionalObjectProperty<SearchQuery> searchQueryProperty = OptionalObjectProperty.empty();
        IntegerProperty resultSize = new SimpleIntegerProperty();

        MainTableDataModel model = new MainTableDataModel(
                bibDatabaseContext,
                preferences,
                taskExecutor,
                null,
                selectedGroups,
                searchQueryProperty,
                resultSize);

        BibEntryTableViewModel vmA = model.getViewModelByCitationKey("A").orElseThrow();
        BibEntryTableViewModel vmB = model.getViewModelByCitationKey("B").orElseThrow();

        selectedGroups.set(FXCollections.observableArrayList(getKeywordGroup(StandardField.AUTHOR, "Alice")));

        assertTrue(vmA.isMatchedByGroup());
        assertTrue(vmA.isVisibleByGroup());
        assertEquals(1, resultSize.get());

        assertFalse(vmB.isMatchedByGroup());
        assertFalse(vmB.isVisibleByGroup());
    }

    @Test
    void latestGroupSelectionWinsWhenGroupMatchTasksCompleteOutOfOrder() throws Exception {
        BibDatabaseContext bibDatabaseContext = new BibDatabaseContext();
        BibEntry bibEntryA = new BibEntry().withCitationKey("A").withField(StandardField.AUTHOR, "Alice");
        BibEntry bibEntryB = new BibEntry().withCitationKey("B").withField(StandardField.AUTHOR, "Bob");
        bibDatabaseContext.getDatabase().insertEntries(List.of(bibEntryA, bibEntryB));

        GuiPreferences preferences = mock(GuiPreferences.class);
        when(preferences.getGroupsPreferences()).thenReturn(GroupsPreferences.getDefault());
        when(preferences.getSearchPreferences()).thenReturn(
                new SearchPreferences(SearchDisplayMode.FILTER, false, false, false, false, false, false, 0, 0, 0));
        when(preferences.getNameDisplayPreferences()).thenReturn(NameDisplayPreferences.getDefault());

        List<BackgroundTask<?>> groupMatchTasks = new ArrayList<>();
        TaskExecutor taskExecutor = mock(TaskExecutor.class);
        when(taskExecutor.execute(any())).thenAnswer(invocation -> {
            groupMatchTasks.add(invocation.getArgument(0));
            return CompletableFuture.completedFuture(null);
        });

        SimpleListProperty<GroupTreeNode> selectedGroups = new SimpleListProperty<>(FXCollections.observableArrayList());
        MainTableDataModel model = new MainTableDataModel(
                bibDatabaseContext,
                preferences,
                taskExecutor,
                null,
                selectedGroups,
                OptionalObjectProperty.empty(),
                new SimpleIntegerProperty());

        BibEntryTableViewModel vmA = model.getViewModelByCitationKey("A").orElseThrow();
        BibEntryTableViewModel vmB = model.getViewModelByCitationKey("B").orElseThrow();

        selectedGroups.set(FXCollections.observableArrayList(getKeywordGroup(StandardField.AUTHOR, "Alice")));
        selectedGroups.set(FXCollections.observableArrayList(getKeywordGroup(StandardField.AUTHOR, "Bob")));

        assertEquals(2, groupMatchTasks.size());

        executeTask(groupMatchTasks.getLast());
        executeTask(groupMatchTasks.getFirst());

        assertFalse(vmA.isMatchedByGroup());
        assertTrue(vmB.isMatchedByGroup());
    }

    @Test
    void staleIndexedEntryUpdateDoesNotOverrideCurrentSearchOrGroupMatches() throws Exception {
        BibDatabaseContext bibDatabaseContext = new BibDatabaseContext();
        BibEntry bibEntryA = new BibEntry().withCitationKey("A").withField(StandardField.AUTHOR, "Alice");
        BibEntry bibEntryB = new BibEntry().withCitationKey("B").withField(StandardField.AUTHOR, "Bob");
        bibDatabaseContext.getDatabase().insertEntries(List.of(bibEntryA, bibEntryB));

        GuiPreferences preferences = mock(GuiPreferences.class);
        when(preferences.getGroupsPreferences()).thenReturn(GroupsPreferences.getDefault());
        when(preferences.getSearchPreferences()).thenReturn(
                new SearchPreferences(SearchDisplayMode.FILTER, false, false, false, false, false, false, 0, 0, 0));
        when(preferences.getNameDisplayPreferences()).thenReturn(NameDisplayPreferences.getDefault());

        SearchContext searchContext = new SearchContext(
                new SimpleBooleanProperty(false),
                () -> new InMemorySearchBackend(bibDatabaseContext, new BibEntryPreferences(',')),
                () -> new InMemorySearchBackend(bibDatabaseContext, new BibEntryPreferences(',')));
        List<BackgroundTask<?>> submittedTasks = new ArrayList<>();
        TaskExecutor taskExecutor = mock(TaskExecutor.class);
        when(taskExecutor.execute(any())).thenAnswer(invocation -> {
            submittedTasks.add(invocation.getArgument(0));
            return CompletableFuture.completedFuture(null);
        });

        SimpleListProperty<GroupTreeNode> selectedGroups = new SimpleListProperty<>(FXCollections.observableArrayList());
        OptionalObjectProperty<SearchQuery> searchQueryProperty = OptionalObjectProperty.empty();
        IntegerProperty resultSize = new SimpleIntegerProperty();
        MainTableDataModel model = new MainTableDataModel(
                bibDatabaseContext,
                preferences,
                taskExecutor,
                searchContext,
                selectedGroups,
                searchQueryProperty,
                resultSize);

        BibEntryTableViewModel vmA = model.getViewModelByCitationKey("A").orElseThrow();
        BibEntryTableViewModel vmB = model.getViewModelByCitationKey("B").orElseThrow();

        selectedGroups.set(FXCollections.observableArrayList(getKeywordGroup(StandardField.AUTHOR, "Alice")));
        executeTask(submittedTasks.removeFirst());

        searchQueryProperty.setValue(Optional.of(new SearchQuery("author=Alice")));
        executeTask(submittedTasks.removeFirst());

        bibDatabaseContext.getDatabase().postEvent(new IndexAddedOrUpdatedEvent(List.of(bibEntryB)));
        BackgroundTask<?> staleIndexedEntryUpdate = submittedTasks.removeFirst();

        searchQueryProperty.setValue(Optional.of(new SearchQuery("author=Bob")));
        executeTask(submittedTasks.removeFirst());
        executeTask(staleIndexedEntryUpdate);

        assertFalse(vmA.isMatchedBySearch());
        assertTrue(vmA.isMatchedByGroup());
        assertTrue(vmB.isMatchedBySearch());
        assertFalse(vmB.isMatchedByGroup());
        assertEquals(0, resultSize.get());
    }

    @Test
    void deletingEntryKeepsSelectedGroupFilter() {
        List<BibEntry> visibleEntries = new ArrayList<>();

        Platform.runLater(() -> {
            BibDatabaseContext bibDatabaseContext = new BibDatabaseContext();

            BibEntry matchingEntry = new BibEntry()
                    .withCitationKey("matching")
                    .withField(StandardField.AUTHOR, "Alice");
            BibEntry nonMatchingEntry = new BibEntry()
                    .withCitationKey("nonMatching")
                    .withField(StandardField.AUTHOR, "Bob");
            bibDatabaseContext.getDatabase().insertEntries(List.of(matchingEntry, nonMatchingEntry));

            GuiPreferences preferences = mock(GuiPreferences.class);
            when(preferences.getGroupsPreferences()).thenReturn(GroupsPreferences.getDefault());
            when(preferences.getSearchPreferences()).thenReturn(
                    new SearchPreferences(SearchDisplayMode.FILTER, false, false, false, false, false, false, 0, 0, 0));
            when(preferences.getNameDisplayPreferences()).thenReturn(NameDisplayPreferences.getDefault());

            SimpleListProperty<GroupTreeNode> selectedGroups = new SimpleListProperty<>(FXCollections.observableArrayList());
            MainTableDataModel model = new MainTableDataModel(
                    bibDatabaseContext,
                    preferences,
                    new CurrentThreadTaskExecutor(),
                    null,
                    selectedGroups,
                    OptionalObjectProperty.empty(),
                    new SimpleIntegerProperty());

            selectedGroups.set(FXCollections.observableArrayList(getKeywordGroup(StandardField.AUTHOR, "Alice")));
            bibDatabaseContext.getDatabase().removeEntry(matchingEntry);

            visibleEntries.addAll(model.getEntriesFilteredAndSorted().stream()
                                       .map(BibEntryTableViewModel::getEntry)
                                       .toList());
        });
        JavaFxExtension.awaitEvents();

        assertEquals(List.of(), visibleEntries);
    }

    private static GroupTreeNode getKeywordGroup(Field field, String searchExpression) {
        return GroupTreeNode.fromGroup(new WordKeywordGroup(searchExpression, GroupHierarchyType.INDEPENDENT, field, searchExpression, true, ',', false));
    }

    private static <V> void executeTask(BackgroundTask<V> task) throws Exception {
        V result = task.call();

        Consumer<V> onSuccess = task.getOnSuccess();
        if (onSuccess != null) {
            // BackgroundTask invokes completion callbacks on the JavaFX thread in production.
            JavaFxExtension.invokeAndWait(() -> onSuccess.accept(result));
        }
    }

    @Test
    void selectedIncludingGroupUpdatesTableWhenSubgroupMoves() {
        BibDatabaseContext context = new BibDatabaseContext();

        BibEntry alphaEntry = new BibEntry()
                .withCitationKey("Alpha")
                .withField(StandardField.KEYWORDS, "alpha");
        BibEntry betaEntry = new BibEntry()
                .withCitationKey("Beta")
                .withField(StandardField.KEYWORDS, "beta");

        context.getDatabase().insertEntries(List.of(alphaEntry, betaEntry));

        GuiPreferences preferences = mock(GuiPreferences.class);
        when(preferences.getGroupsPreferences()).thenReturn(GroupsPreferences.getDefault());
        when(preferences.getSearchPreferences()).thenReturn(
                new SearchPreferences(SearchDisplayMode.FILTER, false, false, false, false, false, false, 0, 0, 0));
        when(preferences.getNameDisplayPreferences()).thenReturn(NameDisplayPreferences.getDefault());

        CurrentThreadTaskExecutor executor = new CurrentThreadTaskExecutor();

        SimpleListProperty<GroupTreeNode> selectedGroups = new SimpleListProperty<>(FXCollections.observableArrayList());

        StateManager stateManager = mock(StateManager.class);
        when(stateManager.getSelectedEntries()).thenReturn(FXCollections.emptyObservableList());
        when(stateManager.getSelectedGroups(context)).thenReturn(selectedGroups);

        GroupTreeNode rootNode = new GroupTreeNode(
                new AllEntriesGroup("All entries"));

        GroupTreeNode parentNode = rootNode.addSubgroup(
                new WordKeywordGroup("Alpha", GroupHierarchyType.INCLUDING,
                        StandardField.KEYWORDS, "alpha", true, ',', false));

        GroupTreeNode childNode = parentNode.addSubgroup(
                new WordKeywordGroup("Beta", GroupHierarchyType.INDEPENDENT,
                        StandardField.KEYWORDS, "beta", true, ',', false));

        GroupNodeViewModel rootVm = new GroupNodeViewModel(
                context, stateManager, executor, rootNode, new CustomLocalDragboard(), preferences);

        GroupNodeViewModel parentVm = rootVm.findGroupNodeViewModel(parentNode).orElseThrow();

        MainTableDataModel model = new MainTableDataModel(
                context, preferences, executor, null,
                selectedGroups, OptionalObjectProperty.empty(), new SimpleIntegerProperty());

        try {
            selectedGroups.add(parentNode);

            BibEntryTableViewModel alphaVm = model.getViewModelByCitationKey("Alpha").orElseThrow();
            BibEntryTableViewModel betaVm = model.getViewModelByCitationKey("Beta").orElseThrow();

            assertTrue(alphaVm.isMatchedByGroup());
            assertTrue(betaVm.isMatchedByGroup());

            rootVm.findGroupNodeViewModel(childNode).orElseThrow().moveTo(rootVm);

            assertSame(parentNode, selectedGroups.getFirst());
            assertTrue(alphaVm.isMatchedByGroup());
            assertFalse(betaVm.isMatchedByGroup());
            assertFalse(betaVm.isVisibleByGroup());

            rootVm.findGroupNodeViewModel(childNode).orElseThrow().moveTo(parentVm);

            assertSame(parentNode, selectedGroups.getFirst());
            assertTrue(betaVm.isMatchedByGroup());
            assertTrue(betaVm.isVisibleByGroup());
        } finally {
            model.unbind();
        }
    }
}
