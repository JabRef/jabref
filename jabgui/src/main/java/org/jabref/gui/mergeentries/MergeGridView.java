package org.jabref.gui.mergeentries;

import javafx.beans.value.ObservableDoubleValue;
import javafx.scene.Node;
import javafx.scene.control.Control;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.RowConstraints;

import org.jabref.gui.mergeentries.threewaymerge.cell.FieldNameCell;
import org.jabref.gui.mergeentries.threewaymerge.cell.HeaderCell;
import org.jabref.gui.mergeentries.threewaymerge.cell.MergedFieldCell;
import org.jabref.gui.mergeentries.threewaymerge.cell.ThreeWayMergeCell;

/// Shared N-column layout and cell helpers used by both two-entry and multi-entry merge views.
public final class MergeGridView {
    public static final int FIELD_NAME_COLUMN_WIDTH = 150;
    public static final int ENTRY_COLUMN_MIN_WIDTH = 250;
    public static final int ENTRY_COLUMN_PREF_WIDTH = 256;

    private MergeGridView() {
    }

    public static ColumnConstraints createFieldNameColumnConstraints() {
        ColumnConstraints constraints = new ColumnConstraints(FIELD_NAME_COLUMN_WIDTH);
        constraints.setHgrow(Priority.NEVER);
        return constraints;
    }

    public static ColumnConstraints createEntryColumnConstraints() {
        ColumnConstraints constraints = new ColumnConstraints(ENTRY_COLUMN_MIN_WIDTH, ENTRY_COLUMN_PREF_WIDTH, Double.MAX_VALUE);
        constraints.setHgrow(Priority.ALWAYS);
        return constraints;
    }

    public static ColumnConstraints createBoundColumnConstraints(ObservableDoubleValue widthBinding) {
        ColumnConstraints constraints = new ColumnConstraints();
        constraints.setMinWidth(Control.USE_PREF_SIZE);
        constraints.setMaxWidth(Control.USE_PREF_SIZE);
        constraints.prefWidthProperty().bind(widthBinding);
        return constraints;
    }

    public static RowConstraints createBoundRowConstraints(ObservableDoubleValue heightBinding) {
        RowConstraints constraints = new RowConstraints();
        constraints.setMinHeight(Control.USE_PREF_SIZE);
        constraints.setMaxHeight(Control.USE_PREF_SIZE);
        constraints.prefHeightProperty().bind(heightBinding);
        return constraints;
    }

    public static HeaderCell createHeaderCell(String title) {
        return new HeaderCell(title);
    }

    public static FieldNameCell createFieldNameCell(String displayName, int rowIndex) {
        return new FieldNameCell(displayName, rowIndex);
    }

    public static MergedFieldCell createMergedFieldCell(String initialValue, int rowIndex) {
        return new MergedFieldCell(initialValue, rowIndex);
    }

    public static void addEntryRow(GridPane grid, int rowIndex, Node fieldNameCell, Node mergedCell, Node... sourceCells) {
        grid.add(fieldNameCell, 0, rowIndex);
        for (int i = 0; i < sourceCells.length; i++) {
            grid.add(sourceCells[i], i + 1, rowIndex);
        }
        grid.add(mergedCell, sourceCells.length + 1, rowIndex);
    }

    public static void applyRowParity(Node node, int rowIndex) {
        ThreeWayMergeCell.applyRowParity(node, rowIndex);
    }
}
