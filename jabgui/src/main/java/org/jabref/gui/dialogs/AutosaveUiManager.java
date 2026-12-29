package org.jabref.gui.dialogs;

import org.jabref.gui.DialogService;
import org.jabref.gui.LibraryTab;
import org.jabref.gui.StateManager;
import org.jabref.gui.exporter.SaveDatabaseAction;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.logic.journals.JournalAbbreviationRepository;
import org.jabref.model.entry.BibEntryTypesManager;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/// Saves the bib file associated with the given [LibraryTab] without user interaction.
public class AutosaveUiManager {
    private static final Logger LOGGER = LoggerFactory.getLogger(AutosaveUiManager.class);

    private final SaveDatabaseAction saveDatabaseAction;

    public AutosaveUiManager(LibraryTab libraryTab, DialogService dialogService, GuiPreferences preferences, BibEntryTypesManager entryTypesManager, StateManager stateManager, JournalAbbreviationRepository journalAbbreviationRepository) {
        this.saveDatabaseAction = new SaveDatabaseAction(libraryTab, dialogService, preferences, entryTypesManager, stateManager, journalAbbreviationRepository);
    }

    /// @return `true` if the save was deferred and should be retried on a later tick
    // [impl->req~jabgui.autosaveandbackup.direct-save-callback~1]
    public boolean save() {
        try {
            // Autosave runs while the user types, committing and pushing here would produce a stream of near identical commits
            return saveDatabaseAction.saveWithoutGitAutoCommit(SaveDatabaseAction.SaveDatabaseMode.SILENT)
                    == SaveDatabaseAction.SaveResult.DEFERRED;
        } catch (Throwable e) {
            LOGGER.error("Problem occurred while saving.", e);
            return false;
        }
    }
}
