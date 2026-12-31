package org.jabref.gui.mergeentries.multiwaymerge;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

import javafx.scene.text.Text;

import com.github.difflib.DiffUtils;
import com.github.difflib.patch.AbstractDelta;

public class DiffHighlighting {

    private DiffHighlighting() {
    }

    public static List<Text> generateDiffHighlighting(String baseString, String modifiedString, String separator) {
        Objects.requireNonNull(baseString, "baseString must not be null");
        Objects.requireNonNull(modifiedString, "modifiedString must not be null");
        Objects.requireNonNull(separator, "separator must not be null");

        if (baseString.isEmpty() && modifiedString.isEmpty()) {
            return List.of();
        }
        if (baseString.isEmpty()) {
            return List.of(forAdded(modifiedString));
        }
        if (modifiedString.isEmpty()) {
            return List.of(forRemoved(baseString));
        }

        List<String> baseTokens = split(baseString, separator);
        List<String> modifiedTokens = split(modifiedString, separator);
        List<AbstractDelta<String>> deltaList = DiffUtils.diff(baseTokens, modifiedTokens).getDeltas();

        List<Text> result = new ArrayList<>();
        int basePosition = 0;
        for (AbstractDelta<String> delta : deltaList) {
            int startPos = delta.getSource().getPosition();
            while (basePosition < startPos) {
                result.add(forUnchanged(baseTokens.get(basePosition)));
                basePosition++;
            }

            List<String> sourceLines = delta.getSource().getLines();
            List<String> targetLines = delta.getTarget().getLines();
            switch (delta.getType()) {
                case CHANGE -> {
                    for (String line : sourceLines) {
                        result.add(forRemoved(line));
                    }
                    result.add(forAdded(String.join(separator, targetLines)));
                    basePosition += sourceLines.size();
                }
                case DELETE -> {
                    for (String line : sourceLines) {
                        result.add(forRemoved(line));
                    }
                    basePosition += sourceLines.size();
                }
                case INSERT ->
                        result.add(forAdded(String.join(separator, targetLines)));
                default -> {
                    // no-op
                }
            }
        }

        while (basePosition < baseTokens.size()) {
            result.add(forUnchanged(baseTokens.get(basePosition)));
            basePosition++;
        }

        if (!separator.isEmpty()) {
            for (int i = 0; i < result.size() - 1; i++) {
                Text node = result.get(i);
                Text next = result.get(i + 1);
                if (i == result.size() - 2 && next.getText().isEmpty() && !next.getStyleClass().contains("text-unchanged")) {
                    next.setText(separator);
                } else {
                    node.setText(node.getText() + separator);
                }
            }
        }

        return result;
    }

    private static List<String> split(String input, String separator) {
        if (separator.isEmpty()) {
            return Arrays.asList(input.split(""));
        }
        return Arrays.asList(input.split(Pattern.quote(separator), -1));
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
