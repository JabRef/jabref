package org.jabref.gui.preferences.preview;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.text.Text;

import org.jabref.gui.testutils.JavaFxExtension;

import jfx.incubator.scene.control.richtext.CodeArea;
import jfx.incubator.scene.control.richtext.TextPos;
import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import static org.junit.jupiter.api.Assertions.assertEquals;

@NullMarked
@ExtendWith(JavaFxExtension.class)
class PreviewLayoutSyntaxDecoratorTest {
    @Test
    void highlightsTagsAttributesAndMultilineCommentsAfterEditing() {
        JavaFxExtension.invokeAndWait(() -> {
            CodeArea area = new CodeArea();
            area.setSyntaxDecorator(new PreviewLayoutSyntaxDecorator());
            area.setText("""
                    <!-- first
                    second -->
                    <div class="value">Title</div>
                    """);
            StackPane root = new StackPane(area);
            Scene scene = new Scene(root, 400, 260);
            String stylesheet = """
                    .comment { -fx-fill: #385438; }
                    .anytag { -fx-fill: #284567; }
                    .attribute { -fx-fill: #814655; }
                    .avalue { -fx-fill: #625135; }
                    """;
            scene.getStylesheets().add("data:text/css;base64," + Base64.getEncoder().encodeToString(stylesheet.getBytes(StandardCharsets.UTF_8)));
            root.applyCss();
            root.layout();

            assertEquals(List.of("<!-- first", "second -->"), textWithColor(area, Color.web("#385438")));
            assertEquals(List.of("div", "div"), textWithColor(area, Color.web("#284567")));
            assertEquals(List.of("class"), textWithColor(area, Color.web("#814655")));
            assertEquals(List.of("\"value\""), textWithColor(area, Color.web("#625135")));

            area.replaceText(TextPos.ZERO, TextPos.ofLeading(0, 4), "");
            root.layout();

            assertEquals(List.of(), textWithColor(area, Color.web("#385438")));
            assertEquals(List.of("div", "div"), textWithColor(area, Color.web("#284567")));
        });
    }

    private static List<String> textWithColor(CodeArea area, Color color) {
        return area.lookupAll("*").stream()
                   .filter(Text.class::isInstance)
                   .map(Text.class::cast)
                   .filter(text -> color.equals(text.getFill()))
                   .map(Text::getText)
                   .sorted()
                   .toList();
    }
}
