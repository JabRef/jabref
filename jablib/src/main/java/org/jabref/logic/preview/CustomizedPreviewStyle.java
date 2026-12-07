package org.jabref.logic.preview;

import io.github.thibaultmeyer.cuid.CUID;
import org.jspecify.annotations.NullMarked;

/// A persisted snapshot of a customized (text-based) preview style: the data needed to reconstruct a
/// [TextBasedPreviewLayout]. The id is stable across renames, so the layout cycle can reference the style by it.
/// The text is held with real line breaks; encoding them for storage is up to the preferences.
@NullMarked
public record CustomizedPreviewStyle(String id, String name, String text) {
    /// Id of the built-in style. Legacy layout cycles reference it by [TextBasedPreviewLayout#NAME], so that doubles as its id.
    public static final String DEFAULT_ID = TextBasedPreviewLayout.NAME;

    /// Text of the built-in style.
    public static final String DEFAULT_TEXT = TextBasedPreviewLayout.decodeNewlines(TextBasedPreviewLayout.DEFAULT);

    private static final int ID_LENGTH = 12;

    public CustomizedPreviewStyle(String name, String text) {
        this(newId(), name, text);
    }

    public static String newId() {
        return CUID.randomCUID2(ID_LENGTH).toString();
    }
}
