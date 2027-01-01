package org.jabref.gui.maintable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import javafx.beans.InvalidationListener;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleListProperty;
import javafx.collections.FXCollections;

import org.jabref.gui.groups.GroupsPreferences;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.testutils.JavaFxExtension;
import org.jabref.logic.search.SearchContext;
import org.jabref.logic.search.SearchPreferences;
import org.jabref.logic.search.inmemory.InMemorySearchBackend;
import org.jabref.logic.util.CurrentThreadTaskExecutor;
import org.jabref.logic.util.OptionalObjectProperty;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryPreferences;
import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.field.OrFields;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.groups.GroupHierarchyType;
import org.jabref.model.groups.GroupTreeNode;
import org.jabref.model.groups.WordKeywordGroup;
import org.jabref.model.search.query.SearchQuery;

import com.google.common.collect.MoreCollectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(JavaFxExtension.class)
class MainTableEntryDeletionTest {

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
    void bulkDeletionDoesNotTriggerAnotherDeletionThroughAnUnrelatedBinding() {
        BibDatabaseContext context = new BibDatabaseContext();
        BibEntry first = new BibEntry().withField(StandardField.YEAR, "2020");
        BibEntry second = new BibEntry().withField(StandardField.YEAR, "2021");
        List<BibEntry> unrelated = createUnrelatedEntries(11);
        context.getDatabase().insertEntries(first, second);
        context.getDatabase().insertEntries(unrelated);
        MainTableDataModel model = createModel(context,
                new SimpleListProperty<>(FXCollections.observableArrayList()), OptionalObjectProperty.empty());
        try {
            JavaFxExtension.invokeAndWait(() -> {
                var year = findRow(model, first).getFields(new OrFields(StandardField.YEAR));
                assertEquals("2020", year.getValue());
                year.addListener((InvalidationListener) _ -> context.getDatabase().removeEntry(second));

                context.getDatabase().removeEntries(unrelated);
            });
            JavaFxExtension.awaitEvents();
            JavaFxExtension.invokeAndWait(() -> {
                List<BibEntryTableViewModel> rows = model.getEntriesFilteredAndSorted();
                assertEquals(2, rows.size());
                assertSame(first, rows.getFirst().getEntry());
                assertSame(second, rows.getLast().getEntry());
            });
        } finally {
            JavaFxExtension.invokeAndWait(model::unbind);
        }
    }

    @Test
    void bulkDeletionClearsInheritedValueAndSkipsSiblingRemovedDuringRefresh() {
        BibDatabaseContext context = new BibDatabaseContext();
        // Deleting an entry clears direct references to it, which already refreshes direct children.
        // A grandchild keeps its own fields, so only the row refresh can update its inherited value.
        BibEntry source = new BibEntry().withCitationKey("source").withField(StandardField.YEAR, "2020");
        BibEntry parent = new BibEntry().withCitationKey("parent").withField(StandardField.XDATA, "source");
        BibEntry inheriting = new BibEntry().withCitationKey("inheriting").withField(StandardField.XDATA, "parent");
        BibEntry sibling = new BibEntry().withCitationKey("sibling").withField(StandardField.XDATA, "parent");
        AtomicInteger siblingInvalidations = new AtomicInteger();
        List<BibEntry> toDelete = new ArrayList<>(createUnrelatedEntries(10));
        toDelete.add(source);
        context.getDatabase().insertEntries(parent, inheriting, sibling);
        context.getDatabase().insertEntries(toDelete);
        MainTableDataModel model = createModel(context,
                new SimpleListProperty<>(FXCollections.observableArrayList()), OptionalObjectProperty.empty());
        try {
            BibEntryTableViewModel row = findRow(model, inheriting);
            JavaFxExtension.invokeAndWait(() -> {
                var year = row.getFields(new OrFields(StandardField.YEAR));
                assertEquals("2020", year.getValue());
                var siblingYear = findRow(model, sibling).getFields(new OrFields(StandardField.YEAR));
                assertEquals("2020", siblingYear.getValue());
                siblingYear.addListener((InvalidationListener) _ -> siblingInvalidations.incrementAndGet());
                year.addListener((InvalidationListener) _ -> context.getDatabase().removeEntry(sibling));

                context.getDatabase().removeEntries(toDelete);
                assertSame(sibling, findRow(model, sibling).getEntry());
            });
            JavaFxExtension.awaitEvents();
            JavaFxExtension.invokeAndWait(() -> {
                assertEquals(0, siblingInvalidations.get());
                assertEquals(List.of(parent, inheriting), model.getEntriesFilteredAndSorted().stream()
                                                               .map(BibEntryTableViewModel::getEntry)
                                                               .toList());
                assertSame(row, findRow(model, inheriting));
                assertEquals("", row.getFields(new OrFields(StandardField.YEAR)).getValue());
            });
        } finally {
            JavaFxExtension.invokeAndWait(model::unbind);
        }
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
        BibEntryPreferences entryPreferences = mock(BibEntryPreferences.class);
        when(entryPreferences.getKeywordSeparator()).thenReturn(',');
        SearchContext search = new SearchContext(
                new SimpleBooleanProperty(false),
                () -> new InMemorySearchBackend(context, entryPreferences),
                () -> new InMemorySearchBackend(context, entryPreferences));
        return new MainTableDataModel(context, preferences, new CurrentThreadTaskExecutor(),
                search, selectedGroups, query, new SimpleIntegerProperty());
    }

    private static GroupTreeNode getKeywordGroup(Field field, String searchExpression) {
        return GroupTreeNode.fromGroup(new WordKeywordGroup(searchExpression, GroupHierarchyType.INDEPENDENT, field, searchExpression, true, ',', false));
    }
}
