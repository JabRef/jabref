package org.jabref.logic.preview;

import io.github.thibaultmeyer.cuid.CUID;
import org.jspecify.annotations.NullMarked;

/// A persisted snapshot of a customized (text-based) preview style: the data needed to reconstruct a
/// [TextBasedPreviewLayout]. The id is stable across renames, so the layout cycle can reference the style by it.
/// The text is held with real line breaks; encoding them for storage is up to the preferences.
@NullMarked
public record CustomizedPreviewStyle(String id, String name, String text) {
    private static final int ID_LENGTH = 12;

    public CustomizedPreviewStyle(String name, String text) {
        this(newId(), name, text);
    }

    /// The built-in style. Legacy layout cycles reference it by [TextBasedPreviewLayout#NAME], so that doubles as
    /// its id. Created on demand rather than held in a constant, because its name is localized.
    public static CustomizedPreviewStyle createDefault() {
        return new CustomizedPreviewStyle(
                TextBasedPreviewLayout.NAME,
                TextBasedPreviewLayout.defaultName(),
                TextBasedPreviewLayout.decodeNewlines(TextBasedPreviewLayout.DEFAULT));
    }

    public static String newId() {
        return CUID.randomCUID2(ID_LENGTH).toString();
    }
}
