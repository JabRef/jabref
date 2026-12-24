package org.jabref.model.entry.field;

import java.util.Objects;

import org.jspecify.annotations.Nullable;

public record BibField(Field field, FieldPriority priority) implements Comparable<BibField> {

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof BibField other)) {
            return false;
        }
        return field.getName().equalsIgnoreCase(other.field.getName());
    }

    @Override
    public int hashCode() {
        return Objects.hash(field.getName());
    }

    @Override
    public String toString() {
        return "BibField{" +
                "field=" + field.getName() +
                ", priority=" + priority +
                '}';
    }

    @Override
    public int compareTo(BibField o) {
        return field.getName().compareTo(o.field.getName());
    }
}
