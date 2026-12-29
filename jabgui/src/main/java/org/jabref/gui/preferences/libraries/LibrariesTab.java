package org.jabref.gui.preferences.libraries;

import org.jabref.gui.DialogService;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.preferences.AbstractPreferenceTabView;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.logic.help.HelpFile;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.model.database.BibDatabaseMode;

import org.jspecify.annotations.NullMarked;

@NullMarked
public class LibrariesTab extends AbstractPreferenceTabView<LibrariesTabViewModel> {

    public LibrariesTab(GuiPreferences preferences,
                        DialogService dialogService,
                        TaskExecutor taskExecutor,
                        NativeDesktop nativeDesktop) {
        super(preferences, dialogService, taskExecutor, nativeDesktop);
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
                        .checkbox(Localization.lang("Automatically merge external changes (libraries can override this)"), viewModel.synchronizeLocalLibrariesProperty())
                        .checkbox(Localization.lang("Merge conflicted copies left by sync clients (libraries can override this)"), viewModel.mergeConflictedCopiesProperty())
                        .checkWithField(Localization.lang("Create backup"), viewModel.createBackupProperty(),
                                viewModel.backupDirectoryProperty(),
                                directory -> directory
                                        .grow()
                                        .browse(() -> viewModel.backupFileDirBrowse(this.getContent().getScene().getWindow()))))

                .build());
    }
}
