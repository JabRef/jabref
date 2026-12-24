package org.jabref.gui.collab.entrydelete;

import org.jabref.gui.collab.DatabaseChange;
import org.jabref.gui.collab.DatabaseChangeResolverFactory;
import org.jabref.logic.l10n.Localization;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.undo.CompoundEdit;
import org.jabref.model.undo.UndoableRemoveEntries;

public final class EntryDelete extends DatabaseChange {
    private final BibEntry deletedEntry;
    private final BibEntry deletedEntrySnapshot;

    public EntryDelete(BibEntry deletedEntry, BibDatabaseContext databaseContext, DatabaseChangeResolverFactory databaseChangeResolverFactory) {
        super(databaseContext, databaseChangeResolverFactory);
        this.deletedEntry = deletedEntry;
        this.deletedEntrySnapshot = new BibEntry(deletedEntry);
        setChangeName(deletedEntry.getCitationKey()
                                  .map(key -> Localization.lang("Deleted entry '%0'", key))
                                  .orElse(Localization.lang("Deleted entry")));
    }

    // [impl->req~ux.external-library-changes.refused-changes~1]
    @Override
    protected boolean isOutdated() {
        return !isInLibraryWithContent(deletedEntry, deletedEntrySnapshot);
    }

    @Override
    public void applyChange(CompoundEdit undoEdit) {
        undoEdit.applyEdit(new UndoableRemoveEntries(databaseContext.getDatabase(), deletedEntry));
    }

    public BibEntry getDeletedEntry() {
        return deletedEntry;
    }
}
