package org.jabref.gui.maintable;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleListProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleSetProperty;
import javafx.beans.value.ObservableValue;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.stage.Stage;

import org.jabref.gui.collab.entrychange.EntryChange;
import org.jabref.gui.groups.GroupViewMode;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.testutils.JavaFxTest;
import org.jabref.logic.search.SearchContext;
import org.jabref.logic.undo.JabRefUndoManager;
import org.jabref.logic.util.CurrentThreadTaskExecutor;
import org.jabref.logic.util.OptionalObjectProperty;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.FieldFactory;
import org.jabref.model.entry.field.OrFields;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.types.StandardEntryType;
import org.jabref.model.search.SearchDisplayMode;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Answers.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@NullMarked
class MainTableCrossrefTest extends JavaFxTest {
    private final BibEntry parent = new BibEntry(StandardEntryType.Book)
            .withCitationKey("parent")
            .withField(StandardField.YEAR, "2020");
    private final BibEntry otherParent = new BibEntry(StandardEntryType.Book)
            .withCitationKey("other")
            .withField(StandardField.YEAR, "2030");
    private final BibEntry child = new BibEntry(StandardEntryType.InBook)
            .withCitationKey("child")
            .withField(StandardField.CROSSREF, "parent");
    private final BibDatabase database = new BibDatabase(List.of(parent, otherParent, child));
    private MainTableDataModel tableModel;
    private BibEntryTableViewModel childRow;
    private ObservableValue<String> yearCell;
    private ObservableValue<String> inheritedCell;
    private ObservableValue<BibEntryTableViewModel.NameValue> nameCell;

    @Override
    public void start(Stage stage) {
        GuiPreferences preferences = mock(GuiPreferences.class, RETURNS_DEEP_STUBS);
        var groupsPreferences = preferences.getGroupsPreferences();
        doReturn(EnumSet.of(GroupViewMode.INTERSECTION, GroupViewMode.FILTER)).when(groupsPreferences).getGroupViewMode();
        when(preferences.getGroupsPreferences().groupViewModeProperty()).thenReturn(
                new SimpleSetProperty<>(FXCollections.observableSet(GroupViewMode.INTERSECTION, GroupViewMode.FILTER)));
        when(preferences.getSearchPreferences().getSearchDisplayMode()).thenReturn(SearchDisplayMode.FILTER);
        when(preferences.getSearchPreferences().searchDisplayModeProperty()).thenReturn(new SimpleObjectProperty<>(SearchDisplayMode.FILTER));
        when(preferences.getNameDisplayPreferences().getDisplayStyle()).thenReturn(NameDisplayPreferences.DisplayStyle.NATBIB);
        when(preferences.getNameDisplayPreferences().getAbbreviationStyle()).thenReturn(NameDisplayPreferences.AbbreviationStyle.FULL);

        tableModel = new MainTableDataModel(
                new BibDatabaseContext(database), preferences, new CurrentThreadTaskExecutor(), mock(SearchContext.class),
                new SimpleListProperty<>(FXCollections.observableArrayList()),
                OptionalObjectProperty.empty(), new SimpleIntegerProperty());
        childRow = tableModel.getViewModelByIndex(database.indexOf(child)).orElseThrow();
        yearCell = childRow.getFields(new OrFields(StandardField.YEAR));
        inheritedCell = yearCell;
        assertEquals("2020", yearCell.getValue());
    }

    @AfterEach
    void unbindTable() {
        interact(tableModel::unbind);
    }

    // [utest->req~maintable.crossref.updates~1]
    @ParameterizedTest
    @CsvSource(textBlock = """
            year, 2020,       2025,       2025
            year, '',         2025,       2025
            year, 2020,       '',         ''
            date, 2020-01-01, 2025-02-01, 2025
            """)
    void updatesInheritedYearWhenParentFieldChanges(String fieldName, String initialValue, String newValue, String expected) {
        interact(() -> {
            var field = FieldFactory.parseField(fieldName);
            parent.clearField(StandardField.YEAR);
            parent.setField(field, initialValue);
            yearCell.getValue();
        });
        awaitEvents();
        interact(() -> {
            yearCell.getValue();
            parent.setField(FieldFactory.parseField(fieldName), newValue);
        });

        assertYear(expected);
        interact(() -> {
            assertSame(yearCell, childRow.getFields(new OrFields(StandardField.YEAR)));
            assertEquals(Optional.empty(), child.getField(StandardField.YEAR));
        });
    }

    @ParameterizedTest
    @CsvSource(textBlock = """
            author, author,    Alpha,    Beta
            title,  booktitle, Old book, New book
            """)
    void updatesInheritedTextIncludingMappedFields(String sourceField, String targetField, String oldValue, String newValue) {
        interact(() -> {
            parent.setField(FieldFactory.parseField(sourceField), oldValue);
            inheritedCell = childRow.getFields(new OrFields(FieldFactory.parseField(targetField)));
            assertEquals(oldValue, inheritedCell.getValue());
        });
        awaitEvents();
        interact(() -> parent.setField(FieldFactory.parseField(sourceField), newValue));
        awaitEvents();

        interact(() -> assertEquals(newValue, inheritedCell.getValue()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"author", "bookauthor"})
    void updatesCachedInheritedNameDisplayAndSortValues(String fieldName) {
        interact(() -> {
            parent.setField(StandardField.AUTHOR, "Alpha");
            nameCell = childRow.getNameFields(new OrFields(FieldFactory.parseField(fieldName)));
            assertEquals("Alpha", nameCell.getValue().display());
        });
        awaitEvents();
        interact(() -> {
            nameCell.getValue();
            parent.setField(StandardField.AUTHOR, "Beta");
        });
        awaitEvents();

        interact(() -> {
            assertEquals("Beta", nameCell.getValue().display());
            assertEquals("Beta", nameCell.getValue().sortNames().getAsLastNames(false));
            assertSame(nameCell, childRow.getNameFields(new OrFields(FieldFactory.parseField(fieldName))));
        });
    }

    @Test
    void followsNewParentAfterCrossrefChanges() {
        interact(() -> {
            child.setField(StandardField.CROSSREF, "other");
            assertEquals("2030", yearCell.getValue());
        });
        awaitEvents();
        interact(() -> otherParent.setField(StandardField.YEAR, "2035"));

        assertYear("2035");
    }

    @ParameterizedTest
    @CsvSource(textBlock = """
            other, 2030
            '',    ''
            """)
    void leavesCellValidWhenPreviousParentChanges(String crossref, String expected) {
        AtomicInteger invalidations = new AtomicInteger();
        interact(() -> child.setField(StandardField.CROSSREF, crossref));
        awaitEvents();
        interact(() -> {
            assertEquals(expected, yearCell.getValue());
            yearCell.addListener((InvalidationListener) _ -> invalidations.incrementAndGet());
            parent.setField(StandardField.YEAR, "2025");
        });
        awaitEvents();

        assertEquals(0, invalidations.get());
    }

    @Test
    void preservesExplicitChildFieldValue() {
        interact(() -> child.setField(StandardField.YEAR, "1999"));
        awaitEvents();
        interact(() -> parent.setField(StandardField.YEAR, "2025"));

        assertYear("1999");
    }

    @Test
    void resumesInheritanceAfterRemovingExplicitChildValue() {
        interact(() -> child.setField(StandardField.YEAR, "1999"));
        awaitEvents();
        interact(() -> {
            yearCell.getValue();
            child.clearField(StandardField.YEAR);
        });
        awaitEvents();
        interact(() -> {
            yearCell.getValue();
            parent.setField(StandardField.YEAR, "2025");
        });

        assertYear("2025");
    }

    @Test
    void resolvesCrossrefWhenMissingParentIsInserted() {
        interact(() -> child.setField(StandardField.CROSSREF, "later"));
        assertYear("");
        interact(() -> database.insertEntry(new BibEntry()
                .withCitationKey("later").withField(StandardField.YEAR, "2040")));

        assertYear("2040");
    }

    @Test
    void resolvesCrossrefWhenExistingParentGetsMatchingCitationKey() {
        BibEntry keylessParent = new BibEntry().withField(StandardField.YEAR, "2040");
        interact(() -> {
            database.insertEntry(keylessParent);
            child.setField(StandardField.CROSSREF, "later");
        });
        assertYear("");
        interact(() -> keylessParent.setCitationKey("later"));

        assertYear("2040");
    }

    @Test
    void resolvesCrossrefWhenParentsAreInsertedTogether() {
        interact(() -> child.setField(StandardField.CROSSREF, "later"));
        assertYear("");
        interact(() -> database.insertEntries(List.of(
                new BibEntry().withCitationKey("unrelated").withField(StandardField.YEAR, "2050"),
                new BibEntry().withCitationKey("later").withField(StandardField.YEAR, "2040"))));

        assertYear("2040");
    }

    @Test
    void resolvesInsertedParentWhenTableIndicesChange() {
        interact(() -> {
            database.removeEntry(otherParent);
            child.setField(StandardField.CROSSREF, "other");
        });
        assertYear("");
        interact(() -> database.insertEntry(otherParent));

        assertYear("2030");
    }

    @Test
    void followsParentAfterCitationKeyChanges() {
        interact(() -> parent.setCitationKey("renamed"));
        assertYear("2020");
        interact(() -> {
            assertEquals(Optional.of("renamed"), child.getField(StandardField.CROSSREF));
            parent.setField(StandardField.YEAR, "2025");
        });

        assertYear("2025");
    }

    @Test
    void updatesExistingCellWhenExternalEditReplacesParent() {
        BibEntry editedParent = new BibEntry(parent).withField(StandardField.YEAR, "2025");
        EntryChange change = new EntryChange(parent, editedParent, new BibDatabaseContext(database));
        JabRefUndoManager undoManager = new JabRefUndoManager();

        interact(() -> undoManager.addEdit("External parent edit", change::applyChange));

        assertYear("2025");
        interact(() -> assertSame(yearCell, childRow.getFields(new OrFields(StandardField.YEAR))));
    }

    @Test
    void clearsInheritedValueWhenParentIsRemoved() {
        interact(() -> database.removeEntry(parent));

        assertYear("");
    }

    @Test
    void updatesInheritanceWhenParentTypeChanges() {
        interact(() -> {
            parent.setField(StandardField.TITLE, "Book title");
            inheritedCell = childRow.getFields(new OrFields(StandardField.BOOKTITLE));
            assertEquals("Book title", inheritedCell.getValue());
        });
        awaitEvents();
        interact(() -> parent.setType(StandardEntryType.Misc));
        awaitEvents();

        interact(() -> assertEquals("", inheritedCell.getValue()));
    }

    // [utest->req~maintable.crossref.updates~1]
    @Test
    void refreshesChildrenWithIdenticalContent() {
        BibEntry identicalChild = new BibEntry(child);
        interact(() -> database.insertEntry(identicalChild));
        awaitEvents();
        interact(() -> {
            inheritedCell = tableModel.getViewModelByIndex(database.indexOf(identicalChild)).orElseThrow()
                                      .getFields(new OrFields(StandardField.YEAR));
            assertEquals("2020", inheritedCell.getValue());
            parent.setField(StandardField.YEAR, "2025");
        });

        assertYear("2025");
        interact(() -> assertEquals("2025", inheritedCell.getValue()));
    }

    @Test
    void updatesAllChildrenOfChangedParent() {
        BibEntry sibling = new BibEntry().withCitationKey("child").withField(StandardField.CROSSREF, "parent");
        interact(() -> database.insertEntry(sibling));
        awaitEvents();
        interact(() -> {
            inheritedCell = tableModel.getViewModelByIndex(database.indexOf(sibling)).orElseThrow()
                                      .getFields(new OrFields(StandardField.YEAR));
            assertEquals("2020", inheritedCell.getValue());
            parent.setField(StandardField.YEAR, "2025");
        });

        assertYear("2025");
        interact(() -> assertEquals("2025", inheritedCell.getValue()));
    }

    @Test
    void doesNotInvalidateRemovedChild() {
        AtomicInteger invalidations = new AtomicInteger();
        interact(() -> database.removeEntry(child));
        awaitEvents();
        interact(() -> {
            yearCell.getValue();
            yearCell.addListener((InvalidationListener) _ -> invalidations.incrementAndGet());
            parent.setField(StandardField.YEAR, "2025");
        });
        awaitEvents();

        assertEquals(0, invalidations.get());
    }

    @Test
    void doesNotInvalidateRowsThatOnlyHaveOtherEntryLinks() {
        AtomicInteger invalidations = new AtomicInteger();
        interact(() -> {
            child.setField(StandardField.CROSSREF, "other");
            child.setField(StandardField.RELATED, "parent");
        });
        awaitEvents();
        interact(() -> {
            yearCell.getValue();
            yearCell.addListener((InvalidationListener) _ -> invalidations.incrementAndGet());
            parent.setField(StandardField.YEAR, "2025");
        });
        awaitEvents();

        assertEquals(0, invalidations.get());
    }

    @Test
    void appliesBackgroundFieldChangesOnJavaFxThread() throws Exception {
        List<String> values = new ArrayList<>();
        List<Boolean> fxThreads = new ArrayList<>();
        interact(() -> yearCell.addListener((_, _, value) -> {
            values.add(value);
            fxThreads.add(Platform.isFxApplicationThread());
        }));

        CompletableFuture.runAsync(() -> parent.setField(StandardField.YEAR, "2025")).get(10, TimeUnit.SECONDS);
        awaitEvents();

        interact(() -> {
            assertEquals(List.of("2025"), values);
            assertEquals(List.of(true), fxThreads);
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void ignoresUpdatesAfterUnbindIncludingAlreadyQueuedUpdates(boolean changeBeforeUnbind) {
        interact(() -> {
            if (changeBeforeUnbind) {
                parent.setField(StandardField.YEAR, "2025");
            }
            tableModel.unbind();
            if (!changeBeforeUnbind) {
                parent.setField(StandardField.YEAR, "2025");
            }
        });

        assertYear("2020");
    }

    @ParameterizedTest
    @CsvSource(textBlock = """
            2020, 2025, 2025
            '',   2025, 2025
            2020, '',   ''
            """)
    void updatesYearInheritedThroughParentsXdata(String initialValue, String newValue, String expected) {
        BibEntry data = new BibEntry().withCitationKey("data").withField(StandardField.YEAR, initialValue);
        interact(() -> {
            database.insertEntry(data);
            parent.clearField(StandardField.YEAR);
            parent.setField(StandardField.XDATA, "data");
        });
        assertYear(initialValue);
        interact(() -> data.setField(StandardField.YEAR, newValue));

        assertYear(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing, data", " data , missing "})
    void followsNestedXdataIncludingCommaSeparatedKeys(String references) {
        BibEntry data = new BibEntry().withCitationKey("data").withField(StandardField.YEAR, "2040");
        BibEntry intermediate = new BibEntry().withCitationKey("intermediate").withField(StandardField.XDATA, references);
        interact(() -> {
            database.insertEntries(List.of(data, intermediate));
            parent.clearField(StandardField.YEAR);
            parent.setField(StandardField.XDATA, "intermediate");
        });
        assertYear("2040");
        interact(() -> data.setField(StandardField.YEAR, "2045"));

        assertYear("2045");
    }

    @Test
    void updatesDirectXdataInheritanceWithoutCrossref() {
        interact(() -> {
            child.clearField(StandardField.CROSSREF);
            child.setField(StandardField.XDATA, "parent");
        });
        assertYear("2020");
        interact(() -> parent.setField(StandardField.YEAR, "2025"));

        assertYear("2025");
    }

    @Test
    void resolvesMissingXdataSourceWhenInserted() {
        interact(() -> {
            parent.clearField(StandardField.YEAR);
            parent.setField(StandardField.XDATA, "later");
        });
        assertYear("");
        interact(() -> database.insertEntry(new BibEntry().withCitationKey("later").withField(StandardField.YEAR, "2040")));

        assertYear("2040");
    }

    @Test
    void clearsValueWhenXdataSourceIsRemoved() {
        interact(() -> {
            parent.clearField(StandardField.YEAR);
            parent.setField(StandardField.XDATA, "other");
        });
        assertYear("2030");
        interact(() -> database.removeEntry(otherParent));

        assertYear("");
    }

    @ParameterizedTest
    @ValueSource(strings = {"other", "missing, other"})
    void followsRenamedXdataSource(String references) {
        interact(() -> {
            parent.clearField(StandardField.YEAR);
            parent.setField(StandardField.XDATA, references);
        });
        assertYear("2030");
        interact(() -> otherParent.setCitationKey("renamed"));
        assertYear("2030");
        interact(() -> otherParent.setField(StandardField.YEAR, "2035"));

        assertYear("2035");
    }

    @Test
    void followsNewXdataSourceAndStopsFollowingOldSource() {
        BibEntry data = new BibEntry().withCitationKey("data").withField(StandardField.YEAR, "2040");
        interact(() -> {
            database.insertEntry(data);
            parent.clearField(StandardField.YEAR);
            parent.setField(StandardField.XDATA, "other");
        });
        assertYear("2030");
        interact(() -> parent.setField(StandardField.XDATA, "data"));
        assertYear("2040");
        AtomicInteger invalidations = new AtomicInteger();
        interact(() -> {
            yearCell.addListener((InvalidationListener) _ -> invalidations.incrementAndGet());
            otherParent.setField(StandardField.YEAR, "2035");
        });
        awaitEvents();
        assertEquals(0, invalidations.get());
        interact(() -> data.setField(StandardField.YEAR, "2045"));

        assertYear("2045");
    }

    @Test
    void terminatesOnCyclicXdataReferences() {
        interact(() -> {
            parent.clearField(StandardField.YEAR);
            parent.setField(StandardField.XDATA, "other");
            otherParent.setField(StandardField.XDATA, "parent");
        });
        assertYear("2030");
        interact(() -> otherParent.setField(StandardField.YEAR, "2035"));

        assertYear("2035");
        interact(() -> otherParent.clearField(StandardField.YEAR));
        assertYear("");
    }

    @Test
    void preservesParentFieldOverXdata() {
        interact(() -> parent.setField(StandardField.XDATA, "other"));
        assertYear("2020");
        interact(() -> otherParent.setField(StandardField.YEAR, "2035"));
        assertYear("2020");
        interact(() -> parent.clearField(StandardField.YEAR));

        assertYear("2035");
    }

    @Test
    void coalescesRepeatedParentChangesBeforeRefreshingChildren() {
        AtomicInteger reads = new AtomicInteger();
        interact(() -> {
            yearCell.addListener((InvalidationListener) _ -> {
                yearCell.getValue();
                reads.incrementAndGet();
            });
            for (int i = 1; i <= 100; i++) {
                parent.setField(StandardField.YEAR, String.valueOf(2020 + i));
            }
        });
        assertYear("2120");

        assertEquals(1, reads.get());
    }

    @Test
    void refreshesSharedXdataDependentsOncePerBatch() {
        AtomicInteger reads = new AtomicInteger();
        interact(() -> {
            child.setField(StandardField.XDATA, "other");
            parent.setField(StandardField.XDATA, "other");
        });
        assertYear("2030");
        interact(() -> {
            yearCell.addListener((InvalidationListener) _ -> {
                yearCell.getValue();
                reads.incrementAndGet();
            });
            otherParent.setField(StandardField.YEAR, "2035");
            parent.setField(StandardField.TITLE, "Changed title");
        });
        assertYear("2035");

        assertEquals(1, reads.get());
    }

    @Test
    void keepsXdataOrderWhenSourcesChange() {
        BibEntry data = new BibEntry().withCitationKey("data").withField(StandardField.YEAR, "2040");
        interact(() -> {
            database.insertEntry(data);
            parent.clearField(StandardField.YEAR);
            parent.setField(StandardField.XDATA, "other, data");
        });
        assertYear("2030");
        interact(() -> data.setField(StandardField.YEAR, "2045"));
        assertYear("2030");
        interact(() -> otherParent.clearField(StandardField.YEAR));

        assertYear("2045");
    }

    @Test
    void updatesNameDisplayAndSortThroughParentsXdata() {
        interact(() -> {
            otherParent.setField(StandardField.AUTHOR, "Alpha");
            parent.setField(StandardField.XDATA, "other");
            nameCell = childRow.getNameFields(new OrFields(StandardField.BOOKAUTHOR));
            assertEquals("Alpha", nameCell.getValue().display());
        });
        awaitEvents();
        interact(() -> {
            nameCell.getValue();
            otherParent.setField(StandardField.AUTHOR, "Beta");
        });
        awaitEvents();

        interact(() -> {
            assertEquals("Beta", nameCell.getValue().display());
            assertEquals("Beta", nameCell.getValue().sortNames().getAsLastNames(false));
        });
    }

    @Test
    void handlesFurtherParentChangesDuringCellNotification() {
        interact(() -> {
            yearCell.addListener((_, _, value) -> {
                if ("2025".equals(value)) {
                    parent.setField(StandardField.YEAR, "2035");
                }
            });
            parent.setField(StandardField.YEAR, "2025");
        });

        assertYear("2035");
    }

    @Test
    void skipsChildRemovedDuringAnotherCellNotification() {
        BibEntry sibling = new BibEntry(StandardEntryType.InBook)
                .withCitationKey("sibling")
                .withField(StandardField.CROSSREF, "parent");
        AtomicInteger invalidations = new AtomicInteger();
        interact(() -> database.insertEntry(sibling));
        awaitEvents();
        interact(() -> {
            var siblingYear = tableModel.getViewModelByIndex(database.indexOf(sibling)).orElseThrow().getFields(new OrFields(StandardField.YEAR));
            assertEquals("2020", siblingYear.getValue());
            siblingYear.addListener((InvalidationListener) _ -> invalidations.incrementAndGet());
            yearCell.addListener((_, _, value) -> {
                if ("2025".equals(value)) {
                    database.removeEntry(sibling);
                }
            });
            parent.setField(StandardField.YEAR, "2025");
        });
        awaitEvents();

        assertEquals(0, invalidations.get());
        assertYear("2025");
    }

    // [utest->req~maintable.crossref.updates~1]
    @Test
    void bulkDeletingUnrelatedEntriesDoesNotInvalidateInheritedValues() {
        List<BibEntry> unrelatedEntries = IntStream.range(0, 11)
                                                   .mapToObj(index -> new BibEntry().withCitationKey("unrelated" + index))
                                                   .toList();
        AtomicInteger invalidations = new AtomicInteger();
        AtomicInteger replacements = new AtomicInteger();
        interact(() -> database.insertEntries(unrelatedEntries));
        awaitEvents();
        interact(() -> {
            ListChangeListener<BibEntry> observeReplacement = change -> {
                while (change.next()) {
                    if (change.wasReplaced()) {
                        replacements.incrementAndGet();
                        yearCell = tableModel.getViewModelByIndex(database.indexOf(child)).orElseThrow()
                                             .getFields(new OrFields(StandardField.YEAR));
                        assertEquals("2020", yearCell.getValue());
                        yearCell.addListener((InvalidationListener) _ -> invalidations.incrementAndGet());
                    }
                }
            };
            database.getEntries().addListener(observeReplacement);
            try {
                database.removeEntries(unrelatedEntries);
            } finally {
                database.getEntries().removeListener(observeReplacement);
            }
        });
        awaitEvents();

        assertEquals(1, replacements.get());
        assertEquals(0, invalidations.get());
        assertYear("2020");
    }

    @Test
    void doesNotPropagateThroughUnsupportedCrossrefChains() {
        AtomicInteger invalidations = new AtomicInteger();
        interact(() -> parent.setField(StandardField.CROSSREF, "other"));
        assertYear("2020");
        interact(() -> {
            yearCell.addListener((InvalidationListener) _ -> invalidations.incrementAndGet());
            otherParent.setField(StandardField.YEAR, "2035");
        });
        awaitEvents();

        assertEquals(0, invalidations.get());
    }

    // [utest->req~maintable.crossref.updates~1]
    @Test
    void refreshesAllChildrenSharingAnEntryId() {
        BibEntry childWithSameId = new BibEntry(StandardEntryType.InBook)
                .withCitationKey("childWithSameId")
                .withField(StandardField.CROSSREF, "parent");
        childWithSameId.setId(child.getId());
        interact(() -> database.insertEntry(childWithSameId));
        awaitEvents();
        List<ObservableValue<String>> yearCells = new ArrayList<>();
        interact(() -> {
            tableModel.getEntriesFilteredAndSorted().stream()
                      .filter(row -> row.getEntry().getId().equals(child.getId()))
                      .map(row -> row.getFields(new OrFields(StandardField.YEAR)))
                      .forEach(yearCells::add);
            assertEquals(List.of("2020", "2020"), yearCells.stream().map(ObservableValue::getValue).toList());
            parent.setField(StandardField.YEAR, "2025");
        });
        awaitEvents();

        interact(() -> assertEquals(List.of("2025", "2025"), yearCells.stream().map(ObservableValue::getValue).toList()));
    }

    private void assertYear(String expected) {
        awaitEvents();
        interact(() -> assertEquals(expected, yearCell.getValue()));
    }
}
