package org.jabref.gui.preferences.appearance;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import javafx.beans.binding.Bindings;
import javafx.beans.binding.StringBinding;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyListProperty;
import javafx.beans.property.ReadOnlyListWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.scene.control.SpinnerValueFactory;
import javafx.stage.Window;

import org.jabref.gui.DialogService;
import org.jabref.gui.WorkspacePreferences;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.preferences.PreferenceTabViewModel;
import org.jabref.gui.theme.StyleSheet;
import org.jabref.gui.theme.ThemeColorScheme;
import org.jabref.gui.theme.ThemePreset;
import org.jabref.gui.util.FileDialogConfiguration;
import org.jabref.logic.l10n.Language;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.search.SearchPreferences;
import org.jabref.logic.util.StandardFileType;
import org.jabref.logic.util.strings.StringUtil;

import de.saxsys.mvvmfx.utils.validation.CompositeValidator;
import de.saxsys.mvvmfx.utils.validation.FunctionBasedValidator;
import de.saxsys.mvvmfx.utils.validation.ValidationMessage;
import de.saxsys.mvvmfx.utils.validation.ValidationStatus;
import de.saxsys.mvvmfx.utils.validation.Validator;

public class AppearanceTabViewModel implements PreferenceTabViewModel {

    protected static SpinnerValueFactory<Integer> fontSizeValueFactory =
            new SpinnerValueFactory.IntegerSpinnerValueFactory(8, 20);

    private final ReadOnlyListProperty<Language> languagesListProperty =
            new ReadOnlyListWrapper<>(FXCollections.observableArrayList(Language.getSorted()));
    private final ObjectProperty<Language> selectedLanguageProperty = new SimpleObjectProperty<>();

    private final ReadOnlyListProperty<ThemePreset> themesListProperty =
            new ReadOnlyListWrapper<>(FXCollections.observableArrayList(ThemePreset.values()));
    private final ObjectProperty<ThemePreset> selectedThemeProperty = new SimpleObjectProperty<>();

    private final ReadOnlyListProperty<ThemeColorScheme> colorSchemeListProperty =
            new ReadOnlyListWrapper<>(FXCollections.observableArrayList(ThemeColorScheme.values()));
    private final ObjectProperty<ThemeColorScheme> selectedThemeColorSchemeProperty = new SimpleObjectProperty<>();

    private final BooleanProperty customThemeEnabled = new SimpleBooleanProperty(false);
    private final StringProperty customPathToThemeProperty = new SimpleStringProperty("");

    /// What the collapsed theme setting shows: the selected theme's name, or that a custom theme is
    /// in use. Themes that pair a dark and a light hue are named after the hue of the color scheme.
    private final StringBinding themeSummary = Bindings.createStringBinding(
            () -> customThemeEnabled.get()
                  ? Localization.lang("Custom theme")
                  : Optional.ofNullable(selectedThemeProperty.get())
                            .map(theme -> theme.getLocalizedName(selectedThemeColorSchemeProperty.get()))
                            .orElse(""),
            selectedThemeProperty, selectedThemeColorSchemeProperty, customThemeEnabled);

    private final BooleanProperty fontOverrideProperty = new SimpleBooleanProperty();
    private final StringProperty fontSizeProperty = new SimpleStringProperty();

    private final BooleanProperty openLastStartupProperty = new SimpleBooleanProperty();
    private final BooleanProperty showAdvancedHintsProperty = new SimpleBooleanProperty();
    private final BooleanProperty confirmDeleteProperty = new SimpleBooleanProperty();
    private final BooleanProperty shouldAskForIncludingCrossReferencesProperty = new SimpleBooleanProperty();
    private final BooleanProperty hideTabBarProperty = new SimpleBooleanProperty();
    private final BooleanProperty wrapMainTableTextProperty = new SimpleBooleanProperty();
    private final BooleanProperty showLibraryTabEntryCountProperty = new SimpleBooleanProperty();

    private final BooleanProperty usePostgresSearchProperty = new SimpleBooleanProperty();

    private final DialogService dialogService;
    private final GuiPreferences preferences;
    private final NativeDesktop nativeDesktop;
    private final WorkspacePreferences workspacePreferences;
    private final SearchPreferences searchPreferences;

    private final Validator fontSizeValidator;
    private final Validator themeValidator;
    private final Validator themeColorSchemeValidator;

    private final List<String> restartWarning = new ArrayList<>();

    public AppearanceTabViewModel(DialogService dialogService,
                                  GuiPreferences preferences,
                                  NativeDesktop nativeDesktop) {
        this.dialogService = dialogService;
        this.preferences = preferences;
        this.nativeDesktop = nativeDesktop;
        this.workspacePreferences = preferences.getWorkspacePreferences();
        this.searchPreferences = preferences.getSearchPreferences();

        fontSizeValidator = new FunctionBasedValidator<>(
                fontSizeProperty,
                _ -> {
                    int fontSize;
                    try {
                        fontSize = Integer.parseInt(fontSizeProperty().get());
                    } catch (NumberFormatException _) {
                        return false;
                    }
                    return fontSize >= 8 && fontSize <= 20;
                },
                ValidationMessage.error("%s > %s %n %n %s".formatted(
                        Localization.lang("Appearance"),
                        Localization.lang("Font settings"),
                        Localization.lang("You must enter an integer value higher than 8."))));

        themeValidator = new FunctionBasedValidator<>(
                selectedThemeProperty,
                Objects::nonNull,
                ValidationMessage.error("%s > %s %n %n %s".formatted(
                        Localization.lang("Appearance"),
                        Localization.lang("Appearance"),
                        Localization.lang("Please set a theme."))));

        themeColorSchemeValidator = new FunctionBasedValidator<>(
                selectedThemeColorSchemeProperty,
                Objects::nonNull,
                ValidationMessage.error("%s > %s %n %n %s".formatted(
                        Localization.lang("Appearance"),
                        Localization.lang("Appearance"),
                        Localization.lang("Please set a color scheme."))));
    }

    @Override
    public void setValues() {
        selectedLanguageProperty.setValue(workspacePreferences.getLanguage());

        selectedThemeProperty.setValue(workspacePreferences.getTheme());
        selectedThemeColorSchemeProperty.setValue(workspacePreferences.getColorScheme());
        customThemeEnabled.setValue(workspacePreferences.getCustomTheme().isPresent());
        customPathToThemeProperty.setValue(workspacePreferences.getCustomTheme().map(StyleSheet::getName).orElse(""));

        fontOverrideProperty.setValue(workspacePreferences.shouldOverrideDefaultFontSize());
        fontSizeProperty.setValue(String.valueOf(workspacePreferences.getMainFontSize()));

        openLastStartupProperty.setValue(workspacePreferences.shouldOpenLastEdited());
        showAdvancedHintsProperty.setValue(workspacePreferences.shouldShowAdvancedHints());

        confirmDeleteProperty.setValue(workspacePreferences.shouldConfirmDelete());
        shouldAskForIncludingCrossReferencesProperty.setValue(preferences.getCopyToPreferences().getShouldAskForIncludingCrossReferences());
        hideTabBarProperty.setValue(workspacePreferences.shouldHideTabBar());
        wrapMainTableTextProperty.setValue(workspacePreferences.shouldWrapMainTableText());
        showLibraryTabEntryCountProperty.setValue(workspacePreferences.shouldShowLibraryTabEntryCount());

        usePostgresSearchProperty.setValue(searchPreferences.shouldUsePostgresSearch());
    }

    @Override
    public void storeSettings() {
        Language newLanguage = selectedLanguageProperty.getValue();
        if (newLanguage != workspacePreferences.getLanguage()) {
            workspacePreferences.setLanguage(newLanguage);
            Localization.setLanguage(newLanguage);
            restartWarning.add(Localization.lang("Changed language to %0", newLanguage.getDisplayName()));
        }

        workspacePreferences.setShouldOverrideDefaultFontSize(fontOverrideProperty.getValue());
        workspacePreferences.setMainFontSize(Integer.parseInt(fontSizeProperty.getValue()));

        workspacePreferences.setTheme(selectedThemeProperty.get());
        workspacePreferences.setColorScheme(selectedThemeColorSchemeProperty.get());

        String customTheme = customPathToThemeProperty.getValue();
        if (customThemeEnabled.get() && !StringUtil.isBlank(customTheme)) {
            workspacePreferences.setCustomTheme(StyleSheet.create(customTheme));
        } else {
            workspacePreferences.setCustomTheme(Optional.empty());
        }

        workspacePreferences.setOpenLastEdited(openLastStartupProperty.getValue());
        workspacePreferences.setShowAdvancedHints(showAdvancedHintsProperty.getValue());

        workspacePreferences.setConfirmDelete(confirmDeleteProperty.getValue());
        preferences.getCopyToPreferences().setShouldAskForIncludingCrossReferences(shouldAskForIncludingCrossReferencesProperty.getValue());
        workspacePreferences.setHideTabBar(confirmHideTabBarProperty().getValue());
        workspacePreferences.setWrapMainTableText(wrapMainTableTextProperty.getValue());
        workspacePreferences.setShowLibraryTabEntryCount(showLibraryTabEntryCountProperty.getValue());

        searchPreferences.setUsePostgresSearch(usePostgresSearchProperty.getValue());
    }

    public ValidationStatus fontSizeValidationStatus() {
        return fontSizeValidator.getValidationStatus();
    }

    public ValidationStatus themeColorSchemeValidationStatus() {
        return themeColorSchemeValidator.getValidationStatus();
    }

    @Override
    public boolean validateSettings() {
        CompositeValidator validator = new CompositeValidator();
        validator.addValidators(themeValidator, themeColorSchemeValidator);

        if (fontOverrideProperty.getValue()) {
            validator.addValidators(fontSizeValidator);
        }

        ValidationStatus validationStatus = validator.getValidationStatus();
        if (!validationStatus.isValid()) {
            validationStatus.getHighestMessage().ifPresent(message ->
                    dialogService.showErrorDialogAndWait(message.getMessage()));
            return false;
        }
        return true;
    }

    @Override
    public List<String> getRestartWarnings() {
        return restartWarning;
    }

    public ReadOnlyListProperty<Language> languagesListProperty() {
        return this.languagesListProperty;
    }

    public ObjectProperty<Language> selectedLanguageProperty() {
        return this.selectedLanguageProperty;
    }

    public StringBinding themeSummaryProperty() {
        return themeSummary;
    }

    public ReadOnlyListProperty<ThemePreset> themesListProperty() {
        return this.themesListProperty;
    }

    public ObjectProperty<ThemePreset> selectedThemeProperty() {
        return selectedThemeProperty;
    }

    public ReadOnlyListProperty<ThemeColorScheme> colorSchemeListProperty() {
        return colorSchemeListProperty;
    }

    public ObjectProperty<ThemeColorScheme> selectedThemeColorSchemeProperty() {
        return selectedThemeColorSchemeProperty;
    }

    public StringProperty customPathToThemeProperty() {
        return customPathToThemeProperty;
    }

    public BooleanProperty customThemeEnabledProperty() {
        return customThemeEnabled;
    }

    public void importCSSFile(Window owner) {
        String fileDir = customPathToThemeProperty.getValue().isEmpty() ? preferences.getInternalPreferences().getLastPreferencesExportPath().toString()
                                                                        : customPathToThemeProperty.getValue();

        FileDialogConfiguration fileDialogConfiguration = new FileDialogConfiguration.Builder()
                .addExtensionFilter(StandardFileType.CSS)
                .withDefaultExtension(StandardFileType.CSS)
                .withInitialDirectory(fileDir).build();

        dialogService.showFileOpenDialog(fileDialogConfiguration, owner).ifPresent(file ->
                customPathToThemeProperty.setValue(file.toAbsolutePath().toString()));
    }

    public BooleanProperty fontOverrideProperty() {
        return fontOverrideProperty;
    }

    public StringProperty fontSizeProperty() {
        return fontSizeProperty;
    }

    public BooleanProperty openLastStartupProperty() {
        return openLastStartupProperty;
    }

    public BooleanProperty showAdvancedHintsProperty() {
        return this.showAdvancedHintsProperty;
    }

    public BooleanProperty confirmDeleteProperty() {
        return this.confirmDeleteProperty;
    }

    public BooleanProperty shouldAskForIncludingCrossReferences() {
        return this.shouldAskForIncludingCrossReferencesProperty;
    }

    public BooleanProperty confirmHideTabBarProperty() {
        return this.hideTabBarProperty;
    }

    public BooleanProperty wrapMainTableTextProperty() {
        return this.wrapMainTableTextProperty;
    }

    public BooleanProperty showLibraryTabEntryCountProperty() {
        return this.showLibraryTabEntryCountProperty;
    }

    public BooleanProperty usePostgresSearchProperty() {
        return this.usePostgresSearchProperty;
    }

    public void openBrowser() {
        String url = "https://themes.jabref.org";
        try {
            nativeDesktop.openBrowser(url);
        } catch (IOException e) {
            dialogService.showErrorDialogAndWait(Localization.lang("Could not open website."), e);
        }
    }
}
