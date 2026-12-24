package org.jabref.gui.theme;

import java.util.ArrayList;
import java.util.List;

import javafx.application.ColorScheme;
import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.Path;
import javafx.scene.text.Text;
import javafx.stage.Stage;

import org.jabref.gui.clipboard.ClipBoardManager;
import org.jabref.gui.testutils.JavaFxTest;
import org.jabref.gui.util.component.MarkdownTextFlow;

import com.airhacks.afterburner.injection.Injector;
import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

@NullMarked
@ResourceLock("Localization.lang")
class TextFlowHighlightThemeTest extends JavaFxTest {
    private StackPane root;
    private MarkdownTextFlow flow;
    private Text mergeAddition;
    private Text mergeDeletion;
    private Text mergeUpdate;
    private Text mergePlainText;
    private Text mergePlainDiffText;
    private Text nonMergeAddition;
    private Text nonMergeDeletion;
    private Text nonMergeUpdate;

    @Override
    public void start(Stage stage) {
        Injector.setModelOrService(ClipBoardManager.class, mock(ClipBoardManager.class));
        root = new StackPane();
        flow = new MarkdownTextFlow(root);
        flow.setMarkdown("Chocolate and **chocolate**");
        root.getChildren().add(flow);

        StackPane threeWayMerge = new StackPane();
        threeWayMerge.getStyleClass().add("three-way-merge");
        StackPane richTextArea = new StackPane();
        richTextArea.getStyleClass().add("rich-text-area");
        StackPane diffTextArea = new StackPane();
        diffTextArea.getStyleClass().add("diff-text-area");
        mergeAddition = textWithStyleClass("text-highlight-3");
        mergeDeletion = textWithStyleClass("text-highlight-1");
        mergeUpdate = textWithStyleClass("text-highlight-2");
        mergePlainDiffText = new Text("Unhighlighted diff text");
        mergePlainText = new Text("Unhighlighted text");
        diffTextArea.getChildren().addAll(mergeAddition, mergeDeletion, mergeUpdate, mergePlainDiffText);
        richTextArea.getChildren().addAll(diffTextArea, mergePlainText);
        threeWayMerge.getChildren().add(richTextArea);

        StackPane nonMergeDiffTextArea = new StackPane();
        nonMergeDiffTextArea.getStyleClass().add("diff-text-area");
        nonMergeAddition = textWithStyleClass("text-highlight-3");
        nonMergeDeletion = textWithStyleClass("text-highlight-1");
        nonMergeUpdate = textWithStyleClass("text-highlight-2");
        nonMergeDiffTextArea.getChildren().addAll(nonMergeAddition, nonMergeDeletion, nonMergeUpdate);
        root.getChildren().addAll(threeWayMerge, nonMergeDiffTextArea);

        stage.setScene(new Scene(root, 400, 200));
        stage.show();
    }

    private static Text textWithStyleClass(String styleClass) {
        Text text = new Text("Highlighted text");
        text.getStyleClass().add(styleClass);
        return text;
    }

    @ParameterizedTest
    @EnumSource(ThemePreset.class)
    void highlightsFollowThemeWhenSwitchingColorSchemes(ThemePreset theme) {
        interact(() -> {
            List<String> stylesheets = new ArrayList<>();
            theme.getParent().ifPresent(parent -> stylesheets.add(parent.getStyleSheet().getSceneStylesheetLocation()));
            stylesheets.add(theme.getStyleSheet().getSceneStylesheetLocation());
            stylesheets.add(ThemeManager.JABREF_BASE_STYLE_SHEET.getSceneStylesheetLocation());
            root.getScene().getStylesheets().setAll(stylesheets);

            Path accent = new Path();
            accent.getStyleClass().add("text-accent");
            accent.setManaged(false);
            root.getChildren().add(accent);

            for (ColorScheme scheme : List.of(ColorScheme.LIGHT, ColorScheme.DARK, ColorScheme.LIGHT)) {
                root.getScene().getPreferences().setColorScheme(scheme);
                root.applyCss();
                root.layout();

                assertEquals(nonMergeAddition.getFill(), mergeAddition.getFill());
                assertEquals(nonMergeDeletion.getFill(), mergeDeletion.getFill());
                assertEquals(nonMergeUpdate.getFill(), mergeUpdate.getFill());
                assertEquals(mergePlainText.getFill(), mergePlainDiffText.getFill());
                assertNotEquals(mergePlainText.getFill(), mergeAddition.getFill());
                assertNotEquals(mergePlainText.getFill(), mergeDeletion.getFill());
                assertNotEquals(mergePlainText.getFill(), mergeUpdate.getFill());

                assertEquals(2, flow.highlightOccurrences("chocolate", 0));
                flow.selectAll();
                root.applyCss();

                Path current = (Path) flow.getCurrentOccurrence().orElseThrow();
                Path selection = (Path) root.lookup(".text-selection-highlight");
                Path other = (Path) root.lookupAll(".text-search-highlight").stream()
                                        .filter(node -> !node.getStyleClass().contains("current"))
                                        .findFirst().orElseThrow();
                assertEquals(accent.getFill(), current.getStroke());
                assertEquals(selection.getFill(), current.getFill());
                assertNotEquals(other.getFill(), current.getFill());
                assertEquals(1.5, current.getStrokeWidth());
                assertTrue(current.getViewOrder() > selection.getViewOrder());
                assertTrue(selection.getViewOrder() > flow.getViewOrder());
                flow.clearSelection();
            }
        });
    }
}
