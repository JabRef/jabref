package org.jabref.gui.collab.entrychange;

import java.util.List;

import org.jabref.gui.collab.DatabaseChange;
import org.jabref.gui.collab.DatabaseChangeResolverFactory;
import org.jabref.logic.l10n.Localization;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.event.EntriesEventSource;
import org.jabref.model.undo.CompoundEdit;
import org.jabref.model.undo.UndoableInsertEntries;
import org.jabref.model.undo.UndoableRemoveEntries;

public final class EntryChange extends DatabaseChange {
    private final BibEntry oldEntry;
    private final BibEntry newEntry;

    public EntryChange(BibEntry oldEntry, BibEntry newEntry, BibDatabaseContext databaseContext, DatabaseChangeResolverFactory databaseChangeResolverFactory) {
        super(databaseContext, databaseChangeResolverFactory);
        this.oldEntry = oldEntry;
        this.newEntry = newEntry;
        setChangeName(oldEntry.getCitationKey().map(key -> Localization.lang("Modified entry '%0'", key))
                              .orElse(Localization.lang("Modified entry")));
    }

    public EntryChange(BibEntry oldEntry, BibEntry newEntry, BibDatabaseContext databaseContext) {
        this(oldEntry, newEntry, databaseContext, null);
    }

    public BibEntry getOldEntry() {
        return oldEntry;
    }

    public BibEntry getNewEntry() {
        return newEntry;
    }

    // [impl->req~ux.external-library-changes.preserve-entry-links~1]
    @Override
    public void applyChange(CompoundEdit undoEdit) {
        if (oldEntry.getCitationKey().isPresent() && oldEntry.getCitationKey().equals(newEntry.getCitationKey())) {
            undoEdit.applyEdit(new UndoableRemoveEntries(databaseContext.getDatabase(), List.of(oldEntry), EntriesEventSource.ENTRY_REPLACEMENT));
            undoEdit.applyEdit(new UndoableInsertEntries(databaseContext.getDatabase(), List.of(newEntry), EntriesEventSource.ENTRY_REPLACEMENT));
            return;
        }
        undoEdit.applyEdit(new UndoableRemoveEntries(databaseContext.getDatabase(), oldEntry));
        undoEdit.applyEdit(new UndoableInsertEntries(databaseContext.getDatabase(), newEntry));
    }
}
