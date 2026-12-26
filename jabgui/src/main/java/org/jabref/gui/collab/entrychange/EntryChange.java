package org.jabref.gui.collab.entrychange;

import org.jabref.gui.collab.DatabaseChange;
import org.jabref.gui.collab.DatabaseChangeResolverFactory;
import org.jabref.logic.l10n.Localization;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.undo.CompoundEdit;
import org.jabref.model.undo.UndoableReplaceEntry;

import org.jspecify.annotations.Nullable;

public final class EntryChange extends DatabaseChange {
    private final BibEntry oldEntry;
    private final BibEntry newEntry;
    private final BibEntry oldEntrySnapshot;

    public EntryChange(BibEntry oldEntry, BibEntry newEntry, BibDatabaseContext databaseContext, DatabaseChangeResolverFactory databaseChangeResolverFactory) {
        this(oldEntry, new BibEntry(oldEntry), newEntry, databaseContext, databaseChangeResolverFactory);
    }

    /// @param oldEntrySnapshot the content of the old entry the user decides on. The entry itself can change until the
    ///                         replacement is applied, for example by an edit pulled from a shared database.
    EntryChange(BibEntry oldEntry, BibEntry oldEntrySnapshot, BibEntry newEntry, BibDatabaseContext databaseContext, @Nullable DatabaseChangeResolverFactory databaseChangeResolverFactory) {
        super(databaseContext, databaseChangeResolverFactory);
        this.oldEntry = oldEntry;
        this.oldEntrySnapshot = oldEntrySnapshot;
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

    // [impl->req~ux.external-library-changes.refused-changes~1]
    @Override
    protected boolean isOutdated() {
        return !isInLibraryWithContent(oldEntry, oldEntrySnapshot);
    }

    // [impl->req~ux.external-library-changes.preserve-entry-links~1]

    /// Applies the accepted entry version while preserving citation links in other entries.
    ///
    /// A parent-only edit on disk can change the citation key while children still refer to the
    /// original key. Clearing those links during replacement would let the resolver mark the
    /// library clean with different child links on disk. The resolver applies child edits
    /// from disk as separate changes.
    @Override
    public void applyChange(CompoundEdit undoEdit) {
        undoEdit.applyEdit(new UndoableReplaceEntry(databaseContext.getDatabase(), oldEntry, newEntry));
    }
}
