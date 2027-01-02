package org.jabref.gui.mergeentries.multiwaymerge;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

import javafx.scene.text.Text;

import com.github.difflib.DiffUtils;
import com.github.difflib.patch.AbstractDelta;

public class DiffHighlighting {

    public enum DiffKind {
        UNCHANGED,
        ADDED,
        REMOVED,
        CHANGED
    }

    public record DiffSegment(String text, DiffKind kind) {
    }

    private DiffHighlighting() {
    }

    public static List<String> split(String input, String separator) {
        if (input.isEmpty()) {
            return List.of();
        }
        if (separator.isEmpty()) {
            return Arrays.asList(input.split(""));
        }
        return Arrays.asList(input.split(Pattern.quote(separator), -1));
    }

    public static List<AbstractDelta<String>> computeDeltas(List<String> baseTokens, List<String> modifiedTokens) {
        return DiffUtils.diff(baseTokens, modifiedTokens).getDeltas();
    }

    public static List<DiffSegment> computeDiffSegments(String baseString, String modifiedString, String separator) {
        if (baseString.isEmpty() && modifiedString.isEmpty()) {
            return List.of();
        }
        if (baseString.isEmpty()) {
            return List.of(new DiffSegment(modifiedString, DiffKind.ADDED));
        }
        if (modifiedString.isEmpty()) {
            return List.of(new DiffSegment(baseString, DiffKind.REMOVED));
        }

        List<String> baseTokens = split(baseString, separator);
        List<String> modifiedTokens = split(modifiedString, separator);
        List<AbstractDelta<String>> deltaList = computeDeltas(baseTokens, modifiedTokens);

        List<DiffSegment> result = new ArrayList<>();
        int basePosition = 0;
        for (AbstractDelta<String> delta : deltaList) {
            int startPos = delta.getSource().getPosition();
            while (basePosition < startPos) {
                result.add(new DiffSegment(baseTokens.get(basePosition), DiffKind.UNCHANGED));
                basePosition++;
            }

            List<String> sourceLines = delta.getSource().getLines();
            List<String> targetLines = delta.getTarget().getLines();
            switch (delta.getType()) {
                case CHANGE -> {
                    for (String line : sourceLines) {
                        result.add(new DiffSegment(line, DiffKind.REMOVED));
                    }
                    result.add(new DiffSegment(String.join(separator, targetLines), DiffKind.ADDED));
                    basePosition += sourceLines.size();
                }
                case DELETE -> {
                    for (String line : sourceLines) {
                        result.add(new DiffSegment(line, DiffKind.REMOVED));
                    }
                    basePosition += sourceLines.size();
                }
                case INSERT ->
                        result.add(new DiffSegment(String.join(separator, targetLines), DiffKind.ADDED));
                default -> {
                    // no-op
                }
            }
        }

        while (basePosition < baseTokens.size()) {
            result.add(new DiffSegment(baseTokens.get(basePosition), DiffKind.UNCHANGED));
            basePosition++;
        }

        if (!separator.isEmpty()) {
            for (int i = 0; i < result.size() - 1; i++) {
                DiffSegment segment = result.get(i);
                DiffSegment next = result.get(i + 1);
                if (i == result.size() - 2 && next.text().isEmpty() && next.kind() != DiffKind.UNCHANGED) {
                    result.set(i + 1, new DiffSegment(separator, next.kind()));
                } else {
                    result.set(i, new DiffSegment(segment.text() + separator, segment.kind()));
                }
            }
        }

        return result;
    }

    public static List<Text> generateDiffHighlighting(String baseString, String modifiedString, String separator) {
        return computeDiffSegments(baseString, modifiedString, separator).stream()
                                                                         .map(DiffHighlighting::toText)
                                                                         .toList();
    }

    private static Text toText(DiffSegment segment) {
        return switch (segment.kind()) {
            case UNCHANGED ->
                    forUnchanged(segment.text());
            case ADDED ->
                    forAdded(segment.text());
            case REMOVED ->
                    forRemoved(segment.text());
            case CHANGED ->
                    forChanged(segment.text());
        };
    }

    public static Text forChanged(String text) {
        Text node = new Text(text);
        node.getStyleClass().add("text-changed");
        return node;
    }

    public static Text forUnchanged(String text) {
        Text node = new Text(text);
        node.getStyleClass().add("text-unchanged");
        return node;
    }

    public static Text forAdded(String text) {
        Text node = new Text(text);
        node.getStyleClass().add("text-added");
        return node;
    }

    public static Text forRemoved(String text) {
        Text node = new Text(text);
        node.getStyleClass().add("text-removed");
        return node;
    }
}
