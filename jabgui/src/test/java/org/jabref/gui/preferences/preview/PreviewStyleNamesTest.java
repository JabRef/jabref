package org.jabref.gui.preferences.preview;

import java.util.ArrayList;
import java.util.List;

import org.jabref.logic.journals.JournalAbbreviationRepository;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.layout.LayoutFormatterPreferences;
import org.jabref.logic.preview.CustomizedPreviewStyle;
import org.jabref.logic.preview.PreviewLayout;
import org.jabref.logic.preview.TextBasedPreviewLayout;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PreviewStyleNamesTest {

    private final List<PreviewLayout> layouts = new ArrayList<>();
    private final PreviewStyleNames styleNames = new PreviewStyleNames(layouts::stream);

    private TextBasedPreviewLayout layoutNamed(String name) {
        return TextBasedPreviewLayout.fromStyle(new CustomizedPreviewStyle(name, name, ""),
                Mockito.mock(LayoutFormatterPreferences.class), Mockito.mock(JournalAbbreviationRepository.class));
    }

    @Test
    void nameIsTakenIgnoringCase() {
        layouts.add(layoutNamed("My Style"));
        assertTrue(styleNames.isTaken("my style", null));
        assertFalse(styleNames.isTaken("Other", null));
    }

    @Test
    void layoutDoesNotClashWithItsOwnName() {
        TextBasedPreviewLayout layout = layoutNamed("My Style");
        layouts.add(layout);
        assertFalse(styleNames.isTaken("My Style", layout));
    }

    @Test
    void nextDefaultNameSkipsTakenNames() {
        assertEquals(Localization.lang("Customized preview style"), styleNames.nextDefaultName(null));
        layouts.add(layoutNamed(Localization.lang("Customized preview style")));
        layouts.add(layoutNamed(Localization.lang("Customized preview style %0", "1")));
        assertEquals(Localization.lang("Customized preview style %0", "2"), styleNames.nextDefaultName(null));
    }

    @Test
    void layoutKeepsItsOwnDefaultName() {
        TextBasedPreviewLayout layout = layoutNamed(Localization.lang("Customized preview style"));
        layouts.add(layout);
        assertEquals(Localization.lang("Customized preview style"), styleNames.nextDefaultName(layout));
    }
}
