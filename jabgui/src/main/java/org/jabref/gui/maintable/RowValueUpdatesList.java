package org.jabref.gui.maintable;

import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.SequencedSet;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import javafx.application.Platform;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.collections.transformation.TransformationList;

import org.jspecify.annotations.NullMarked;

/// Passes structural changes on immediately and batches row updates after cached values have been invalidated.
///
/// The source already reports an update when an entry changes, but before the cached values of the row are recomputed.
/// A sorted list would then move the row using its old value.
/// Combining source updates and value invalidations avoids sorting twice for the same edit.
///
/// The rows by entry ID and the row positions let a batch find its affected rows without scanning the source list.
/// The library does not enforce unique entry IDs, so an ID can belong to several rows, while a position belongs to one row.
/// A structural change only marks the positions as outdated from the first affected one. The next lookup determines them
/// again, so that consecutive insertions or removals share this work.
/// A field edit leaves row positions intact.
@NullMarked
class RowValueUpdatesList extends TransformationList<BibEntryTableViewModel, BibEntryTableViewModel> {

    private static final int MAX_ROWS_REPORTED_SEPARATELY = 10;

    private final Map<String, List<BibEntryTableViewModel>> rowsById = new HashMap<>();
    private final Map<BibEntryTableViewModel, Integer> rowIndices = new IdentityHashMap<>();
    /// Rows from this position on have no reliable entry in [#rowIndices]. Equals the list size if all positions are up to date.
    private int firstOutdatedIndex;
    private final SequencedSet<BibEntryTableViewModel> changedRows = new LinkedHashSet<>();
    private final Consumer<BibEntryTableViewModel> rowValuesListener = this::onRowValuesChanged;

    RowValueUpdatesList(ObservableList<BibEntryTableViewModel> source) {
        super(source);
        source.forEach(this::addRow);
        updateRowIndices();
    }

    @Override
    protected void sourceChanged(ListChangeListener.Change<? extends BibEntryTableViewModel> change) {
        int firstIndexChanged = size();
        beginChange();
        while (change.next()) {
            if (change.wasUpdated()) {
                for (int index = change.getFrom(); index < change.getTo(); index++) {
                    onRowValuesChanged(getSource().get(index));
                }
            } else if (change.wasPermutated()) {
                firstIndexChanged = Math.min(firstIndexChanged, change.getFrom());
                int[] permutation = IntStream.range(change.getFrom(), change.getTo()).map(change::getPermutation).toArray();
                nextPermutation(change.getFrom(), change.getTo(), permutation);
            } else {
                firstIndexChanged = Math.min(firstIndexChanged, change.getFrom());
                change.getRemoved().forEach(this::removeRow);
                change.getAddedSubList().forEach(this::addRow);
                nextReplace(change.getFrom(), change.getTo(), change.getRemoved());
            }
        }
        firstOutdatedIndex = Math.min(firstOutdatedIndex, firstIndexChanged);
        endChange();
    }

    private void addRow(BibEntryTableViewModel row) {
        row.addValuesListener(rowValuesListener);
        rowsById.merge(row.getEntry().getId(), List.of(row),
                (rows, added) -> Stream.concat(rows.stream(), added.stream()).toList());
    }

    private void removeRow(BibEntryTableViewModel removedRow) {
        removedRow.removeValuesListener(rowValuesListener);
        rowIndices.remove(removedRow);
        rowsById.computeIfPresent(removedRow.getEntry().getId(), (_, rows) -> {
            List<BibEntryTableViewModel> remainingRows = rows.stream().filter(row -> row != removedRow).toList();
            return remainingRows.isEmpty() ? null : remainingRows;
        });
    }

    private void updateRowIndices() {
        int size = size();
        for (int index = firstOutdatedIndex; index < size; index++) {
            rowIndices.put(get(index), index);
        }
        firstOutdatedIndex = size;
    }

    /// Returns a snapshot of all present rows having one of the entry IDs, in source order.
    /// Callers can iterate the snapshot even if a listener inserts or removes rows during notification.
    List<BibEntryTableViewModel> getRowsByIdInSourceOrder(Set<String> entryIds) {
        return entryIds.stream()
                       .flatMap(entryId -> rowsById.getOrDefault(entryId, List.of()).stream())
                       .sorted(Comparator.comparingInt(this::indexOfCurrentRow))
                       .toList();
    }

    /// Returns the current source index of this row instance, or `-1` if it was removed or replaced.
    /// Looking up the instance keeps a queued update from being delivered to a replacement with the same entry ID.
    int indexOfCurrentRow(BibEntryTableViewModel row) {
        updateRowIndices();
        return rowIndices.getOrDefault(row, -1);
    }

    private void onRowValuesChanged(BibEntryTableViewModel row) {
        boolean reportAlreadyScheduled;
        synchronized (changedRows) {
            reportAlreadyScheduled = !changedRows.isEmpty();
            changedRows.add(row);
        }
        // Several values of a row change together, possibly outside the JavaFX thread, so report the rows once later
        if (!reportAlreadyScheduled) {
            Platform.runLater(this::reportChangedRows);
        }
    }

    private void reportChangedRows() {
        List<BibEntryTableViewModel> rows;
        synchronized (changedRows) {
            rows = List.copyOf(changedRows);
            changedRows.clear();
        }
        int[] indices = rows.stream()
                            .mapToInt(this::indexOfCurrentRow)
                            .filter(index -> index >= 0)
                            .sorted()
                            .toArray();
        beginChange();
        if (indices.length > MAX_ROWS_REPORTED_SEPARATELY) {
            // One range including the unchanged rows in between: a sorted list sorts once for every separate range,
            // which blocks the UI for seconds if thousands of scattered entries change at once, as after an
            // external change
            IntStream.rangeClosed(indices[0], indices[indices.length - 1]).forEach(this::nextUpdate);
        } else {
            Arrays.stream(indices).forEach(this::nextUpdate);
        }
        endChange();
    }

    @Override
    public int getSourceIndex(int index) {
        return index;
    }

    @Override
    public int getViewIndex(int index) {
        return index;
    }

    @Override
    public BibEntryTableViewModel get(int index) {
        return getSource().get(index);
    }

    @Override
    public int size() {
        return getSource().size();
    }
}
