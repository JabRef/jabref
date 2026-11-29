package org.jabref.gui.maintable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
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
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.collections.transformation.SortedList;
import javafx.scene.control.TableView;

import org.jabref.gui.groups.GroupsPreferences;
import org.jabref.gui.maintable.columns.NameColumn;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.testutils.JavaFxExtension;
import org.jabref.logic.bibtex.comparator.EntryComparator;
import org.jabref.logic.search.SearchContext;
import org.jabref.logic.search.SearchPreferences;
import org.jabref.logic.search.inmemory.InMemorySearchBackend;
import org.jabref.logic.util.BackgroundTask;
import org.jabref.logic.util.CurrentThreadTaskExecutor;
import org.jabref.logic.util.OptionalObjectProperty;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryPreferences;
import org.jabref.model.entry.BibtexString;
import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.field.FieldFactory;
import org.jabref.model.entry.field.OrFields;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.groups.GroupHierarchyType;
import org.jabref.model.groups.GroupTreeNode;
import org.jabref.model.groups.WordKeywordGroup;
import org.jabref.model.search.SearchDisplayMode;
import org.jabref.model.search.event.IndexAddedOrUpdatedEvent;
import org.jabref.model.search.query.SearchQuery;
import org.jabref.model.search.query.SearchResults;

import com.google.common.collect.MoreCollectors;
import com.tobiasdiez.easybind.EasyBind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(JavaFxExtension.class)
class MainTableDataModelTest {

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

    @ParameterizedTest
    @ValueSource(ints = {10, 11})
    void deletingEntriesKeepsSearchAndGroupFilters(int numberToDelete) {
        JavaFxExtension.invokeAndWait(() -> {
            BibDatabaseContext context = new BibDatabaseContext();
            BibEntry matchesBoth = new BibEntry().withField(StandardField.AUTHOR, "Alice").withField(StandardField.TITLE, "Reviewed");
            BibEntry matchesGroupOnly = new BibEntry().withField(StandardField.AUTHOR, "Bob").withField(StandardField.TITLE, "Reviewed");
            BibEntry matchesSearchOnly = new BibEntry().withField(StandardField.AUTHOR, "Alice").withField(StandardField.TITLE, "Unread");
            List<BibEntry> toDelete = IntStream.range(0, numberToDelete)
                                               .mapToObj(i -> new BibEntry().withCitationKey("delete" + i)
                                                                            .withField(StandardField.AUTHOR, "Alice")
                                                                            .withField(StandardField.TITLE, "Reviewed"))
                                               .toList();
            context.getDatabase().insertEntries(matchesBoth, matchesGroupOnly, matchesSearchOnly);
            context.getDatabase().insertEntries(toDelete);

            SimpleListProperty<GroupTreeNode> selectedGroups = new SimpleListProperty<>(FXCollections.observableArrayList());
            OptionalObjectProperty<SearchQuery> query = OptionalObjectProperty.empty();
            MainTableDataModel model = createModel(context, selectedGroups, query);
            try {
                selectedGroups.set(FXCollections.observableArrayList(getKeywordGroup(StandardField.TITLE, "Reviewed")));
                query.setValue(Optional.of(new SearchQuery("author=Alice")));
                assertEquals(numberToDelete + 1, model.getEntriesFilteredAndSorted().size());

                context.getDatabase().removeEntries(toDelete);

                assertEquals(List.of(matchesBoth), model.getEntriesFilteredAndSorted().stream()
                                                        .map(BibEntryTableViewModel::getEntry)
                                                        .toList());
            } finally {
                model.unbind();
            }
        });
    }

    @Test
    void bulkDeletionClearsValueInheritedFromDeletedEntry() {
        JavaFxExtension.invokeAndWait(() -> {
            BibDatabaseContext context = new BibDatabaseContext();
            // Deleting an entry clears direct references to it, which already refreshes direct children.
            // A grandchild keeps its own fields, so only the row refresh can update its inherited value.
            BibEntry source = new BibEntry().withCitationKey("source").withField(StandardField.YEAR, "2020");
            BibEntry parent = new BibEntry().withCitationKey("parent").withField(StandardField.XDATA, "source");
            BibEntry inheriting = new BibEntry().withCitationKey("inheriting").withField(StandardField.XDATA, "parent");
            List<BibEntry> unrelated = createUnrelatedEntries(10);
            context.getDatabase().insertEntries(source, parent, inheriting);
            context.getDatabase().insertEntries(unrelated);
            MainTableDataModel model = createModel(context,
                    new SimpleListProperty<>(FXCollections.observableArrayList()), OptionalObjectProperty.empty());
            try {
                BibEntryTableViewModel row = findRow(model, inheriting);
                var year = row.getFields(new OrFields(StandardField.YEAR));
                assertEquals("2020", year.getValue());

                List<BibEntry> toDelete = new ArrayList<>(unrelated);
                toDelete.add(source);
                context.getDatabase().removeEntries(toDelete);

                assertSame(row, findRow(model, inheriting));
                assertEquals("", year.getValue());
            } finally {
                model.unbind();
            }
        });
    }

    @Test
    void bulkDeletionKeepsSeparateRowsForEntriesWithIdenticalFields() {
        JavaFxExtension.invokeAndWait(() -> {
            BibDatabaseContext context = new BibDatabaseContext();
            BibEntry original = new BibEntry().withField(StandardField.AUTHOR, "Alice").withField(StandardField.TITLE, "Reviewed");
            BibEntry duplicate = new BibEntry().withField(StandardField.AUTHOR, "Alice").withField(StandardField.TITLE, "Reviewed");
            List<BibEntry> toDelete = createUnrelatedEntries(11);
            context.getDatabase().insertEntries(original, duplicate);
            context.getDatabase().insertEntries(toDelete);
            MainTableDataModel model = createModel(context,
                    new SimpleListProperty<>(FXCollections.observableArrayList()), OptionalObjectProperty.empty());
            try {
                BibEntryTableViewModel originalRow = findRow(model, original);
                BibEntryTableViewModel duplicateRow = findRow(model, duplicate);

                context.getDatabase().removeEntries(toDelete);

                List<BibEntryTableViewModel> rows = model.getEntriesFilteredAndSorted();
                assertEquals(2, rows.size());
                assertSame(originalRow, findRow(model, original));
                assertSame(duplicateRow, findRow(model, duplicate));
                assertSame(original, originalRow.getEntry());
                assertSame(duplicate, duplicateRow.getEntry());
            } finally {
                model.unbind();
            }
        });
    }

    private static List<BibEntry> createUnrelatedEntries(int count) {
        return IntStream.range(0, count)
                        .mapToObj(i -> new BibEntry().withCitationKey("unrelated" + i))
                        .toList();
    }

    private static BibEntryTableViewModel findRow(MainTableDataModel model, BibEntry entry) {
        return model.getEntriesFilteredAndSorted().stream()
                    .filter(row -> row.getEntry() == entry)
                    .collect(MoreCollectors.onlyElement());
    }

    private static MainTableDataModel createModel(BibDatabaseContext context,
                                                  SimpleListProperty<GroupTreeNode> selectedGroups,
                                                  OptionalObjectProperty<SearchQuery> query) {
        GuiPreferences preferences = mock(GuiPreferences.class);
        when(preferences.getGroupsPreferences()).thenReturn(GroupsPreferences.getDefault());
        when(preferences.getSearchPreferences()).thenReturn(SearchPreferences.getDefault());
        when(preferences.getNameDisplayPreferences()).thenReturn(NameDisplayPreferences.getDefault());
        SearchContext search = new SearchContext(
                new SimpleBooleanProperty(false),
                () -> new InMemorySearchBackend(context, new BibEntryPreferences(',')),
                () -> new InMemorySearchBackend(context, new BibEntryPreferences(',')));
        return new MainTableDataModel(context, preferences, new CurrentThreadTaskExecutor(),
                search, selectedGroups, query, new SimpleIntegerProperty());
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
}
