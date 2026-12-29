package org.jabref.gui.mergeentries.multiwaymerge;

import java.util.List;
import java.util.Optional;

import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToolBar;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.testutils.JavaFxTest;
import org.jabref.logic.l10n.Language;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.CurrentThreadTaskExecutor;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.StandardField;

import org.junit.jupiter.api.Test;
import org.mockito.Answers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

class MultiMergeEntriesViewTest extends JavaFxTest {

    private MultiMergeEntriesView dialog;

    @Override
    public void start(Stage stage) {
        Localization.setLanguage(Language.ENGLISH);
        GuiPreferences preferences = mock(GuiPreferences.class, Answers.RETURNS_DEEP_STUBS);
        dialog = new MultiMergeEntriesView(preferences, new CurrentThreadTaskExecutor());
        dialog.getDialogPane().getScene().getStylesheets().add(
                MultiMergeEntriesView.class.getResource("/org/jabref/gui/theme/internal/jabref-base.css").toExternalForm());
        dialog.show();
    }

    @Test
    void emptyCellOfEarlierSourceDoesNotClearFieldFromLaterSource() {
        interact(() -> {
            dialog.addSource("A", new BibEntry().withField(StandardField.TITLE, "Title"));
            dialog.addSource("B", new BibEntry().withField(StandardField.TITLE, "Title").withField(StandardField.YEAR, "2026"));
        });

        BibEntry merged = dialog.getResultConverter().call(ButtonType.OK);

        assertEquals(Optional.of("2026"), merged.getField(StandardField.YEAR));
    }

    @Test
    void fieldSetOnMergedEntryAfterClosingIsKept() {
        interact(() -> dialog.addSource("A", new BibEntry().withField(StandardField.TITLE, "Title")));
        BibEntry merged = dialog.getResultConverter().call(ButtonType.OK);

        interact(() -> merged.setField(StandardField.FILE, ":paper.pdf:PDF"));

        assertEquals(Optional.of(":paper.pdf:PDF"), merged.getField(StandardField.FILE));
    }

    @Test
    void appliesUnifiedMergeStyleClassesAndRowParity() {
        interact(() -> {
            dialog.addSource("A", new BibEntry()
                    .withField(StandardField.TITLE, "Title A")
                    .withField(StandardField.YEAR, "2026"));
            dialog.addSource("B", new BibEntry()
                    .withField(StandardField.TITLE, "Title B")
                    .withField(StandardField.YEAR, "2025"));
        });

        Node toolbar = dialog.getDialogPane().lookup(".merge-toolbox");
        assertInstanceOf(ToolBar.class, toolbar);

        Node failedLabel = dialog.getDialogPane().lookup("#failedSuppliers");
        assertInstanceOf(Label.class, failedLabel);
        assertFalse(failedLabel.isVisible());
        assertFalse(failedLabel.isManaged());

        SplitPane splitPane = (SplitPane) dialog.getDialogPane().lookup(".split-pane");
        assertNotNull(splitPane);
        assertEquals(3, splitPane.getItems().size());

        VBox leftColumn = (VBox) splitPane.getItems().getFirst();
        VBox centerColumn = (VBox) splitPane.getItems().get(1);
        VBox rightColumn = (VBox) splitPane.getItems().get(2);

        assertTrue(leftColumn.getChildren().getFirst().getStyleClass().contains("merge-header-cell"));
        assertTrue(rightColumn.getChildren().getFirst().getStyleClass().contains("merge-header-cell"));

        ScrollPane topScrollPane = (ScrollPane) centerColumn.getChildren().getFirst();
        assertTrue(topScrollPane.getStyleClass().contains("merge-header"));
        HBox supplierHeader = (HBox) topScrollPane.getContent();
        assertEquals(2, supplierHeader.getChildren().size());
        for (Node header : supplierHeader.getChildren()) {
            assertInstanceOf(ToggleButton.class, header);
            assertTrue(header.getStyleClass().contains("merge-header-cell"));
            assertFalse(header.getStyleClass().contains("toggle-button"));
        }

        // Wait for Cell's runInJavaFXThread initialization before inspecting cell nodes
        interact(() -> {
        });

        VBox fieldHeader = (VBox) ((ScrollPane) leftColumn.getChildren().get(1)).getContent();
        VBox fieldEditor = (VBox) ((ScrollPane) rightColumn.getChildren().get(1)).getContent();
        GridPane optionsGrid = (GridPane) ((ScrollPane) centerColumn.getChildren().get(1)).getContent();
        PseudoClass odd = PseudoClass.getPseudoClass("odd");
        PseudoClass even = PseudoClass.getPseudoClass("even");

        assertEquals(2, fieldHeader.getChildren().size());
        assertEquals(2, fieldEditor.getChildren().size());

        List<Node> headerRows = fieldHeader.getChildren();
        assertTrue(headerRows.getFirst().getStyleClass().containsAll(List.of("field-cell", "field-name")));
        assertTrue(headerRows.getFirst().getPseudoClassStates().contains(even));
        assertTrue(headerRows.get(1).getPseudoClassStates().contains(odd));

        List<Node> editorRows = fieldEditor.getChildren();
        assertTrue(editorRows.getFirst().getStyleClass().containsAll(List.of("field-cell", "merged-field")));
        assertTrue(editorRows.getFirst().getPseudoClassStates().contains(even));
        assertTrue(editorRows.get(1).getPseudoClassStates().contains(odd));

        Node firstCell = optionsGrid.getChildren().stream()
                                    .filter(HBox.class::isInstance)
                                    .findFirst()
                                    .orElse(null);
        assertNotNull(firstCell);
        assertTrue(firstCell.getStyleClass().containsAll(List.of("field-cell", "merge-field-value")));
        ToggleButton selectionButton = (ToggleButton) ((HBox) firstCell).getChildren().getFirst();
        assertTrue(selectionButton.getStyleClass().contains("selection-box"));
        assertFalse(selectionButton.getStyleClass().contains("toggle-button"));
        assertEquals(Pos.TOP_LEFT, ((HBox) headerRows.getFirst()).getAlignment());

        HBox textWrapper = assertInstanceOf(HBox.class, selectionButton.getGraphic());
        assertFalse(textWrapper.isFillHeight());
        assertEquals(Pos.CENTER_LEFT, textWrapper.getAlignment());
        assertInstanceOf(DiffHighlightingEllipsingTextFlow.class, selectionButton.getUserData());

        interact(() -> {
            dialog.getDialogPane().applyCss();
            dialog.getDialogPane().layout();

            Node btnText = (Node) selectionButton.getUserData();
            double expectedCenterY = (textWrapper.getHeight() - btnText.getLayoutBounds().getHeight()) / 2.0;
            assertEquals(expectedCenterY, btnText.getLayoutY(), 1.0);

            ToggleButton hdr = (ToggleButton) supplierHeader.getChildren().getFirst();
            double unfocusedHeaderHeight = hdr.getHeight();
            double unfocusedTopHeight = topScrollPane.getHeight();
            hdr.requestFocus();
            dialog.getDialogPane().applyCss();
            dialog.getDialogPane().layout();
            assertEquals(unfocusedHeaderHeight, hdr.getHeight(), 0.01);
            assertEquals(unfocusedTopHeight, topScrollPane.getHeight(), 0.01);
        });
    }
}
