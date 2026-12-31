package org.jabref.gui.mergeentries.multiwaymerge;

import java.util.List;
import java.util.Optional;

import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToolBar;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.stage.Stage;

import org.jabref.gui.mergeentries.DiffMode;
import org.jabref.gui.mergeentries.MergeGridView;
import org.jabref.gui.mergeentries.threewaymerge.cell.FieldNameCell;
import org.jabref.gui.mergeentries.threewaymerge.cell.FieldValueCell;
import org.jabref.gui.mergeentries.threewaymerge.cell.MergedFieldCell;
import org.jabref.gui.mergeentries.threewaymerge.diffhighlighter.DiffTextArea;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.testutils.JavaFxTest;
import org.jabref.logic.l10n.Language;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.CurrentThreadTaskExecutor;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.StandardField;

import jfx.incubator.scene.control.richtext.RichTextArea;
import jfx.incubator.scene.control.richtext.TextPos;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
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

        MergeGridView mergeGrid = assertInstanceOf(MergeGridView.class, dialog.getDialogPane().lookup("#mergeGridView"));
        assertEquals(2, mergeGrid.getSourceColumnCount());
        assertTrue(mergeGrid.getHeaderGrid().getStyleClass().contains("merge-header"));
        assertTrue(mergeGrid.getMergedHeader().getStyleClass().contains("merge-header-cell"));

        for (Node header : mergeGrid.getSourceHeaders()) {
            assertInstanceOf(ToggleButton.class, header);
            assertTrue(header.getStyleClass().contains("merge-header-cell"));
            assertFalse(header.getStyleClass().contains("toggle-button"));
        }

        GridPane bodyGrid = mergeGrid.getBodyGrid();
        PseudoClass odd = PseudoClass.getPseudoClass("odd");
        PseudoClass even = PseudoClass.getPseudoClass("even");

        List<FieldNameCell> fieldNames = bodyGrid.getChildren().stream()
                                                 .filter(FieldNameCell.class::isInstance)
                                                 .map(FieldNameCell.class::cast)
                                                 .toList();
        assertEquals(2, fieldNames.size());
        assertTrue(fieldNames.getFirst().getStyleClass().containsAll(List.of("field-cell", "field-name")));
        assertTrue(fieldNames.getFirst().getPseudoClassStates().contains(even));
        assertTrue(fieldNames.get(1).getPseudoClassStates().contains(odd));
        assertEquals(Pos.CENTER_LEFT, fieldNames.getFirst().getAlignment());

        List<MergedFieldCell> mergedCells = bodyGrid.getChildren().stream()
                                                    .filter(MergedFieldCell.class::isInstance)
                                                    .map(MergedFieldCell.class::cast)
                                                    .toList();
        assertEquals(2, mergedCells.size());
        assertTrue(mergedCells.getFirst().getStyleClass().containsAll(List.of("field-cell", "merged-field")));
        assertTrue(mergedCells.getFirst().getPseudoClassStates().contains(even));
        assertTrue(mergedCells.get(1).getPseudoClassStates().contains(odd));

        FieldValueCell firstSource = bodyGrid.getChildren().stream()
                                             .filter(FieldValueCell.class::isInstance)
                                             .map(FieldValueCell.class::cast)
                                             .findFirst()
                                             .orElseThrow();
        assertTrue(firstSource.getStyleClass().containsAll(List.of("field-cell", "merge-field-value")));
        HBox selectionBox = assertInstanceOf(HBox.class, firstSource.getChildren().getFirst());
        assertTrue(selectionBox.getStyleClass().contains(FieldValueCell.SELECTION_BOX_STYLE_CLASS));
        assertNotNull(firstSource.getDiffTextArea());

        interact(() -> {
            dialog.getDialogPane().applyCss();
            dialog.getDialogPane().layout();

            DiffTextArea diffTextArea = firstSource.getDiffTextArea();
            assertTrue(diffTextArea.getLayoutBounds().getHeight() > 0, "Source text must have positive height");
            assertTrue(diffTextArea.getLayoutBounds().getWidth() > 0, "Source text must have positive width");
            assertFalse(diffTextArea.getText().isEmpty(), "Source text must render content");

            ToggleButton hdr = (ToggleButton) mergeGrid.getSourceHeader(0);
            double unfocusedHeaderHeight = hdr.getHeight();
            double unfocusedHeaderGridHeight = mergeGrid.getHeaderScrollPane().getHeight();
            hdr.requestFocus();
            dialog.getDialogPane().applyCss();
            dialog.getDialogPane().layout();
            assertEquals(unfocusedHeaderHeight, hdr.getHeight(), 0.01);
            assertEquals(unfocusedHeaderGridHeight, mergeGrid.getHeaderScrollPane().getHeight(), 0.01);
        });
    }

    @ParameterizedTest
    @EnumSource(value = DiffMode.class, names = {"PLAIN", "WORD", "CHARACTER"})
    @SuppressWarnings("unchecked")
    void sourceValuesAreVisibleOnOpenInAllDiffModes(DiffMode mode) {
        interact(() -> {
            ComboBox<DiffMode> diffModeCombo = (ComboBox<DiffMode>) dialog.getDialogPane().lookup("#diffMode");
            diffModeCombo.setValue(mode);
            dialog.addSource("A", new BibEntry().withField(StandardField.TITLE, "Title A"));
            dialog.addSource("B", new BibEntry().withField(StandardField.TITLE, "Title B"));
        });

        interact(() -> {
            dialog.getDialogPane().applyCss();
            dialog.getDialogPane().layout();

            MergeGridView mergeGrid = (MergeGridView) dialog.getDialogPane().lookup("#mergeGridView");
            List<FieldValueCell> cells = mergeGrid.getBodyGrid().getChildren().stream()
                                                  .filter(FieldValueCell.class::isInstance)
                                                  .map(FieldValueCell.class::cast)
                                                  .toList();
            assertEquals(2, cells.size());
            for (FieldValueCell cell : cells) {
                DiffTextArea area = cell.getDiffTextArea();
                assertTrue(area.getLayoutBounds().getHeight() > 0, "Expected visible text height for mode " + mode);
                assertTrue(area.getLayoutBounds().getWidth() > 0, "Expected visible text width for mode " + mode);
                assertFalse(area.getText().isEmpty(), "Expected rendered text content for mode " + mode);
            }
        });
    }

    @Test
    @SuppressWarnings("unchecked")
    void emptySourceCellShowsNoRemovedDiffText() {
        interact(() -> {
            ComboBox<DiffMode> diffModeCombo = (ComboBox<DiffMode>) dialog.getDialogPane().lookup("#diffMode");
            diffModeCombo.setValue(DiffMode.WORD);
            dialog.addSource("A", new BibEntry().withField(StandardField.TITLE, "Title A"));
            dialog.addSource("B", new BibEntry().withField(StandardField.TITLE, "Title B").withField(StandardField.YEAR, "2026"));
        });

        interact(() -> {
            dialog.getDialogPane().applyCss();
            dialog.getDialogPane().layout();

            MergeGridView mergeGrid = (MergeGridView) dialog.getDialogPane().lookup("#mergeGridView");
            List<FieldValueCell> emptyCells = mergeGrid.getBodyGrid().getChildren().stream()
                                                       .filter(FieldValueCell.class::isInstance)
                                                       .map(FieldValueCell.class::cast)
                                                       .filter(cell -> cell.getText().isEmpty())
                                                       .toList();
            assertEquals(1, emptyCells.size());
            assertEquals("", emptyCells.getFirst().getDiffTextArea().getText(),
                    "Empty source cell must not render removed diff tokens");
        });
    }

    @Test
    @SuppressWarnings("unchecked")
    void clearedMergedFieldHighlightsNonEmptySourceAsAdded() {
        interact(() -> {
            ComboBox<DiffMode> diffModeCombo = (ComboBox<DiffMode>) dialog.getDialogPane().lookup("#diffMode");
            diffModeCombo.setValue(DiffMode.WORD);
            dialog.addSource("A", new BibEntry().withField(StandardField.TITLE, "Title A"));
        });

        interact(() -> {
            MergeGridView mergeGrid = (MergeGridView) dialog.getDialogPane().lookup("#mergeGridView");
            MergedFieldCell mergedCell = mergeGrid.getBodyGrid().getChildren().stream()
                                                  .filter(MergedFieldCell.class::isInstance)
                                                  .map(MergedFieldCell.class::cast)
                                                  .findFirst()
                                                  .orElseThrow();
            mergedCell.setText("");

            dialog.getDialogPane().applyCss();
            dialog.getDialogPane().layout();

            FieldValueCell sourceCell = mergeGrid.getBodyGrid().getChildren().stream()
                                                 .filter(FieldValueCell.class::isInstance)
                                                 .map(FieldValueCell.class::cast)
                                                 .findFirst()
                                                 .orElseThrow();
            assertEquals(DiffTextArea.ADDITION, sourceCell.getDiffTextArea().getStyleAttributeMap(TextPos.ofLeading(0, 0), false),
                    "Non-empty source cell must highlight as added when merged field is cleared");
        });
    }

    @Test
    void singleLineMergedFieldReplacesLineBreaksWithSpaceInEditorAndMergedEntry() {
        interact(() -> dialog.addSource("A", new BibEntry().withField(StandardField.DOI, "10.1000/src\nline2")));

        interact(() -> {
            MergeGridView mergeGrid = (MergeGridView) dialog.getDialogPane().lookup("#mergeGridView");
            MergedFieldCell doiCell = mergeGrid.getBodyGrid().getChildren().stream()
                                               .filter(MergedFieldCell.class::isInstance)
                                               .map(MergedFieldCell.class::cast)
                                               .findFirst()
                                               .orElseThrow();
            BibEntry merged = dialog.getResultConverter().call(ButtonType.OK);
            assertEquals("10.1000/src line2", doiCell.getText());
            assertEquals(Optional.of("10.1000/src line2"), merged.getField(StandardField.DOI));

            doiCell.setText("10.1000/abc\r\n\nline2");
            assertEquals("10.1000/abc line2", doiCell.getText());
            assertEquals(Optional.of("10.1000/abc line2"), merged.getField(StandardField.DOI));
        });
    }

    @Test
    void pastingLineBreakInSingleLineMergedFieldPreservesCaret() {
        interact(() -> dialog.addSource("A", new BibEntry().withField(StandardField.DOI, "start end")));

        interact(() -> {
            MergeGridView mergeGrid = (MergeGridView) dialog.getDialogPane().lookup("#mergeGridView");
            MergedFieldCell doiCell = mergeGrid.getBodyGrid().getChildren().stream()
                                               .filter(MergedFieldCell.class::isInstance)
                                               .map(MergedFieldCell.class::cast)
                                               .findFirst()
                                               .orElseThrow();
            RichTextArea editor = (RichTextArea) doiCell.getChildren().getFirst();
            TextPos insertPos = TextPos.ofLeading(0, 6);
            editor.select(insertPos);

            ClipboardContent content = new ClipboardContent();
            content.putString("new\nword ");
            Clipboard.getSystemClipboard().setContent(content);
            editor.paste();

            BibEntry merged = dialog.getResultConverter().call(ButtonType.OK);
            assertEquals("start new word end", doiCell.getText());
            assertEquals(Optional.of("start new word end"), merged.getField(StandardField.DOI));
            assertEquals(0, editor.getCaretPosition().index());
            assertEquals(15, editor.getCaretPosition().offset());
        });
    }

    @Test
    void tabKeyInSingleLineMergedFieldDoesNotInsertTabOrClearSelection() {
        interact(() -> dialog.addSource("A", new BibEntry().withField(StandardField.DOI, "10.1000/abc")));

        interact(() -> {
            MergeGridView mergeGrid = (MergeGridView) dialog.getDialogPane().lookup("#mergeGridView");
            FieldValueCell sourceCell = mergeGrid.getBodyGrid().getChildren().stream()
                                                 .filter(FieldValueCell.class::isInstance)
                                                 .map(FieldValueCell.class::cast)
                                                 .findFirst()
                                                 .orElseThrow();
            MergedFieldCell doiCell = mergeGrid.getBodyGrid().getChildren().stream()
                                               .filter(MergedFieldCell.class::isInstance)
                                               .map(MergedFieldCell.class::cast)
                                               .findFirst()
                                               .orElseThrow();
            RichTextArea editor = (RichTextArea) doiCell.getChildren().getFirst();
            editor.requestFocus();
            editor.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "\t", "\t", KeyCode.TAB, false, false, false, false));

            assertTrue(sourceCell.isSelected(), "Tab navigation must not clear the selected source cell");
            assertFalse(doiCell.getText().contains("\t"), "Single-line merged field must not insert a tab character");
        });
    }
}
