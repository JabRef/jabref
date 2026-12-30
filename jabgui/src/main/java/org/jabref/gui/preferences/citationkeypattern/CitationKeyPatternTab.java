package org.jabref.gui.preferences.citationkeypattern;

import javafx.scene.control.Button;
import javafx.scene.control.Label;

import org.jabref.gui.DialogService;
import org.jabref.gui.commonfxcontrols.CitationKeyPatternsPanel;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.preferences.AbstractPreferenceTabView;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.model.entry.BibEntryTypesManager;

public class CitationKeyPatternTab extends AbstractPreferenceTabView<CitationKeyPatternTabViewModel> {

    private static final String KEY_PATTERNS_HELP_URL = "https://docs.jabref.org/setup/citationkeypatterns";
    private static final String REGEX_HELP_URL = KEY_PATTERNS_HELP_URL + "#replace-via-regular-expression";

    private final CitationKeyPatternsPanel keyPatternsPanel = new CitationKeyPatternsPanel();
    private final BibEntryTypesManager entryTypesManager;

    public CitationKeyPatternTab(GuiPreferences preferences,
                                 DialogService dialogService,
                                 TaskExecutor taskExecutor,
                                 NativeDesktop nativeDesktop,
                                 BibEntryTypesManager entryTypesManager) {
        super(preferences, dialogService, taskExecutor, nativeDesktop);
        this.entryTypesManager = entryTypesManager;
        this.viewModel = new CitationKeyPatternTabViewModel(
                preferences.getCitationKeyPatternPreferences(),
                preferences.getImporterPreferences());
        buildView();
    }

    @Override
    public String getTabName() {
        return Localization.lang("Citation key generator");
    }

    @Override
    public String getTitle() {
        return Localization.lang("Citation key patterns");
    }

    private void buildView() {
        setContent(form()

                .section(Localization.lang("General"), general -> general
                        .checkbox(Localization.lang("Overwrite existing keys"), viewModel.overwriteAllowProperty(),
                                overwrite -> overwrite.dependents(keys -> keys
                                        .checkbox(Localization.lang("Warn before overwriting existing keys"), viewModel.overwriteWarningProperty())))
                        .checkbox(Localization.lang("Generate keys before saving (only for entries without a key)"), viewModel.generateOnSaveProperty())
                        .checkbox(Localization.lang("Generate new keys for imported entries (overwriting their default)"), viewModel.generateKeyOnImportProperty())

                        .label(Localization.lang("Letters after duplicate generated keys"))
                        .group(letters -> letters
                                        .radioGroup(suffix -> suffix
                                                .radio(Localization.lang("Start on second duplicate key with letter A (a, b, ...)"), viewModel.letterStartAProperty())
                                                .radio(Localization.lang("Start on second duplicate key with letter B (b, c, ...)"), viewModel.letterStartBProperty())
                                                .radio(Localization.lang("Always add letter (a, b, ...) to generated keys"), viewModel.letterAlwaysAddProperty())),
                                indent -> indent.styleClass("padding-left-12"))

                        // `[regex] by [replacement]` — one labelled field, so the two stay adjacent.
                        .stringField(Localization.lang("Replace (regular expression)"), viewModel.keyPatternRegexProperty(),
                                regex -> regex.attach(new Label(Localization.lang("by")))
                                              .attachField(viewModel.keyPatternReplacementProperty())
                                              .help(REGEX_HELP_URL))
                        .stringField(Localization.lang("Remove the following characters"), viewModel.unwantedCharactersProperty())
                        .checkbox(Localization.lang("Transliterate fields that are used for generating the citation key"), viewModel.transliterateFieldsForCitationKeyProperty()))

                .section(Localization.lang("Key patterns"), patterns -> patterns
                                .label(Localization.lang("( Note: Press return to commit changes in the table! )"))
                                .table(buildKeyPatternsTable())
                                .buttonRow(buildResetAllButton()),
                        patternsSection -> patternsSection.help(KEY_PATTERNS_HELP_URL))

                .build());
    }

    private CitationKeyPatternsPanel buildKeyPatternsTable() {
        keyPatternsPanel.patternListProperty().bindBidirectional(viewModel.patternListProperty());
        keyPatternsPanel.defaultKeyPatternProperty().bindBidirectional(viewModel.defaultKeyPatternProperty());
        keyPatternsPanel.setPrefHeight(180.0);
        return keyPatternsPanel;
    }

    private Button buildResetAllButton() {
        Button resetAll = new Button(Localization.lang("Reset All"));
        resetAll.setOnAction(_ -> keyPatternsPanel.resetAll());
        return resetAll;
    }

    @Override
    public void setValues() {
        viewModel.setValues();
        keyPatternsPanel.setValues(
                entryTypesManager.getAllTypes(preferences.getLibraryPreferences().getDefaultBibDatabaseMode()),
                preferences.getCitationKeyPatternPreferences().getKeyPatterns());
    }
}
