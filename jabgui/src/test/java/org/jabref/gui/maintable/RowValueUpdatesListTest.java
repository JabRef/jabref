package org.jabref.gui.maintable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import javafx.beans.property.SimpleObjectProperty;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.collections.ModifiableObservableListBase;
import javafx.collections.ObservableList;
import javafx.collections.ObservableListBase;
import javafx.collections.transformation.SortedList;

import org.jabref.gui.testutils.JavaFxExtension;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.FieldFactory;
import org.jabref.model.entry.field.StandardField;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

@NullMarked
@ExtendWith(JavaFxExtension.class)
class RowValueUpdatesListTest {
    private final BibDatabaseContext context = new BibDatabaseContext();
    private final SimpleObjectProperty<MainTableFieldValueFormatter> formatter = new SimpleObjectProperty<>(new MainTableFieldValueFormatter(NameDisplayPreferences.getDefault(), context));
    private final List<List<Integer>> batches = new ArrayList<>();

    private BibEntryTableViewModel row(String title) {
        return new BibEntryTableViewModel(new BibEntry().withField(StandardField.TITLE, title), context, formatter);
    }

    private RowValueUpdatesList observe(ObservableList<BibEntryTableViewModel> source) {
        var updates = new RowValueUpdatesList(source);
        updates.addListener((ListChangeListener<BibEntryTableViewModel>) change -> {
            List<Integer> indices = new ArrayList<>();
            while (change.next()) {
                if (change.wasUpdated()) {
                    IntStream.range(change.getFrom(), change.getTo()).forEach(indices::add);
                }
            }
            if (!indices.isEmpty()) {
                batches.add(indices);
            }
        });
        return updates;
    }

    @Test
    void sourceUpdateAndCachedValueInvalidationProduceOneBatch() {
        JavaFxExtension.invokeAndWait(() -> {
            var row = row("Before");
            ObservableList<BibEntryTableViewModel> source = FXCollections.observableArrayList(value -> value.getEntry().getObservables());
            source.add(row);
            row.getFields(FieldFactory.parseOrFields("title")).getValue();
            observe(source);

            row.getEntry().setField(StandardField.TITLE, "After");
            row.getEntry().setField(StandardField.GROUPS, "Group");
        });
        JavaFxExtension.awaitEvents();
        assertEquals(List.of(List.of(0)), batches);
    }

    @Test
    void concurrentInvalidationsAreDeliveredInSourceOrder() throws Exception {
        try (var executor = Executors.newFixedThreadPool(4)) {
            JavaFxExtension.invokeAndWait(() -> {
                ObservableList<BibEntryTableViewModel> source = FXCollections.observableArrayList();
                IntStream.range(0, 100).forEach(index -> source.add(row("Title " + index)));
                source.forEach(row -> row.getFields(FieldFactory.parseOrFields("title")).getValue());
                observe(source);
                var tasks = source.reversed().stream()
                                  .map(row -> executor.submit(() -> row.getEntry().setField(StandardField.TITLE, "Changed")))
                                  .toList();
                tasks.forEach(task -> assertDoesNotThrow(() -> task.get(10, TimeUnit.SECONDS)));
            });
        }
        JavaFxExtension.awaitEvents();
        assertEquals(List.of(IntStream.range(0, 100).boxed().toList()), batches);
    }

    @Test
    void structuralChangesReachSortedConsumersImmediately() {
        JavaFxExtension.invokeAndWait(() -> {
            var first = row("A");
            var second = row("B");
            var third = row("C");
            ObservableList<BibEntryTableViewModel> source = FXCollections.observableArrayList(first, second);
            var updates = new RowValueUpdatesList(source);
            var sorted = new SortedList<>(updates, Comparator.comparing(value -> value.getEntry().getField(StandardField.TITLE).orElseThrow()));
            FXCollections.reverse(source);
            assertEquals(List.of(first, second), List.copyOf(sorted));
            source.set(0, third);
            assertEquals(List.of(first, third), List.copyOf(sorted));
            source.remove(first);
            assertEquals(List.of(third), List.copyOf(sorted));
            source.add(second);
            assertEquals(List.of(second, third), List.copyOf(sorted));
        });
    }

    @Test
    void queuedUpdatesUseCurrentIndicesAfterInsertionAndPermutation() {
        JavaFxExtension.invokeAndWait(() -> {
            var first = row("A");
            var second = row("B");
            var inserted = row("C");
            ObservableList<BibEntryTableViewModel> source = FXCollections.observableArrayList(first, second);
            first.getFields(FieldFactory.parseOrFields("title")).getValue();
            observe(source);

            first.getEntry().setField(StandardField.TITLE, "Updated");
            source.addFirst(inserted);
            FXCollections.sort(source, Comparator.comparing(value -> value.getEntry().getField(StandardField.TITLE).orElseThrow()));
        });
        JavaFxExtension.awaitEvents();
        assertEquals(List.of(List.of(2)), batches);
    }

    /// A sorted list sorts once per reported range, so many scattered rows must not arrive as a range each.
    @Test
    void scatteredUpdatesAreReportedAsOneRange() {
        List<Integer> rangesPerBatch = new ArrayList<>();
        JavaFxExtension.invokeAndWait(() -> {
            ObservableList<BibEntryTableViewModel> source = FXCollections.observableArrayList();
            IntStream.range(0, 100).forEach(index -> source.add(row("Title " + index)));
            source.forEach(row -> row.getFields(FieldFactory.parseOrFields("title")).getValue());
            var updates = observe(source);
            updates.addListener((ListChangeListener<BibEntryTableViewModel>) change -> {
                int ranges = 0;
                while (change.next()) {
                    ranges++;
                }
                rangesPerBatch.add(ranges);
            });

            IntStream.iterate(2, index -> index <= 92, index -> index + 3).forEach(index -> source.get(index).getEntry().setField(StandardField.TITLE, "Changed"));
        });
        JavaFxExtension.awaitEvents();
        assertEquals(List.of(1), rangesPerBatch);
        assertEquals(List.of(IntStream.rangeClosed(2, 92).boxed().toList()), batches);
    }

    @Test
    void sparseUpdateDoesNotReadTheSource() {
        List<Integer> reads = new ArrayList<>();
        JavaFxExtension.invokeAndWait(() -> {
            List<BibEntryTableViewModel> rows = IntStream.range(0, 100)
                                                         .mapToObj(index -> row("Title " + index))
                                                         .toList();
            var source = new ObservableListBase<BibEntryTableViewModel>() {
                @Override
                public BibEntryTableViewModel get(int index) {
                    reads.add(index);
                    return rows.get(index);
                }

                @Override
                public int size() {
                    return rows.size();
                }
            };
            var affected = rows.get(70);
            affected.getFields(FieldFactory.parseOrFields("title")).getValue();
            var updates = observe(source);
            reads.clear();

            assertEquals(List.of(affected), updates.getRowsByIdInSourceOrder(Set.of(affected.getEntry().getId())));
            assertEquals(List.of(), reads);

            affected.getEntry().setField(StandardField.TITLE, "Updated");
        });
        JavaFxExtension.awaitEvents();
        assertEquals(List.of(List.of(70)), batches);
        assertEquals(List.of(), reads);
    }

    @Test
    void rowsSharingAnEntryIdAreTrackedSeparately() {
        JavaFxExtension.invokeAndWait(() -> {
            var first = row("First");
            var second = row("Second");
            String entryId = first.getEntry().getId();
            second.getEntry().setId(entryId);
            var removed = row("Removed");
            removed.getEntry().setId(entryId);
            ObservableList<BibEntryTableViewModel> source = FXCollections.observableArrayList(removed, first, row("Other"));
            first.getFields(FieldFactory.parseOrFields("title")).getValue();
            second.getFields(FieldFactory.parseOrFields("title")).getValue();
            var updates = observe(source);

            source.add(second);
            source.remove(removed);

            assertEquals(List.of(first, second), updates.getRowsByIdInSourceOrder(Set.of(entryId)));
            assertEquals(List.of(-1, 0, 2), Stream.of(removed, first, second).map(updates::indexOfCurrentRow).toList());

            first.getEntry().setField(StandardField.TITLE, "First updated");
            second.getEntry().setField(StandardField.TITLE, "Second updated");
        });
        JavaFxExtension.awaitEvents();
        assertEquals(List.of(List.of(0, 2)), batches);
    }

    @Test
    void consecutiveRemovalsDoNotReadTheRemainingRows() {
        JavaFxExtension.invokeAndWait(() -> {
            List<Integer> reads = new ArrayList<>();
            List<BibEntryTableViewModel> rows = new ArrayList<>(IntStream.range(0, 100)
                                                                         .mapToObj(index -> row("Title " + index))
                                                                         .toList());
            var source = new ModifiableObservableListBase<BibEntryTableViewModel>() {
                @Override
                public BibEntryTableViewModel get(int index) {
                    reads.add(index);
                    return rows.get(index);
                }

                @Override
                public int size() {
                    return rows.size();
                }

                @Override
                protected void doAdd(int index, BibEntryTableViewModel row) {
                    rows.add(index, row);
                }

                @Override
                protected BibEntryTableViewModel doSet(int index, BibEntryTableViewModel row) {
                    return rows.set(index, row);
                }

                @Override
                protected BibEntryTableViewModel doRemove(int index) {
                    return rows.remove(index);
                }
            };
            var removed = rows.getFirst();
            var remaining = rows.get(70);
            var updates = observe(source);
            reads.clear();

            source.removeFirst();
            source.removeFirst();
            source.removeFirst();

            assertEquals(List.of(), reads);
            assertEquals(67, updates.indexOfCurrentRow(remaining));
            assertEquals(-1, updates.indexOfCurrentRow(removed));
        });
    }

    @Test
    void removedRowsAreIgnoredAndReplacementsAreObserved() {
        JavaFxExtension.invokeAndWait(() -> {
            var removed = row("Removed");
            var replacement = row("Replacement");
            ObservableList<BibEntryTableViewModel> source = FXCollections.observableArrayList(removed);
            removed.getFields(FieldFactory.parseOrFields("title")).getValue();
            replacement.getFields(FieldFactory.parseOrFields("title")).getValue();
            observe(source);
            removed.getEntry().setField(StandardField.TITLE, "Pending");
            source.set(0, replacement);
            removed.getEntry().setField(StandardField.TITLE, "Detached");
            replacement.getEntry().setField(StandardField.TITLE, "Updated replacement");
        });
        JavaFxExtension.awaitEvents();
        assertEquals(List.of(List.of(0)), batches);
    }
}
