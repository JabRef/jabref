package org.jabref.model.undo;

import java.util.List;

import org.jabref.model.database.BibDatabase;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.event.EntriesEventSource;
import org.jabref.model.entry.field.StandardField;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@NullMarked
class UndoableReplaceEntryTest {
    private final BibEntry original = new BibEntry().withCitationKey("Key").withField(StandardField.TITLE, "Original title");
    private final BibEntry replacement = new BibEntry().withCitationKey("Key").withField(StandardField.TITLE, "New title");
    private final BibDatabase database = new BibDatabase(List.of(original));
    private final UndoableReplaceEntry change = new UndoableReplaceEntry(database, original, replacement);

    // [utest->req~shared-database.atomic-entry-replacement~1]
    @Test
    void undoDoesNotRestoreEntryDeletedByAnotherClient() {
        original.getSharedBibEntryData().setSharedId(1);
        change.apply();
        database.removeEntries(List.of(replacement), EntriesEventSource.SHARED);

        assertFalse(change.inverted().apply().complete());

        assertEquals(List.of(), database.getEntries());
    }

    @Test
    void secondReplacementOfTheSameEntryIsRefused() {
        BibEntry otherReplacement = new BibEntry().withCitationKey("Key").withField(StandardField.TITLE, "Other title");
        UndoableReplaceEntry secondChange = new UndoableReplaceEntry(database, original, otherReplacement);
        change.apply();

        assertFalse(secondChange.apply().complete());

        assertEquals(List.of(replacement), database.getEntries());
    }

    /// The modification date is written without an undo step, so it must not block undo.
    @Test
    void undoInLocalLibraryIgnoresUnrecordedFieldChanges() {
        change.apply();
        replacement.setField(StandardField.MODIFICATIONDATE, "2026-12-23");

        assertTrue(change.inverted().apply().complete());

        assertEquals(List.of(original), database.getEntries());
    }
}
