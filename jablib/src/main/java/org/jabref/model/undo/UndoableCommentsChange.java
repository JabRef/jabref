package org.jabref.model.undo;

import java.util.Objects;

import org.jabref.model.database.BibDatabase;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.event.EntryChangedEvent;

import org.jspecify.annotations.NullMarked;

/// A change of the comments written before an entry in the library file.
///
/// @param database told about the change, because the comments are not a field and the entry itself does not report them
@NullMarked
public record UndoableCommentsChange(BibDatabase database, BibEntry entry, String before, String after) implements BibChange {
    @Override
    public UndoableCommentsChange inverted() {
        return new UndoableCommentsChange(database, entry, after, before);
    }

    @Override
    public ApplyResult apply() {
        if (!entry.getUserComments().equals(before)) {
            return ApplyResult.of(this, "entry comments are not the recorded ones");
        }
        entry.setCommentsBeforeEntry(after);
        // The setter is the parser's and leaves the flag alone; here the comment differs from what was parsed
        entry.setChanged(true);
        database.postEvent(new EntryChangedEvent(entry));
        return ApplyResult.SUCCESS;
    }

    @Override
    public boolean equals(Object object) {
        return (object instanceof UndoableCommentsChange other)
                && ChangeIdentity.same(database, other.database)
                && ChangeIdentity.same(entry, other.entry)
                && before.equals(other.before)
                && after.equals(other.after);
    }

    @Override
    public int hashCode() {
        return Objects.hash(ChangeIdentity.hash(database), ChangeIdentity.hash(entry), before, after);
    }
}
