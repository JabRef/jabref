package org.jabref.logic.bibtex;

import java.util.Optional;

import org.jabref.model.database.BibDatabase;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.database.BibDatabaseMode;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryType;
import org.jabref.model.entry.BibEntryTypesManager;

import org.jspecify.annotations.NonNull;

/// Wrapper around a [BibEntry] offering methods for [BibDatabaseMode]-dependent results
public class TypedBibEntry {

    private final BibEntry entry;
    private final BibDatabase database;
    private final BibDatabaseMode mode;

    public TypedBibEntry(@NonNull BibEntry entry, BibDatabaseMode mode) {
        this.entry = entry;
        this.database = new BibDatabase();
        this.mode = mode;
    }

    public TypedBibEntry(@NonNull BibEntry entry, @NonNull BibDatabaseContext databaseContext) {
        this.entry = entry;
        this.database = databaseContext.getDatabase();
        this.mode = databaseContext.getMode();
    }

    /// Checks the fields of the entry whether all required fields are set.
    /// In other words: It is checked whether this entry contains all fields it needs to be complete.
    ///
    /// @return true if all required fields are set, false otherwise
    public boolean hasAllRequiredFields(BibEntryTypesManager entryTypesManager) {
        Optional<BibEntryType> type = entryTypesManager.enrich(entry.getType(), this.mode);
        if (type.isPresent()) {
            return entry.allFieldsPresent(type.get().getRequiredFields(), database);
        } else {
            return true;
        }
    }

    /// Gets the display name for the type of the entry.
    public String getTypeForDisplay() {
        return entry.getType().getDisplayName();
    }
}
