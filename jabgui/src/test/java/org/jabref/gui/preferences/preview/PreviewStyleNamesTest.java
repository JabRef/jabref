package org.jabref.gui.preferences.preview;

import java.util.ArrayList;
import java.util.List;

import org.jabref.logic.journals.JournalAbbreviationRepository;
import org.jabref.logic.layout.LayoutFormatterPreferences;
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
        return new TextBasedPreviewLayout(name, name, "",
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
        assertEquals("Customized preview style", styleNames.nextDefaultName());
        layouts.add(layoutNamed("Customized preview style"));
        layouts.add(layoutNamed("Customized preview style 1"));
        assertEquals("Customized preview style 2", styleNames.nextDefaultName());
    }
}
