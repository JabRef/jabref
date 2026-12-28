package org.jabref.gui.collab.entrychange;

import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.SequencedSet;

import org.jabref.gui.collab.DatabaseChange;
import org.jabref.gui.collab.DatabaseChangeResolverFactory;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.shared.DatabaseLocation;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.Field;
import org.jabref.model.undo.CompoundEdit;
import org.jabref.model.undo.UndoableChangeType;
import org.jabref.model.undo.UndoableCommentsChange;
import org.jabref.model.undo.UndoableFieldChange;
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

    /// A new citation key needs a replacement to keep the links in other entries. In a shared library, a replacement
    /// is published as a single version-checked update, whereas every field edit would be published on its own.
    private boolean replacesEntry() {
        return databaseContext.getLocation() == DatabaseLocation.SHARED
                || !oldEntry.getCitationKey().equals(newEntry.getCitationKey());
    }

    /// The entry the library holds once this change is applied: the old entry edited in place, or the new entry, which
    /// has an id of its own.
    public BibEntry getEntryAfterApplying() {
        return replacesEntry() ? newEntry : oldEntry;
    }

    // [impl->req~ux.external-library-changes.refused-changes~1]
    @Override
    protected boolean isOutdated() {
        return !isInLibraryWithContent(oldEntry, oldEntrySnapshot);
    }

    /// Apply the change in place when possible so that the table selection and editor keep the same entry.
    /// Reuse the parsed BibTeX text only after a complete edit whose result matches that text's entry. Saving can
    /// then preserve the file's formatting while still writing out any content produced by a field-level merge.
    // [impl->req~ux.external-library-changes.entry-in-place~1]
    // [impl->req~ux.external-library-changes.preserve-entry-links~1]
    @Override
    public void applyChange(CompoundEdit undoEdit) {
        if (replacesEntry()) {
            undoEdit.applyEdit(new UndoableReplaceEntry(databaseContext.getDatabase(), oldEntry, newEntry));
            return;
        }
        CompoundEdit entryEdit = new CompoundEdit(getName());
        if (!Objects.equals(oldEntry.getType(), newEntry.getType())) {
            entryEdit.applyEdit(new UndoableChangeType(oldEntry, oldEntry.getType(), newEntry.getType()));
        }
        SequencedSet<Field> fields = new LinkedHashSet<>(oldEntry.getFields());
        fields.addAll(newEntry.getFields());
        for (Field field : fields) {
            String before = oldEntry.getField(field).orElse("");
            String after = newEntry.getField(field).orElse("");
            if (!before.equals(after)) {
                entryEdit.applyEdit(new UndoableFieldChange(oldEntry, field, before, after));
            }
        }
        if (!oldEntry.getUserComments().equals(newEntry.getUserComments())) {
            entryEdit.applyEdit(new UndoableCommentsChange(databaseContext.getDatabase(), oldEntry, oldEntry.getUserComments(), newEntry.getUserComments()));
        }
        if (entryEdit.applyResult().complete() && !newEntry.hasChanged()
                && !newEntry.getParsedSerialization().isEmpty() && oldEntry.equals(newEntry)) {
            oldEntry.setParsedSerialization(newEntry.getParsedSerialization());
        }
        undoEdit.addEdit(entryEdit);
    }
}
