package org.jabref.gui.collab;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;

import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;

import org.jabref.gui.collab.entryadd.EntryAdd;
import org.jabref.gui.collab.entrychange.EntryChange;
import org.jabref.gui.collab.entrydelete.EntryDelete;
import org.jabref.gui.collab.groupchange.GroupChange;
import org.jabref.gui.collab.metedatachange.MetadataChange;
import org.jabref.gui.collab.preamblechange.PreambleChange;
import org.jabref.gui.collab.stringadd.BibTexStringAdd;
import org.jabref.gui.collab.stringchange.BibTexStringChange;
import org.jabref.gui.collab.stringdelete.BibTexStringDelete;
import org.jabref.gui.collab.stringrename.BibTexStringRename;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.undo.UndoManager;
import org.jabref.logic.util.OptionalObjectProperty;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.undo.CompoundEdit;
import org.jabref.model.undo.UndoableInsertEntries;
import org.jabref.model.undo.UndoableRemoveEntries;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public sealed abstract class DatabaseChange permits EntryAdd, EntryChange, EntryDelete, GroupChange, MetadataChange, PreambleChange, BibTexStringAdd, BibTexStringChange, BibTexStringDelete, BibTexStringRename {
    private static final Logger LOGGER = LoggerFactory.getLogger(DatabaseChange.class);

    protected final BibDatabaseContext databaseContext;
    protected final OptionalObjectProperty<DatabaseChangeResolver> externalChangeResolver = OptionalObjectProperty.empty();
    private final BooleanProperty accepted = new SimpleBooleanProperty();
    private final StringProperty name = new SimpleStringProperty();

    protected DatabaseChange(BibDatabaseContext databaseContext, DatabaseChangeResolverFactory databaseChangeResolverFactory) {
        this.databaseContext = databaseContext;
        setChangeName("Unnamed Change!");

        if (databaseChangeResolverFactory != null) {
            externalChangeResolver.set(databaseChangeResolverFactory.create(this));
        }
    }

    public boolean isAccepted() {
        return accepted.get();
    }

    public BooleanProperty acceptedProperty() {
        return accepted;
    }

    public void setAccepted(boolean accepted) {
        this.accepted.set(accepted);
    }

    /// Convenience method for accepting changes
    public void accept() {
        setAccepted(true);
    }

    public String getName() {
        return name.get();
    }

    protected void setChangeName(String changeName) {
        name.set(changeName);
    }

    public Optional<DatabaseChangeResolver> getExternalChangeResolver() {
        return externalChangeResolver.get();
    }

    /// Tells whether the library no longer holds what the user decided on, so that applying this change would discard
    /// something the user has not seen.
    protected boolean isOutdated() {
        return false;
    }

    /// @param reviewedContent the content of the entry the user decided on
    protected final boolean isInLibraryWithContent(BibEntry entry, BibEntry reviewedContent) {
        return databaseContext.getDatabase().getEntryById(entry.getId())
                              .filter(current -> current == entry)
                              .filter(reviewedContent::equals)
                              .isPresent();
    }

    public abstract void applyChange(CompoundEdit undoEdit);

    /// Applies the accepted changes as one undo step. A change is refused if the library no longer holds what the
    /// change was compared with; the other changes are applied nevertheless.
    ///
    /// @return `true` if all accepted changes were applied; otherwise, the caller has to tell the user
    public static boolean applyAcceptedChanges(List<DatabaseChange> changes, UndoManager undoManager) {
        return applyAcceptedChangesAndGetUnapplied(changes, undoManager).isEmpty();
    }

    /// Applies accepted changes as one undo step. Checks for outdated changes before applying any changes,
    /// since applying one change can affect what another change was compared with.
    ///
    /// @param changes     the changes with the user's review decisions
    /// @param undoManager the undo history for the library
    /// @return an immutable list of accepted changes that were outdated or reported a failure during application
    static List<DatabaseChange> applyAcceptedChangesAndGetUnapplied(List<DatabaseChange> changes, UndoManager undoManager) {
        return applyAcceptedChangesAndGetUnapplied(changes, undoManager, _ -> {
        });
    }

    static List<DatabaseChange> applyAcceptedChangesAndGetUnapplied(List<DatabaseChange> changes, UndoManager undoManager,
                                                                    Consumer<CompoundEdit> recordCompletion) {
        // Checked before anything is applied, because one change can affect the entry of another one:
        // deleting an entry removes the links to it.
        Map<Boolean, List<DatabaseChange>> acceptedChanges = changes.stream()
                                                                    .filter(DatabaseChange::isAccepted)
                                                                    .collect(Collectors.partitioningBy(DatabaseChange::isOutdated));
        List<DatabaseChange> outdatedChanges = acceptedChanges.get(true);
        outdatedChanges.forEach(change -> LOGGER.info("Did not apply outdated external change: {}", change.getName()));

        List<DatabaseChange> unappliedChanges = new ArrayList<>(outdatedChanges);
        undoManager.addEdit(Localization.lang("Merged external changes"), edit -> {
            applyInOrder(acceptedChanges.get(false), edit, unappliedChanges);
            if (unappliedChanges.isEmpty() && edit.applyResult().complete()) {
                recordCompletion.accept(edit);
            }
            edit.applyResult().failures().forEach(failure -> LOGGER.info("Could not apply an external change: {}", failure.reason()));
        });
        return List.copyOf(unappliedChanges);
    }

    /// Adjacent additions and adjacent deletions of entries are applied at once, because each modification of the entry
    /// list updates the main table and the groups, which blocks the user interface when done for thousands of entries.
    /// Only adjacent ones, because the order matters: deleting an entry also removes the links to its citation key.
    private static void applyInOrder(List<DatabaseChange> changes, CompoundEdit edit, List<DatabaseChange> unappliedChanges) {
        int start = 0;
        while (start < changes.size()) {
            DatabaseChange first = changes.get(start);
            int end = start + 1;
            while (end < changes.size() && changes.get(end).getClass() == first.getClass()) {
                end++;
            }
            List<DatabaseChange> adjacentChanges = changes.subList(start, end);
            int failuresBeforeBatch = edit.getFailureCount();
            switch (first) {
                case EntryAdd _ ->
                        edit.applyEdit(new UndoableInsertEntries(first.databaseContext.getDatabase(), entriesOf(adjacentChanges, EntryAdd.class, EntryAdd::getAddedEntry)));
                case EntryDelete _ ->
                        edit.applyEdit(new UndoableRemoveEntries(first.databaseContext.getDatabase(), entriesOf(adjacentChanges, EntryDelete.class, EntryDelete::getDeletedEntry)));
                default -> {
                    for (DatabaseChange change : adjacentChanges) {
                        int failuresBeforeChange = edit.getFailureCount();
                        change.applyChange(edit);
                        if (edit.getFailureCount() > failuresBeforeChange) {
                            unappliedChanges.add(change);
                        }
                    }
                }
            }
            if ((first instanceof EntryAdd || first instanceof EntryDelete) && edit.getFailureCount() > failuresBeforeBatch) {
                unappliedChanges.addAll(adjacentChanges);
            }
            start = end;
        }
    }

    private static <T extends DatabaseChange> List<BibEntry> entriesOf(List<DatabaseChange> changes, Class<T> type, Function<T, BibEntry> entry) {
        return changes.stream().map(type::cast).map(entry).toList();
    }
}
