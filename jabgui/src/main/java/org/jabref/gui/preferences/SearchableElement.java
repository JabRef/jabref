package org.jabref.gui.preferences;

import javafx.scene.Node;

import org.jspecify.annotations.NullMarked;

/// A visible text of a preference tab together with the node it captions, so the preferences
/// search can match the text and scroll to the node. A match highlights `highlighted`: the node
/// itself, or the row of the setting the node is the caption of, so that the whole setting stands
/// out.
@NullMarked
public record SearchableElement(String text, Node node, Node highlighted) {

    public SearchableElement(String text, Node node) {
        this(text, node, node);
    }
}
