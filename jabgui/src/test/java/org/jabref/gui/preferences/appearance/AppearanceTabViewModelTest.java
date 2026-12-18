package org.jabref.gui.preferences.appearance;

import org.jabref.gui.DialogService;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.theme.ThemeColorScheme;
import org.jabref.gui.theme.ThemePreset;

import org.junit.jupiter.api.Test;
import org.mockito.Answers;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.mock;

class AppearanceTabViewModelTest {

    @Test
    void validateSettingsRejectsMissingTheme() {
        AppearanceTabViewModel viewModel = createViewModel();
        viewModel.selectedThemeProperty().set(null);
        viewModel.selectedThemeColorSchemeProperty().set(ThemeColorScheme.FOLLOW_SYSTEM);

        assertFalse(viewModel.validateSettings());
    }

    @Test
    void validateSettingsRejectsMissingThemeColorScheme() {
        AppearanceTabViewModel viewModel = createViewModel();
        viewModel.selectedThemeProperty().set(ThemePreset.JABREF);
        viewModel.selectedThemeColorSchemeProperty().set(null);

        assertFalse(viewModel.validateSettings());
    }

    private AppearanceTabViewModel createViewModel() {
        return new AppearanceTabViewModel(
                mock(DialogService.class),
                mock(GuiPreferences.class, Answers.RETURNS_DEEP_STUBS),
                mock(NativeDesktop.class));
    }
}
