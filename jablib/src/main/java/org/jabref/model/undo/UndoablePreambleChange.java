package org.jabref.model.undo;

import java.util.Objects;

import org.jabref.model.database.BibDatabase;

import org.jspecify.annotations.NullMarked;

/// A change of the library preamble. An empty string means no preamble is set.
@NullMarked
public record UndoablePreambleChange(BibDatabase database, String before, String after) implements BibChange {

    @Override
    public UndoablePreambleChange inverted() {
        return new UndoablePreambleChange(database, after, before);
    }

    @Override
    public ApplyResult apply() {
        String current = database.getPreamble().orElse("");
        if (!current.equals(before)) {
            return ApplyResult.of(this, "the preamble holds '%s', not the recorded '%s'".formatted(current, before));
        }
        database.setPreamble(after);
        return ApplyResult.SUCCESS;
    }

    @Override
    public boolean equals(Object object) {
        return (object instanceof UndoablePreambleChange other)
                && ChangeIdentity.same(database, other.database)
                && Objects.equals(before, other.before)
                && Objects.equals(after, other.after);
    }

    @Override
    public int hashCode() {
        return Objects.hash(ChangeIdentity.hash(database), before, after);
    }
}
