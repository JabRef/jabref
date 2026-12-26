package org.jabref.gui.preferences.libraries;

import org.jabref.gui.preferences.AbstractPreferenceTabView;
import org.jabref.gui.preferences.PreferencesTabServices;
import org.jabref.logic.help.HelpFile;
import org.jabref.logic.l10n.Localization;
import org.jabref.model.database.BibDatabaseMode;

import org.jspecify.annotations.NullMarked;

@NullMarked
public class LibrariesTab extends AbstractPreferenceTabView<LibrariesTabViewModel> {

    public LibrariesTab(PreferencesTabServices services) {
        super(services);
        this.viewModel = new LibrariesTabViewModel(dialogService, preferences.getLibraryPreferences(), preferences.getFilePreferences());
        buildView();
    }

    @Override
    public String getTabName() {
        return Localization.lang("Libraries");
    }

    private void buildView() {
        setContent(form()

                .section(Localization.lang("Libraries"), libraries -> libraries
                        .combo(Localization.lang("Default library mode"),
                                viewModel.biblatexModeListProperty(), viewModel.selectedBiblatexModeProperty(), BibDatabaseMode::getFormattedName))

                .section(Localization.lang("Saving"), saving -> saving
                        .checkbox(Localization.lang("Always reformat library on save and export"), viewModel.alwaysReformatBibProperty())
                        .checkbox(Localization.lang("Autosave local libraries"), viewModel.autosaveLocalLibrariesProperty(),
                                autosave -> autosave.help(HelpFile.AUTOSAVE))
                        .checkWithField(Localization.lang("Create backup"), viewModel.createBackupProperty(),
                                viewModel.backupDirectoryProperty(),
                                directory -> directory
                                        .grow()
                                        .browse(() -> viewModel.backupFileDirBrowse(this.getContent().getScene().getWindow()))))

                .build());
    }
}
