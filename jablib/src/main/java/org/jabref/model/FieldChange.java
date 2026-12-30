package org.jabref.model;

import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.Field;

/// One field of one entry, modified, removed or added: what it held before and what it holds now.
///
/// Returned by everything in jablib that edits entries — cleanups, formatters, group assignment —
/// so that a caller can report or record what happened. [org.jabref.model.undo.UndoableFieldChange]
/// is the same four values as an undoable change, and is built from one of these.
///
/// Two changes are equal when they describe the same modification of equal entries — the entry is
/// compared as [BibEntry] compares. [org.jabref.model.undo.UndoableFieldChange] deliberately does
/// not: a step on the undo stack has to describe *that* entry object, so it compares the entry by
/// identity. That difference is why the two are not one type.
///
/// An absent field is recorded as the empty string. [BibEntry] does not distinguish the two: setting
/// a field to the empty string removes it (see [BibEntry#setField]). Using `null` as well would give
/// one state two representations, and undo would then refuse a change because `null` does not equal
/// the empty string.
///
/// @param entry    the entry whose field changed
/// @param field    the field that changed
/// @param oldValue what the field held before, or empty when it had no value
/// @param newValue what the field holds now, or empty when it was removed
public record FieldChange(BibEntry entry, Field field, String oldValue, String newValue) {
    @Override
    public String toString() {
        return "FieldChange [entry=" + entry.getCitationKey().orElse("") + ", field=" + field + ", oldValue="
                + oldValue + ", newValue=" + newValue + "]";
    }
}
