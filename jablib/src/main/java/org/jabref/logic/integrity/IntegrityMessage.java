package org.jabref.logic.integrity;

import org.jabref.logic.formatter.Formatter;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.field.FieldTextMapper;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

@NullMarked
public record IntegrityMessage(
        String message,
        BibEntry entry,
        Field field,
        @Nullable Formatter fixer) implements Cloneable {

    public IntegrityMessage(String message, BibEntry entry, Field field) {
        this(message, entry, field, null);
    }

    @Override
    public String toString() {
        return "[" + entry().getCitationKey().orElse(entry().getAuthorTitleYear(50)) + "] in " + FieldTextMapper.getDisplayName(field) + ": " + message();
    }

    @Override
    public Object clone() {
        return new IntegrityMessage(message, entry, field, fixer);
    }
}
