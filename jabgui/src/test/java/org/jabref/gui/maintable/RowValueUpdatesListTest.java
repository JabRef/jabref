package org.jabref.gui.maintable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import javafx.beans.property.SimpleObjectProperty;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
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

    private void observe(ObservableList<BibEntryTableViewModel> source) {
        new RowValueUpdatesList(source).addListener((ListChangeListener<BibEntryTableViewModel>) change -> {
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
