package org.jabref.gui;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.jabref.gui.util.UiTaskExecutor;
import org.jabref.logic.util.BackgroundTask;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibtexString;
import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.types.EntryType;
import org.jabref.model.metadata.MetaData;

import org.jspecify.annotations.NullMarked;

/// Captures live library state on FX without constructing entries or installing database listeners and indexes.
@NullMarked
final class SavedLibrarySnapshot {
    private final Optional<Path> path;
    private final List<EntryState> entries;
    private final Optional<String> preamble;
    private final List<BibtexString> strings;
    private final MetaData metadata;

    private SavedLibrarySnapshot(BibDatabaseContext library) {
        path = library.getDatabasePath();
        entries = library.getDatabase().getEntries().stream()
                         .map(entry -> new EntryState(entry.getType(), Map.copyOf(entry.getFieldMap()), entry.getUserComments(),
                                 entry.getParsedSerialization(), entry.hasChanged()))
                         .toList();
        preamble = library.getDatabase().getPreamble();
        strings = library.getDatabase().getStringValues().stream().map(BibtexString::clone).map(BibtexString.class::cast).toList();
        metadata = MetaData.copyOf(library.getMetaData());
    }

    // [impl->req~ux.library-comparison.background~1]
    static BackgroundTask<BibDatabaseContext> createTask(BibDatabaseContext library) {
        return BackgroundTask.wrap(() -> UiTaskExecutor.callAndWaitInJavaFXThread(() -> capture(library)))
                             .then(snapshot -> BackgroundTask.wrap(snapshot::toLibrary));
    }

    static SavedLibrarySnapshot capture(BibDatabaseContext library) {
        return new SavedLibrarySnapshot(library);
    }

    /// Builds the detached library on a worker; no references to live entries are retained.
    BibDatabaseContext toLibrary() {
        BibDatabase database = new BibDatabase(entries.stream().map(EntryState::toEntry).toList());
        preamble.ifPresent(database::setPreamble);
        database.setStrings(strings);
        BibDatabaseContext library = new BibDatabaseContext(database, metadata);
        path.ifPresent(library::setDatabasePath);
        return library;
    }

    @NullMarked
    private record EntryState(EntryType type, Map<Field, String> fields, String comments, String serialization, boolean changed) {
        private BibEntry toEntry() {
            BibEntry entry = new BibEntry(type).withUserComments(comments);
            // Populate before listeners are registered so stored field values remain verbatim.
            entry.getFieldMap().putAll(fields);
            entry.setParsedSerialization(serialization);
            return entry.withChanged(changed);
        }
    }
}
