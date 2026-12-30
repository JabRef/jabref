package org.jabref.gui.preferences.linkedfiles;

import javafx.beans.property.SimpleBooleanProperty;

import org.jabref.gui.DialogService;
import org.jabref.gui.actions.StandardActions;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.preferences.AbstractPreferenceTabView;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.walkthrough.declarative.WalkthroughNodeIds;
import org.jabref.logic.help.HelpFile;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.TaskExecutor;

public class LinkedFilesTab extends AbstractPreferenceTabView<LinkedFilesTabViewModel> {

    public LinkedFilesTab(GuiPreferences preferences,
                          DialogService dialogService,
                          TaskExecutor taskExecutor,
                          NativeDesktop nativeDesktop) {
        super(preferences, dialogService, taskExecutor, nativeDesktop);
        this.viewModel = new LinkedFilesTabViewModel(
                dialogService,
                preferences.getFilePreferences(),
                preferences.getAutoLinkPreferences());
        buildView();
    }

    @Override
    public String getTabName() {
        return Localization.lang("Linked files");
    }

    private void buildView() {
        setContent(form()

                .section(Localization.lang("File directory"), fileDirectory -> fileDirectory
                        .radioGroup(directory -> directory
                                .radio(Localization.lang("Main file directory"), viewModel.useMainFileDirectoryProperty(),
                                        mainDir -> mainDir
                                                .configure(radio -> radio.setId(WalkthroughNodeIds.MAIN_FILE_DIRECTORY_RADIO))
                                                .attachField(viewModel.mainFileDirectoryProperty(),
                                                        path -> path.browse(() -> viewModel.mainFileDirBrowse(this.getContent().getScene().getWindow()))
                                                                    .disableWhen(viewModel.useBibLocationAsPrimaryProperty())
                                                                    .validate(viewModel.mainFileDirValidationStatus())))
                                .radio(Localization.lang("Search and store files relative to library file location"),
                                        viewModel.useBibLocationAsPrimaryProperty(),
                                        relative -> relative.tooltip(Localization.lang("When downloading files, or moving linked files to the file directory, use the bib file location.")))))

                .section(Localization.lang("Open file explorer"), fileExplorer -> fileExplorer
                        .radioGroup(explorer -> explorer
                                .radio(Localization.lang("Open file explorer in files directory"), viewModel.openFileExplorerInFilesDirectoryProperty())
                                .radio(Localization.lang("Open file explorer in last opened directory"), viewModel.openFileExplorerInLastDirectoryProperty())))

                .section(Localization.lang("Autolink files"), autolinkFiles -> autolinkFiles
                        .radioGroup(autolink -> autolink
                                .radio(Localization.lang("Autolink files with names starting with the citation key"), viewModel.autolinkFileStartsBibtexProperty())
                                .radio(Localization.lang("Autolink only files that match the citation key"), viewModel.autolinkFileExactBibtexProperty())
                                .radio(Localization.lang("Use regular expression search"), viewModel.autolinkUseRegexProperty(),
                                        useRegex -> useRegex.attachField(viewModel.autolinkRegexKeyProperty(),
                                                regex -> regex.help(StandardActions.HELP_REGEX_SEARCH, HelpFile.REGEX_SEARCH)))))

                .section(Localization.lang("Fulltext Index"), fulltext -> fulltext
                        .checkbox(Localization.lang("Automatically index all linked files for fulltext search"), viewModel.fulltextIndexProperty()))

                .section(Localization.lang("Linked file name conventions"), conventions -> conventions
                        .checkbox(Localization.lang("Auto rename files if entry changes"), viewModel.autoRenameFilesOnChangeProperty())
                        .combo(Localization.lang("Filename format pattern"),
                                viewModel.defaultFileNamePatternsProperty(), viewModel.fileNamePatternProperty(), pattern -> pattern,
                                patternCombo -> patternCombo.configure(combo -> {
                                    combo.setEditable(true);
                                    combo.setPromptText(Localization.lang("Choose pattern"));
                                }))
                        .stringField(Localization.lang("File directory pattern"), viewModel.fileDirectoryPatternProperty()))

                .section(Localization.lang("Attached files"), attached -> attached
                        .checkbox(Localization.lang("Show confirmation dialog when deleting attached files"), viewModel.confirmLinkedFileDeleteProperty())
                        // Without trash support files are deleted for good, whatever the preference says: the switch
                        // then shows off, bound to a value of its own, and the stored preference stays untouched.
                        .checkbox(Localization.lang("Move deleted files to trash (instead of deleting them)"),
                                nativeDesktop.moveToTrashSupported() ? viewModel.moveToTrashProperty() : new SimpleBooleanProperty(false),
                                trash -> trash.disableWhen(new SimpleBooleanProperty(!nativeDesktop.moveToTrashSupported()),
                                        Localization.lang("Moving files to the trash is not supported on this system.")))
                        .checkbox(Localization.lang("Update linked file paths during entry transfer if the files are accessible"), viewModel.adjustLinkedFilesOnTransferProperty(),
                                adjust -> adjust.dependents(transfer -> transfer
                                        .checkbox(Localization.lang("Copy linked files on entry transfer when they would otherwise be inaccessible"), viewModel.copyLinkedFilesOnTransferProperty())
                                        .checkbox(Localization.lang("Move linked files on entry transfer when they would otherwise be inaccessible"), viewModel.moveFilesOnTransferProperty()))))

                .build());
    }
}
