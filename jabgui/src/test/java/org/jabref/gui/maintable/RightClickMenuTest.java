package org.jabref.gui.maintable;

import java.util.List;

import javafx.collections.FXCollections;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;

import org.jabref.gui.DialogService;
import org.jabref.gui.LibraryTab;
import org.jabref.gui.StateManager;
import org.jabref.gui.actions.ActionFactory;
import org.jabref.gui.externalfiles.ImportHandler;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.testutils.JavaFxExtension;
import org.jabref.logic.l10n.Localization;
import org.jabref.model.database.BibDatabaseContext;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Answers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@NullMarked
@ExtendWith(JavaFxExtension.class)
class RightClickMenuTest {

    @Test
    void copyToShowsOnlyReadyDestinations() {
        LibraryTab source = mock(LibraryTab.class);
        when(source.getBibDatabaseContext()).thenReturn(new BibDatabaseContext());
        LibraryTab connecting = mock(LibraryTab.class);
        when(connecting.isLoading()).thenReturn(true);
        LibraryTab ready = mock(LibraryTab.class);
        when(ready.getBibDatabaseContext()).thenReturn(new BibDatabaseContext());
        StateManager stateManager = mock(StateManager.class);
        when(stateManager.getSelectedEntries()).thenReturn(FXCollections.observableArrayList());
        ActionFactory actionFactory = new ActionFactory();
        DialogService dialogService = mock(DialogService.class);
        GuiPreferences preferences = mock(GuiPreferences.class, Answers.RETURNS_DEEP_STUBS);
        ImportHandler importHandler = mock(ImportHandler.class);

        Menu whileConnecting = RightClickMenu.createCopyToMenu(actionFactory, dialogService,
                stateManager, preferences, source, List.of(source, connecting), importHandler);
        Menu withReadyLibrary = RightClickMenu.createCopyToMenu(actionFactory, dialogService,
                stateManager, preferences, source, List.of(source, connecting, ready), importHandler);

        assertTrue(whileConnecting.isDisable());
        assertEquals(List.of(Localization.lang("untitled")), withReadyLibrary.getItems().stream().map(MenuItem::getText).toList());
    }
}
