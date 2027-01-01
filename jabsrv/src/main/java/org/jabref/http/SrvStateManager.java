package org.jabref.http;

import java.util.List;
import java.util.Optional;

import javafx.beans.binding.ObjectBinding;
import javafx.collections.ObservableList;

import org.jabref.logic.command.CommandSelectionTab;
import org.jabref.logic.search.SearchContext;
import org.jabref.logic.undo.UndoManager;
import org.jabref.logic.util.OptionalObjectProperty;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;

public interface SrvStateManager {

    ObservableList<BibEntry> getSelectedEntries();

    Optional<BibDatabaseContext> getActiveDatabase();

    OptionalObjectProperty<BibDatabaseContext> activeDatabaseProperty();

    ObservableList<BibDatabaseContext> getOpenDatabases();

    ObjectBinding<Optional<CommandSelectionTab>> getActiveSelectionTabProperty();

    List<String> getAllDatabasePaths();

    /// Looks up the existing journal so a change can mark the library as modified.
    /// Returns empty when the context has no registered journal.
    Optional<UndoManager> findUndoManager(BibDatabaseContext context);

    /// Returns the [SearchContext] for the given database. Implementations must
    /// register a context before the database is exposed via [#getOpenDatabases()];
    /// callers therefore never need to deal with `null` or `Optional`.
    SearchContext getSearchContext(BibDatabaseContext database);
}
