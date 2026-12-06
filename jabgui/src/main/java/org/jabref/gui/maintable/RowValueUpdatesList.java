package org.jabref.gui.maintable;

import java.util.HashSet;
import java.util.LinkedHashSet;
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
@NullMarked
class RowValueUpdatesList extends TransformationList<BibEntryTableViewModel, BibEntryTableViewModel> {

    private final SequencedSet<BibEntryTableViewModel> changedRows = new LinkedHashSet<>();
    private final Consumer<BibEntryTableViewModel> rowValuesListener = this::onRowValuesChanged;

    RowValueUpdatesList(ObservableList<BibEntryTableViewModel> source) {
        super(source);
        source.forEach(row -> row.addValuesListener(rowValuesListener));
    }

    @Override
    protected void sourceChanged(ListChangeListener.Change<? extends BibEntryTableViewModel> change) {
        beginChange();
        while (change.next()) {
            if (change.wasUpdated()) {
                for (int index = change.getFrom(); index < change.getTo(); index++) {
                    onRowValuesChanged(getSource().get(index));
                }
            } else if (change.wasPermutated()) {
                int[] permutation = IntStream.range(change.getFrom(), change.getTo()).map(change::getPermutation).toArray();
                nextPermutation(change.getFrom(), change.getTo(), permutation);
            } else {
                change.getRemoved().forEach(row -> row.removeValuesListener(rowValuesListener));
                change.getAddedSubList().forEach(row -> row.addValuesListener(rowValuesListener));
                nextReplace(change.getFrom(), change.getTo(), change.getRemoved());
            }
        }
        endChange();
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
        Set<BibEntryTableViewModel> rows;
        synchronized (changedRows) {
            rows = new HashSet<>(changedRows);
            changedRows.clear();
        }
        beginChange();
        int index = 0;
        for (BibEntryTableViewModel row : getSource()) {
            if (rows.contains(row)) {
                nextUpdate(index);
            }
            index++;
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
