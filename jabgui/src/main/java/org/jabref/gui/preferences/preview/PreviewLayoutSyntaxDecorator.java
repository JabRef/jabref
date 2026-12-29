package org.jabref.gui.preferences.preview;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import jfx.incubator.scene.control.richtext.SyntaxDecorator;
import jfx.incubator.scene.control.richtext.TextPos;
import jfx.incubator.scene.control.richtext.model.CodeTextModel;
import jfx.incubator.scene.control.richtext.model.RichParagraph;
import org.jspecify.annotations.NullMarked;

@NullMarked
final class PreviewLayoutSyntaxDecorator implements SyntaxDecorator {
    // The patterns are adapted from Carlos Martins's RichTextFX XML editor example.
    // https://github.com/FXMisc/RichTextFX/blob/master/richtextfx-demos/README.md#xml-editor
    // BSD-2-Clause: https://github.com/FXMisc/RichTextFX/blob/master/LICENSE
    private static final Pattern XML_TAG = Pattern.compile("(?<open></?\\h*)(?<name>\\w+)(?<attributes>[^<>]*)(?<close>\\h*/?>)"
            + "|(?<comment><!--[^<>]+-->)");
    private static final Pattern XML_ATTRIBUTE = Pattern.compile("(?<name>\\w+\\h*)(?<equals>=)(?<value>\\h*\"[^\"]+\")");

    private int[] paragraphOffsets = new int[0];
    private List<Highlight> highlights = List.of();

    @Override
    public RichParagraph createRichParagraph(CodeTextModel model, int index) {
        RichParagraph.Builder paragraph = RichParagraph.builder();
        if (index >= paragraphOffsets.length) {
            return paragraph.build();
        }

        String text = model.getPlainText(index);
        int paragraphStart = paragraphOffsets[index];
        int paragraphEnd = paragraphStart + text.length();
        int offset = 0;
        for (Highlight highlight : highlights) {
            if (highlight.end() <= paragraphStart) {
                continue;
            }
            if (highlight.start() >= paragraphEnd) {
                break;
            }
            int start = Math.max(0, highlight.start() - paragraphStart);
            int end = Math.min(text.length(), highlight.end() - paragraphStart);
            if (offset < start) {
                paragraph.addSegment(text.substring(offset, start));
            }
            paragraph.addWithStyleNames(text.substring(start, end), highlight.styleClass());
            offset = end;
        }
        if (offset < text.length()) {
            paragraph.addSegment(text.substring(offset));
        }
        return paragraph.build();
    }

    @Override
    public void handleChange(CodeTextModel model, TextPos start, TextPos end, int charsTop, int linesAdded, int charsBottom) {
        // Comments and tags can span paragraphs, so parse the layout as a whole.
        StringBuilder text = new StringBuilder();
        paragraphOffsets = new int[model.size()];
        for (int index = 0; index < paragraphOffsets.length; index++) {
            if (index > 0) {
                text.append('\n');
            }
            paragraphOffsets[index] = text.length();
            text.append(model.getPlainText(index));
        }
        highlights = findHighlights(text);
    }

    private static List<Highlight> findHighlights(CharSequence text) {
        List<Highlight> highlights = new ArrayList<>();
        Matcher tags = XML_TAG.matcher(text);
        Matcher attributes = XML_ATTRIBUTE.matcher(text);
        while (tags.find()) {
            if (tags.start("comment") >= 0) {
                highlights.add(new Highlight(tags.start(), tags.end(), "comment"));
                continue;
            }

            highlights.add(new Highlight(tags.start("open"), tags.end("open"), "tagmark"));
            highlights.add(new Highlight(tags.start("name"), tags.end("name"), "anytag"));
            attributes.region(tags.start("attributes"), tags.end("attributes"));
            while (attributes.find()) {
                highlights.add(new Highlight(attributes.start("name"), attributes.end("name"), "attribute"));
                highlights.add(new Highlight(attributes.start("equals"), attributes.end("equals"), "tagmark"));
                highlights.add(new Highlight(attributes.start("value"), attributes.end("value"), "avalue"));
            }
            highlights.add(new Highlight(tags.start("close"), tags.end("close"), "tagmark"));
        }
        return highlights;
    }

    private record Highlight(int start, int end, String styleClass) {
    }
}
