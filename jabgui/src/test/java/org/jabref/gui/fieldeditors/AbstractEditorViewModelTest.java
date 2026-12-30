package org.jabref.gui.fieldeditors;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.jabref.gui.autocompleter.SuggestionProvider;
import org.jabref.gui.undo.HeadlessGuiUndoManager;
import org.jabref.logic.integrity.FieldCheckers;
import org.jabref.logic.integrity.ValueChecker;
import org.jabref.logic.undo.UndoManager;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.StandardField;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/// The editor normalises CRLF for its comparison, because the text control uses `\n` throughout.
/// What it records has to be what the entry holds, or the change describes a state the library was
/// never in — and a change that does not match the library refuses to apply, which showed up as
/// typing doing nothing at all in a library loaded from a CRLF file.
@NullMarked
class AbstractEditorViewModelTest {

    @Test
    void editingAFieldHoldingCrlfReachesTheEntry() {
        BibEntry entry = new BibEntry().withField(StandardField.ABSTRACT, "line one\r\nline two");
        HeadlessGuiUndoManager journal = new HeadlessGuiUndoManager();
        AbstractEditorViewModel editor = new AbstractEditorViewModel(
                StandardField.ABSTRACT, mock(SuggestionProvider.class), mock(FieldCheckers.class), journal);
        editor.bindToEntry(entry);

        editor.textProperty().set("line one\nline two!");

        assertEquals(Optional.of("line one\nline two!"), entry.getField(StandardField.ABSTRACT));
        assertTrue(journal.canUndo(), "the edit was not recorded");

        journal.undo();
        assertEquals(Optional.of("line one\r\nline two"), entry.getField(StandardField.ABSTRACT),
                "undo did not restore the value the entry actually held");
    }

    /// The editor records one change per keystroke; the journal makes one step of the run.
    @Test
    // [utest->req~logic.undo.typing-is-one-step~2]
    void typingAWordIsOneUndoStep() {
        BibEntry entry = new BibEntry();
        HeadlessGuiUndoManager journal = new HeadlessGuiUndoManager();
        AbstractEditorViewModel editor = new AbstractEditorViewModel(
                StandardField.TITLE, mock(SuggestionProvider.class), mock(FieldCheckers.class), journal);
        editor.bindToEntry(entry);

        for (int length = 1; length <= "Relativity".length(); length++) {
            editor.textProperty().set("Relativity".substring(0, length));
        }

        assertEquals(Optional.of("Relativity"), entry.getField(StandardField.TITLE));

        journal.undo();

        assertEquals(Optional.empty(), entry.getField(StandardField.TITLE));
        assertFalse(journal.canUndo(), "the run left more than one step behind");
    }

    /// Binding to another entry ends the run: what was typed before belongs to the entry that was
    /// open then, and the journal cannot see that by itself.
    @Test
    void bindingToAnEntryEndsTheRun() {
        UndoManager journal = mock(UndoManager.class);
        AbstractEditorViewModel editor = new AbstractEditorViewModel(
                StandardField.TITLE, mock(SuggestionProvider.class), mock(FieldCheckers.class), journal);

        editor.bindToEntry(new BibEntry());

        verify(journal).endStep();
    }

    /// A lookup writes to the entry directly; unrecorded, the library would look saved and the next save would skip it.
    @Test
    void lookedUpValueIsRecorded() {
        BibEntry entry = new BibEntry();
        HeadlessGuiUndoManager journal = new HeadlessGuiUndoManager();
        AbstractEditorViewModel editor = new AbstractEditorViewModel(
                StandardField.DOI, mock(SuggestionProvider.class), mock(FieldCheckers.class), journal);
        editor.bindToEntry(entry);

        editor.setFieldRecorded(entry, "10.1000/182");

        assertEquals(Optional.of("10.1000/182"), entry.getField(StandardField.DOI));
        assertTrue(journal.hasChanged(), "the library still looks saved");

        journal.undo();

        assertEquals(Optional.empty(), entry.getField(StandardField.DOI));
    }

    @Test
    void absentFieldIsValidatedAsEmptyText() {
        List<String> checkedValues = new ArrayList<>();
        ValueChecker checker = value -> {
            checkedValues.add(value);
            return Optional.empty();
        };
        FieldCheckers fieldCheckers = mock(FieldCheckers.class);
        when(fieldCheckers.getForField(StandardField.TITLE)).thenReturn(List.of(checker));
        AbstractEditorViewModel editor = new AbstractEditorViewModel(
                StandardField.TITLE, mock(SuggestionProvider.class), fieldCheckers, new HeadlessGuiUndoManager());

        editor.bindToEntry(new BibEntry().withField(StandardField.TITLE, "Relativity"));
        editor.bindToEntry(new BibEntry());

        assertEquals("", checkedValues.getLast());
    }
}
