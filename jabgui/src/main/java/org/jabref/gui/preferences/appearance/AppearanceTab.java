package org.jabref.gui.preferences.appearance;

import java.util.regex.Pattern;

import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.Spinner;
import javafx.scene.control.TextFormatter;
import javafx.util.converter.IntegerStringConverter;

import org.jabref.gui.DialogService;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.preferences.AbstractPreferenceTabView;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.theme.ThemeColorScheme;
import org.jabref.gui.theme.ThemeGalleryView;
import org.jabref.gui.util.URLs;
import org.jabref.logic.l10n.Language;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.TaskExecutor;

public class AppearanceTab extends AbstractPreferenceTabView<AppearanceTabViewModel> {

    // Formats the font-size input so that only integers can be entered.
    private final TextFormatter<Integer> fontSizeFormatter = new TextFormatter<>(new IntegerStringConverter(), 9,
            change -> {
                if (Pattern.matches("\\d*", change.getText())) {
                    return change;
                }
                change.setText("0");
                return change;
            });

    public AppearanceTab(GuiPreferences preferences,
                         DialogService dialogService,
                         TaskExecutor taskExecutor,
                         NativeDesktop nativeDesktop) {
        super(preferences, dialogService, taskExecutor, nativeDesktop);
        this.viewModel = new AppearanceTabViewModel(dialogService, preferences, nativeDesktop);
        buildView();
    }

    @Override
    public String getTabName() {
        return Localization.lang("Appearance");
    }

    private void buildView() {
        setContent(form()

                .section(Localization.lang("Appearance"), appearance -> appearance
                                .searchableCombo(Localization.lang("Language"),
                                        viewModel.languagesListProperty(),
                                        viewModel.selectedLanguageProperty(),
                                        Language::getDisplayName)
                                .combo(Localization.lang("Color scheme"),
                                        viewModel.colorSchemeListProperty(),
                                        viewModel.selectedThemeColorSchemeProperty(),
                                        ThemeColorScheme::getLocalizedName,
                                        colorScheme -> colorScheme.validate(viewModel.themeColorSchemeValidationStatus()))
                                .expander(Localization.lang("Theme"), buildThemeSummary(), theme -> theme
                                        .custom(buildThemeGallery())
                                        .stringField(Localization.lang("Custom theme"), viewModel.customPathToThemeProperty(),
                                                path -> path.grow()
                                                            .browse(() -> viewModel.importCSSFile(this.getContent().getScene().getWindow()))
                                                            .disableWhen(viewModel.customThemeEnabledProperty().not()))
                                        .hyperlink(Localization.lang("Get more themes..."), viewModel::openBrowser))
                                .checkbox(Localization.lang("Override default font settings"), viewModel.fontOverrideProperty(),
                                        fontOverride -> fontOverride.attach(buildFontSizeSpinner(),
                                                size -> size.disableWhen(viewModel.fontOverrideProperty().not())
                                                            .validate(viewModel.fontSizeValidationStatus(), size.node())
                                                            .searchable(Localization.lang("Size"))))
                                .checkbox(Localization.lang("Taller rows in lists and tables (long text wraps)"), viewModel.wrapMainTableTextProperty()),
                        appearance -> appearance.help(URLs.CUSTOM_THEME_DOC))

                .section(Localization.lang("User interface"), userInterface -> userInterface
                        .checkbox(Localization.lang("Open last edited libraries on startup"), viewModel.openLastStartupProperty())
                        .checkbox(Localization.lang("Show advanced hints (i.e. helpful tooltips, suggestions and explanation)"), viewModel.showAdvancedHintsProperty())
                        .checkbox(Localization.lang("Show confirmation dialog when deleting entries"), viewModel.confirmDeleteProperty())
                        .checkbox(Localization.lang("Ask whether to include cross-references when copying to another library"), viewModel.shouldAskForIncludingCrossReferences())
                        .checkbox(Localization.lang("Hide tab bar when single library is present"), viewModel.confirmHideTabBarProperty())
                        .checkbox(Localization.lang("Show number of entries in library tabs"), viewModel.showLibraryTabEntryCountProperty())
                        .checkbox(Localization.lang("Experimental search (Postgres)"), viewModel.usePostgresSearchProperty()))

                .build());
    }

    private Label buildThemeSummary() {
        Label summary = new Label();
        summary.textProperty().bind(viewModel.themeSummaryProperty());
        return summary;
    }

    private ThemeGalleryView buildThemeGallery() {
        ThemeGalleryView gallery = new ThemeGalleryView();
        gallery.bind(viewModel.themesListProperty(), viewModel.selectedThemeProperty(), viewModel.customThemeEnabledProperty(), viewModel.selectedThemeColorSchemeProperty());
        return gallery;
    }

    private Spinner<Integer> buildFontSizeSpinner() {
        Spinner<Integer> fontSize = new Spinner<>();
        fontSize.setValueFactory(AppearanceTabViewModel.fontSizeValueFactory);
        fontSize.setEditable(true);
        fontSize.setMaxWidth(100.0);
        fontSize.getEditor().setAlignment(Pos.CENTER_RIGHT);
        fontSize.getEditor().textProperty().bindBidirectional(viewModel.fontSizeProperty());
        fontSize.getEditor().setTextFormatter(fontSizeFormatter);
        return fontSize;
    }
}
