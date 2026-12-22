package org.jabref.gui.groups;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

import javafx.beans.property.ReadOnlyLongProperty;
import javafx.beans.property.ReadOnlyLongWrapper;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;

import org.jabref.gui.util.UiTaskExecutor;
import org.jabref.model.entry.BibEntry;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/// Coalesces entry edits so all group bindings can reuse one selection overlap check.
@NullMarked
final class SelectedEntryUpdates implements ListChangeListener<BibEntry> {
    private final ObservableList<BibEntry> selectedEntries;
    private final ReadOnlyLongWrapper revision = new ReadOnlyLongWrapper();
    private final Object pendingEntriesLock = new Object();
    private @Nullable Set<BibEntry> pendingEntries;

    SelectedEntryUpdates(ObservableList<BibEntry> selectedEntries) {
        this.selectedEntries = selectedEntries;
    }

    ReadOnlyLongProperty revisionProperty() {
        return revision.getReadOnlyProperty();
    }

    @Override
    public void onChanged(Change<? extends BibEntry> change) {
        while (change.next()) {
            if (change.wasUpdated()) {
                scheduleRefresh(change.getList().subList(change.getFrom(), change.getTo()));
            }
        }
    }

    void scheduleRefresh(List<? extends BibEntry> changedEntries) {
        if (changedEntries.isEmpty()) {
            return;
        }
        synchronized (pendingEntriesLock) {
            if (pendingEntries != null) {
                pendingEntries.addAll(changedEntries);
                return;
            }
            // Entry fields can change both equality and hash codes during a bulk edit.
            Set<BibEntry> entries = Collections.newSetFromMap(new IdentityHashMap<>());
            entries.addAll(changedEntries);
            pendingEntries = entries;
        }
        UiTaskExecutor.runInJavaFXThread(this::refresh);
    }

    private void refresh() {
        Set<BibEntry> changedEntries;
        synchronized (pendingEntriesLock) {
            if (pendingEntries == null) {
                return;
            }
            changedEntries = pendingEntries;
            pendingEntries = null;
        }
        if (selectedEntries.stream().anyMatch(changedEntries::contains)) {
            revision.set(revision.get() + 1);
        }
    }
}
