package org.jabref.model.undo;

import java.util.List;
import java.util.Objects;

import org.jabref.model.database.BibDatabase;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.event.EntriesEventSource;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/// Replacement of one entry by another version of the same entry.
///
/// Both versions share their [org.jabref.model.entry.SharedBibEntryData], so that a shared
/// database sees an update of one entry instead of a removal and an unrelated insertion.
///
/// The snapshots hold the content both versions had when the change was recorded. In a shared
/// library, a pulled change of another client can move the displaced entry on without a step on the
/// undo stack. The entry then also carries the newer shared version, so the version check of the
/// shared database would not notice that undoing the replacement discards the other client's edit.
@NullMarked
public record UndoableReplaceEntry(
        BibDatabase database,
        BibEntry before,
        BibEntry after,
        BibEntry beforeSnapshot,
        BibEntry afterSnapshot) implements BibChange {

    public UndoableReplaceEntry(BibDatabase database, BibEntry before, BibEntry after) {
        this(database, before, after, new BibEntry(before), new BibEntry(after));
    }

    @Override
    public UndoableReplaceEntry inverted() {
        return new UndoableReplaceEntry(database, after, before, afterSnapshot, beforeSnapshot);
    }

    // [impl->req~shared-database.atomic-entry-replacement~1]
    @Override
    public ApplyResult apply() {
        // Otherwise, an entry deleted meanwhile, for example by another client, would come back
        if (database.getEntryById(before.getId()).filter(entry -> entry == before).isEmpty()) {
            return ApplyResult.of(this, "the entry to replace is no longer in the library");
        }
        boolean isShared = before.getSharedBibEntryData().getSharedIdAsInt() != -1;
        if (isShared && !before.equals(beforeSnapshot)) {
            return ApplyResult.of(this, "the shared entry was changed since the replacement was recorded");
        }
        after.shareSharedBibEntryDataWith(before);
        database.removeEntries(List.of(before), EntriesEventSource.ENTRY_REPLACEMENT);
        database.insertEntries(List.of(after), EntriesEventSource.ENTRY_REPLACEMENT);
        return ApplyResult.SUCCESS;
    }

    @Override
    public boolean equals(@Nullable Object object) {
        return (object instanceof UndoableReplaceEntry other)
                && ChangeIdentity.same(database, other.database)
                && ChangeIdentity.same(before, other.before)
                && ChangeIdentity.same(after, other.after);
    }

    @Override
    public int hashCode() {
        return Objects.hash(ChangeIdentity.hash(database), ChangeIdentity.hash(before), ChangeIdentity.hash(after));
    }
}
