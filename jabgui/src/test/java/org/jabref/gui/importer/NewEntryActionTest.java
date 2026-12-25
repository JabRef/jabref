package org.jabref.gui.importer;

import javafx.collections.FXCollections;

import org.jabref.gui.DialogService;
import org.jabref.gui.LibraryTab;
import org.jabref.gui.LibraryTabContainer;
import org.jabref.gui.StateManager;
import org.jabref.gui.entryeditor.EntryEditor;
import org.jabref.gui.entryeditor.EntryEditorPreferences;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.logic.util.OptionalObjectProperty;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.types.EntryType;
import org.jabref.model.entry.types.StandardEntryType;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NewEntryActionTest {
    private NewEntryAction newEntryAction;

    private final GuiPreferences preferences = mock(GuiPreferences.class);
    private final LibraryTab libraryTab = mock(LibraryTab.class);
    private final LibraryTabContainer tabContainer = mock(LibraryTabContainer.class);
    private final DialogService dialogService = mock(DialogService.class);
    private final StateManager stateManager = mock(StateManager.class);
    private final EntryEditor entryEditor = mock(EntryEditor.class);

    @BeforeEach
    void setUp() {
        when(stateManager.activeDatabaseProperty()).thenReturn(OptionalObjectProperty.empty());
        // Keeps the test off the JavaFX thread, which the focus request is queued on
        EntryEditorPreferences entryEditorPreferences = mock(EntryEditorPreferences.class);
        when(entryEditorPreferences.shouldOpenOnNewEntry()).thenReturn(false);
        when(preferences.getEntryEditorPreferences()).thenReturn(entryEditorPreferences);
        newEntryAction = new NewEntryAction(false, () -> libraryTab, dialogService, preferences, stateManager, entryEditor);
    }

    @Test
    void executeOnSuccessWithFixedType() {
        EntryType type = StandardEntryType.Article;
        newEntryAction = new NewEntryAction(type, () -> libraryTab, dialogService, preferences, stateManager, entryEditor);
        when(tabContainer.getLibraryTabs()).thenReturn(FXCollections.observableArrayList(libraryTab));

        newEntryAction.execute();
        verify(libraryTab, times(1)).insertEntry(new BibEntry(type));
    }
}
