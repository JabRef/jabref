package org.jabref.gui.mergeentries;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Control;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.RowConstraints;
import javafx.scene.layout.VBox;

import org.jabref.gui.mergeentries.threewaymerge.cell.HeaderCell;
import org.jabref.gui.mergeentries.threewaymerge.cell.ThreeWayMergeCell;
import org.jabref.logic.l10n.Localization;

/// Shared N-column merge grid control used by both two-entry and multi-entry merge dialogs.
///
/// Layout columns are always ordered as:
/// field name (`0`), source entries (`1..sourceColumnCount`), and merged entry (`sourceColumnCount + 1`).
public class MergeGridView extends VBox {
    public static final int FIELD_NAME_COLUMN_WIDTH = 150;
    public static final int ENTRY_COLUMN_MIN_WIDTH = 250;
    public static final int ENTRY_COLUMN_PREF_WIDTH = 256;

    private final GridPane headerGrid = new GridPane();
    private final ScrollPane headerScrollPane = new ScrollPane(headerGrid);
    private final GridPane bodyGrid = new GridPane();
    private final ScrollPane scrollPane = new ScrollPane(bodyGrid);

    private final List<Node> sourceHeaders = new ArrayList<>();
    private final List<Node> mergedCells = new ArrayList<>();
    private final Map<Integer, List<Node>> rowNodes = new LinkedHashMap<>();
    private Node mergedHeader;

    public MergeGridView() {
        this(new HeaderCell(""), new HeaderCell(Localization.lang("Merged entry")));
    }

    public MergeGridView(Node cornerHeader, Node mergedHeader) {
        this.mergedHeader = mergedHeader;

        headerGrid.getStyleClass().add("merge-header");
        headerGrid.setPrefHeight(Control.USE_COMPUTED_SIZE);
        headerGrid.setMaxHeight(Control.USE_PREF_SIZE);
        headerGrid.setMinHeight(Control.USE_PREF_SIZE);
        // Align header columns with the body grid when a vertical scrollbar is present.
        headerGrid.setPadding(new Insets(0, 8, 0, 0));

        headerScrollPane.setFitToWidth(true);
        headerScrollPane.setFitToHeight(true);
        headerScrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        headerScrollPane.setVbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        headerScrollPane.getStyleClass().add("merge-header");
        VBox.setVgrow(headerScrollPane, Priority.NEVER);

        scrollPane.setFitToWidth(true);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        VBox.setVgrow(scrollPane, Priority.ALWAYS);

        headerScrollPane.hvalueProperty().bindBidirectional(scrollPane.hvalueProperty());

        ColumnConstraints fieldNameConstraints = createFieldNameColumnConstraints();
        ColumnConstraints mergedConstraints = createEntryColumnConstraints();
        headerGrid.getColumnConstraints().addAll(fieldNameConstraints, mergedConstraints);
        bodyGrid.getColumnConstraints().addAll(fieldNameConstraints, mergedConstraints);

        headerGrid.add(cornerHeader, 0, 0);
        headerGrid.add(mergedHeader, 1, 0);

        getChildren().addAll(headerScrollPane, scrollPane);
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

    /// Adds a source entry column immediately before the merged entry column.
    ///
    /// @return the zero-based source index (`0, 1, ...`), mapped to grid column `sourceIndex + 1`
    public int addSourceColumn(Node headerNode) {
        int sourceIndex = sourceHeaders.size();
        int gridColumn = sourceIndex + 1;
        int newMergedColumn = gridColumn + 1;

        ColumnConstraints columnConstraints = createEntryColumnConstraints();
        headerGrid.getColumnConstraints().add(gridColumn, columnConstraints);
        bodyGrid.getColumnConstraints().add(gridColumn, columnConstraints);

        GridPane.setColumnIndex(mergedHeader, newMergedColumn);
        for (Node mergedCell : mergedCells) {
            GridPane.setColumnIndex(mergedCell, newMergedColumn);
        }

        headerGrid.add(headerNode, gridColumn, 0);
        sourceHeaders.add(headerNode);
        return sourceIndex;
    }

    /// Adds a complete row with a field-name cell, zero or more source cells, and a merged cell.
    public void addFieldRow(int rowIndex, Node fieldNameCell, Node mergedCell, List<? extends Node> sourceCells) {
        while (bodyGrid.getRowConstraints().size() <= rowIndex) {
            bodyGrid.getRowConstraints().add(new RowConstraints());
        }

        ThreeWayMergeCell.applyRowParity(fieldNameCell, rowIndex);
        bodyGrid.add(fieldNameCell, 0, rowIndex);
        trackRowNode(rowIndex, fieldNameCell);

        for (int i = 0; i < sourceCells.size(); i++) {
            Node sourceCell = sourceCells.get(i);
            ThreeWayMergeCell.applyRowParity(sourceCell, rowIndex);
            bodyGrid.add(sourceCell, i + 1, rowIndex);
            trackRowNode(rowIndex, sourceCell);
        }

        ThreeWayMergeCell.applyRowParity(mergedCell, rowIndex);
        bodyGrid.add(mergedCell, sourceHeaders.size() + 1, rowIndex);
        mergedCells.add(mergedCell);
        trackRowNode(rowIndex, mergedCell);
    }

    /// Places a source cell at `(sourceIndex + 1, rowIndex)`, applying consistent row parity.
    public void setSourceCell(int sourceIndex, int rowIndex, Node cell) {
        ThreeWayMergeCell.applyRowParity(cell, rowIndex);
        bodyGrid.add(cell, sourceIndex + 1, rowIndex);
        trackRowNode(rowIndex, cell);
    }

    public boolean hasSourceCell(int sourceIndex, int rowIndex) {
        int gridColumn = sourceIndex + 1;
        return bodyGrid.getChildrenUnmodifiable().stream()
                       .anyMatch(node -> Objects.equals(GridPane.getColumnIndex(node), gridColumn)
                               && Objects.equals(GridPane.getRowIndex(node), rowIndex));
    }

    /// Shows or hides all nodes belonging to the given row (workaround for JDK-8136901).
    public void setRowVisible(int rowIndex, boolean visible) {
        List<Node> nodes = rowNodes.get(rowIndex);
        if (nodes == null) {
            return;
        }
        if (visible) {
            for (Node node : nodes) {
                if (!bodyGrid.getChildren().contains(node)) {
                    bodyGrid.getChildren().add(node);
                }
            }
        } else {
            bodyGrid.getChildren().removeAll(nodes);
        }
    }

    public int getSourceColumnCount() {
        return sourceHeaders.size();
    }

    public Node getSourceHeader(int sourceIndex) {
        return sourceHeaders.get(sourceIndex);
    }

    public List<Node> getSourceHeaders() {
        return List.copyOf(sourceHeaders);
    }

    public Node getMergedHeader() {
        return mergedHeader;
    }

    public List<Node> getRowNodes(int rowIndex) {
        List<Node> nodes = rowNodes.get(rowIndex);
        return nodes == null ? List.of() : List.copyOf(nodes);
    }

    public GridPane getHeaderGrid() {
        return headerGrid;
    }

    public GridPane getBodyGrid() {
        return bodyGrid;
    }

    public ScrollPane getScrollPane() {
        return scrollPane;
    }

    public ScrollPane getHeaderScrollPane() {
        return headerScrollPane;
    }

    private void trackRowNode(int rowIndex, Node node) {
        rowNodes.computeIfAbsent(rowIndex, _ -> new ArrayList<>()).add(node);
    }
}
