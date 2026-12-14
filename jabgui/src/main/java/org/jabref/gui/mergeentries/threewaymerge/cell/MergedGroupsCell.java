package org.jabref.gui.mergeentries.threewaymerge.cell;

import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;

import org.jabref.gui.LibraryTab;
import org.jabref.gui.StateManager;
import org.jabref.gui.autocompleter.SuggestionProvider;
import org.jabref.gui.autocompleter.SuggestionProviders;
import org.jabref.gui.fieldeditors.FieldEditors;
import org.jabref.gui.fieldeditors.GroupsEditor;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.logic.integrity.FieldCheckers;
import org.jabref.logic.journals.JournalAbbreviationRepository;
import org.jabref.logic.undo.JabRefUndoManager;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.field.StandardField;

import com.airhacks.afterburner.injection.Injector;
import org.jspecify.annotations.NullMarked;

@NullMarked
public class MergedGroupsCell extends ThreeWayMergeCell {
    public MergedGroupsCell(String text, int rowIndex, GuiPreferences preferences, StateManager stateManager) {
        super(text, rowIndex);
        getStyleClass().add(MergedFieldCell.DEFAULT_STYLE_CLASS);
        GroupsEditor groupsEditor = createGroupsEditor(preferences, stateManager);
        groupsEditor.disableTagSorting();
        groupsEditor.getViewModel().textProperty().bindBidirectional(textProperty());
        HBox.setHgrow(groupsEditor, Priority.ALWAYS);
        getChildren().add(groupsEditor);
    }

    /// The editor gets its own undo manager because it is never bound to an entry and thus records no edits.
    /// The merge itself is recorded in the library's undo history as a single edit when the user confirms the dialog.
    private static GroupsEditor createGroupsEditor(GuiPreferences preferences, StateManager stateManager) {
        BibDatabaseContext databaseContext = stateManager.getActiveDatabase().orElseGet(BibDatabaseContext::new);
        SuggestionProviders suggestionProviders = stateManager.activeTabProperty().get()
                                                              .map(LibraryTab::getSuggestionProviders)
                                                              .orElseGet(SuggestionProviders::new);
        SuggestionProvider<?> suggestionProvider = FieldEditors.getSuggestionProvider(StandardField.GROUPS, suggestionProviders, databaseContext.getMetaData());
        FieldCheckers fieldCheckers = FieldEditors.createFieldCheckers(
                databaseContext,
                Injector.instantiateModelOrService(JournalAbbreviationRepository.class),
                preferences);

        return new GroupsEditor(
                StandardField.GROUPS,
                suggestionProvider,
                fieldCheckers,
                preferences.getBibEntryPreferences(),
                databaseContext,
                new JabRefUndoManager(),
                stateManager.getLocalDragboard());
    }
}
