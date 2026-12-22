package org.jabref.gui.entryeditor;

import java.util.List;
import java.util.Optional;

import org.jabref.gui.DialogService;
import org.jabref.gui.JabRefGuiStateManager;
import org.jabref.gui.LibraryTab;
import org.jabref.gui.StateManager;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.logic.journals.JournalAbbreviationRepository;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.types.StandardEntryType;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@NullMarked
class EntryEditorViewModelTest {

    // [utest->req~entry-editor.keep-showing~1]
    @Test
    void keepsExistingEditedEntryWhenSelectionBecomesEmpty() {
        BibEntry entry = new BibEntry(StandardEntryType.Article);
        BibDatabase database = new BibDatabase(List.of(entry));
        StateManager stateManager = new JabRefGuiStateManager();
        stateManager.setActiveDatabase(new BibDatabaseContext(database));
        EntryEditorViewModel viewModel = createViewModel(stateManager);

        stateManager.setSelectedEntries(List.of(entry));
        stateManager.setSelectedEntries(List.of());

        assertEquals(entry, viewModel.getCurrentlyEditedEntry());
    }

    // [utest->req~entry-editor.keep-showing~1]
    @Test
    void clearsDeletedEditedEntryWhenSelectionBecomesEmpty() {
        BibEntry entry = new BibEntry(StandardEntryType.Article);
        BibDatabase database = new BibDatabase(List.of(entry));
        StateManager stateManager = new JabRefGuiStateManager();
        stateManager.setActiveDatabase(new BibDatabaseContext(database));
        EntryEditorViewModel viewModel = createViewModel(stateManager);

        stateManager.setSelectedEntries(List.of(entry));
        database.removeEntry(entry);
        stateManager.setSelectedEntries(List.of());

        assertEquals(Optional.empty(), Optional.ofNullable(viewModel.getCurrentlyEditedEntry()));
    }

    private EntryEditorViewModel createViewModel(StateManager stateManager) {
        GuiPreferences preferences = mock(GuiPreferences.class);
        when(preferences.getEntryEditorPreferences()).thenReturn(EntryEditorPreferences.getDefault());

        return new EntryEditorViewModel(
                stateManager,
                preferences,
                mock(TaskExecutor.class),
                mock(DialogService.class),
                mock(JournalAbbreviationRepository.class),
                () -> mock(LibraryTab.class),
                mock(EntryEditorTabFactory.class),
                mock(NativeDesktop.class));
    }
}
