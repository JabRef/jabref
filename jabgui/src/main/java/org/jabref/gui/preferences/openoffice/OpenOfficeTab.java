package org.jabref.gui.preferences.openoffice;

import org.jabref.gui.DialogService;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.icon.IconTheme;
import org.jabref.gui.preferences.AbstractPreferenceTabView;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.util.ControlHelper;
import org.jabref.logic.journals.JournalAbbreviationRepository;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.openoffice.OpenOfficePreferences;
import org.jabref.logic.util.TaskExecutor;

import org.jspecify.annotations.NullMarked;

@NullMarked
public class OpenOfficeTab extends AbstractPreferenceTabView<OpenOfficeTabViewModel> {

    public OpenOfficeTab(GuiPreferences preferences,
                         DialogService dialogService,
                         TaskExecutor taskExecutor,
                         NativeDesktop nativeDesktop,
                         JournalAbbreviationRepository journalAbbreviationRepository) {
        super(preferences, dialogService, taskExecutor, nativeDesktop);
        OpenOfficePreferences openOfficePreferences =
                preferences.getOpenOfficePreferences(journalAbbreviationRepository);

        this.viewModel = new OpenOfficeTabViewModel(
                dialogService,
                preferences.getFilePreferences(),
                openOfficePreferences,
                taskExecutor);

        buildView();
    }

    @Override
    public String getTabName() {
        return Localization.lang("OpenOffice/LibreOffice");
    }

    private void buildView() {
        setContent(form()
                .section(Localization.lang("Pandoc"), pandoc -> pandoc
                        .stringField(Localization.lang("Pandoc path"), viewModel.pandocPathProperty(), path -> path
                                .grow()
                                .configure(field -> field.setPromptText(Localization.lang("Path to pandoc")))
                                .attach(ControlHelper.narrowIconButton(
                                        IconTheme.JabRefIcons.FOLDER,
                                        Localization.lang("Browse pandoc path"),
                                        () -> viewModel.browsePandocPath(this.getContent().getScene().getWindow())))
                                .attach(ControlHelper.narrowIconButton(
                                        IconTheme.JabRefIcons.SEARCH,
                                        Localization.lang("Auto-detect pandoc path"),
                                        viewModel::autoDetectPandocPath))))
                .section(Localization.lang("Zotero"), zotero -> zotero
                        .checkbox(Localization.lang("Zotero compatibility mode"), viewModel.zoteroCompatibilityModeProperty(), mode -> mode
                                .disableWhen(viewModel.zoteroCompatibilityModeDisabledProperty())))
                .build());
    }
}
