package org.jabref.gui.maintable;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SequencedSet;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.IntStream;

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
/// The entry ID index lets a batch find its affected rows without scanning the source list.
/// A structural change only marks the index as outdated from the first affected position. The next lookup rebuilds it,
/// so that consecutive insertions or removals share one rebuild.
/// A field edit leaves row positions intact.
@NullMarked
class RowValueUpdatesList extends TransformationList<BibEntryTableViewModel, BibEntryTableViewModel> {

    private final Map<String, Integer> rowIndices = new HashMap<>();
    /// Rows from this position on have no reliable entry in the index. Equals the list size if the index is up to date.
    private int firstOutdatedIndex;
    private final SequencedSet<BibEntryTableViewModel> changedRows = new LinkedHashSet<>();
    private final Consumer<BibEntryTableViewModel> rowValuesListener = this::onRowValuesChanged;

    RowValueUpdatesList(ObservableList<BibEntryTableViewModel> source) {
        super(source);
        source.forEach(row -> row.addValuesListener(rowValuesListener));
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
                for (BibEntryTableViewModel row : change.getRemoved()) {
                    row.removeValuesListener(rowValuesListener);
                    rowIndices.remove(row.getEntry().getId());
                }
                change.getAddedSubList().forEach(row -> row.addValuesListener(rowValuesListener));
                nextReplace(change.getFrom(), change.getTo(), change.getRemoved());
            }
        }
        firstOutdatedIndex = Math.min(firstOutdatedIndex, firstIndexChanged);
        endChange();
    }

    private void updateRowIndices() {
        int size = size();
        for (int index = firstOutdatedIndex; index < size; index++) {
            rowIndices.put(get(index).getEntry().getId(), index);
        }
        firstOutdatedIndex = size;
    }

    /// Returns a snapshot of the requested rows that are present, in source order.
    /// Callers can iterate the snapshot even if a listener inserts or removes rows during notification.
    List<BibEntryTableViewModel> getRowsByIdInSourceOrder(Set<String> entryIds) {
        updateRowIndices();
        return entryIds.stream()
                       .map(rowIndices::get)
                       .filter(Objects::nonNull)
                       .mapToInt(Integer::intValue)
                       .sorted()
                       .mapToObj(this::get)
                       .toList();
    }

    /// Returns the current source index of this row instance, or `-1` if it was removed or replaced.
    /// Checking the instance keeps a queued update from being delivered to a replacement with the same entry ID.
    int indexOfCurrentRow(BibEntryTableViewModel row) {
        updateRowIndices();
        Integer index = rowIndices.get(row.getEntry().getId());
        return index != null && get(index) == row ? index : -1;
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
        beginChange();
        rows.stream()
            .mapToInt(this::indexOfCurrentRow)
            .filter(index -> index >= 0)
            .sorted()
            .forEachOrdered(this::nextUpdate);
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
