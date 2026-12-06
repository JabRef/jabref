package org.jabref.gui.preferences.preview;

import java.util.function.Supplier;
import java.util.stream.Stream;

import org.jabref.logic.l10n.Localization;
import org.jabref.logic.preview.PreviewLayout;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/// Naming rules for preview styles: a name is unique across all known layouts (ignoring case),
/// and a style created without a name gets the next free default name.
@NullMarked
class PreviewStyleNames {

    private final Supplier<Stream<PreviewLayout>> allLayouts;

    PreviewStyleNames(Supplier<Stream<PreviewLayout>> allLayouts) {
        this.allLayouts = allLayouts;
    }

    /// @param except the layout being renamed, so it does not clash with its own name
    boolean isTaken(String name, @Nullable PreviewLayout except) {
        return allLayouts.get()
                         .filter(existing -> existing != except)
                         .anyMatch(existing -> existing.getDisplayName().equalsIgnoreCase(name));
    }

    /// @param except the layout being renamed, so it can keep a default name it already has
    String nextDefaultName(@Nullable PreviewLayout except) {
        String candidate = Localization.lang("Customized preview style");
        for (int counter = 1; isTaken(candidate, except); counter++) {
            candidate = Localization.lang("Customized preview style %0", Integer.toString(counter));
        }
        return candidate;
    }
}
