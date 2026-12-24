package org.jabref.model.undo;

import java.util.Objects;

import org.jabref.model.FieldChange;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.Field;

import org.jspecify.annotations.Nullable;

/// A change of one field of one entry. An empty value means the field is absent, as in [FieldChange].
public record UndoableFieldChange(BibEntry entry, Field field, String before, String after) implements BibChange {

    public UndoableFieldChange(FieldChange change) {
        this(change.entry(), change.field(), change.oldValue(), change.newValue());
    }

    @Override
    public UndoableFieldChange inverted() {
        return new UndoableFieldChange(entry, field, after, before);
    }

    @Override
    // [impl->req~logic.undo.stale-change-refused~1]
    public ApplyResult apply() {
        String current = entry.getField(field).orElse("");
        if (!current.equals(before)) {
            return ApplyResult.of(this, "field %s holds '%s', not the recorded '%s'".formatted(field.getName(), current, before));
        }
        entry.setField(field, after);
        return ApplyResult.SUCCESS;
    }

    @Override
    public boolean equals(@Nullable Object object) {
        return (object instanceof UndoableFieldChange other)
                && ChangeIdentity.same(entry, other.entry)
                && field.equals(other.field)
                && before.equals(other.before)
                && after.equals(other.after);
    }

    @Override
    public int hashCode() {
        return Objects.hash(ChangeIdentity.hash(entry), field, before, after);
    }
}
