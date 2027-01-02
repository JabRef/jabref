/*
 * > [!IMPORTANT]
 * > This project does not accept fully AI-generated pull requests. AI tools may only be used for assistance. You must understand and take responsibility for every change you submit.
 * >
 * > Read and follow:
 * > • [AGENTS.md](./AGENTS.md)
 * > • [CONTRIBUTING.md](./CONTRIBUTING.md)
 */
package org.jabref.gui.mergeentries.threewaymerge.diffhighlighter;

import java.util.stream.Collectors;
import java.util.stream.IntStream;

import jfx.incubator.scene.control.richtext.RichTextArea;
import jfx.incubator.scene.control.richtext.TextPos;
import jfx.incubator.scene.control.richtext.model.StyleAttributeMap;
import jfx.incubator.scene.control.richtext.model.StyledInput;
import org.jspecify.annotations.NullMarked;

@NullMarked
public final class DiffTextArea extends RichTextArea {
    public static final StyleAttributeMap ADDITION = StyleAttributeMap.of(StyleAttributeMap.TEXT_HIGHLIGHT_3, true);
    public static final StyleAttributeMap DELETION = StyleAttributeMap.of(StyleAttributeMap.TEXT_HIGHLIGHT_1, true);
    public static final StyleAttributeMap UPDATED = StyleAttributeMap.of(StyleAttributeMap.TEXT_HIGHLIGHT_2, true);

    public DiffTextArea() {
        setEditable(false);
        setUndoRedoEnabled(false);
        getStyleClass().add("diff-text-area");
    }

    public String getText() {
        return IntStream.range(0, getParagraphCount())
                        .mapToObj(this::getPlainText)
                        .collect(Collectors.joining("\n"));
    }

    public void setText(String text) {
        replaceText(TextPos.ZERO, getDocumentEnd(), StyledInput.of(text));
        select(TextPos.ZERO);
    }

    public void highlight(int start, int end, StyleAttributeMap style) {
        int paragraphStart = 0;
        for (int index = 0; index < getParagraphCount() && paragraphStart < end; index++) {
            int paragraphLength = getPlainText(index).length();
            int localStart = Math.max(0, start - paragraphStart);
            int localEnd = Math.min(paragraphLength, end - paragraphStart);
            // Styling to offset zero of the next paragraph can interfere with its next highlight.
            if (localStart < localEnd) {
                applyStyle(TextPos.ofLeading(index, localStart), TextPos.ofLeading(index, localEnd), style);
            }
            paragraphStart += paragraphLength + 1;
        }
    }
}
