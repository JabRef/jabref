package org.jabref.gui.util.component;

import java.util.ArrayList;
import java.util.List;

import javafx.beans.InvalidationListener;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.RowConstraints;

import org.jspecify.annotations.NullMarked;

/// Lays out its cells in four, two, or one equal-width columns, picking the widest layout the current width allows.
///
/// The breakpoints follow from the cells' preferred width and the horizontal gap, so setting both in CSS (in `em`)
/// makes them scale with the font size.
///
/// Rows are separated by spacers with the style class `row-spacer` instead of a vertical gap. Given extra height, they
/// grow from their preferred to their maximum height, so CSS controls how far the rows may drift apart.
@NullMarked
public class ResponsiveColumnsPane extends GridPane {

    /// Column counts above one, widest first. Three is left out: with four cells it would leave a lone cell in the second row.
    private static final List<Integer> WIDE_COLUMN_COUNTS = List.of(4, 2);
    private static final double UNCONSTRAINED_HEIGHT = -1;
    private static final String ROW_SPACER_STYLE_CLASS = "row-spacer";

    private final List<Region> cells;
    private final List<Region> rowSpacers = new ArrayList<>();

    public ResponsiveColumnsPane(Region... cells) {
        this.cells = List.of(cells);
        arrangeCells();

        // Cell width and gap may be in em, so a font size change can cross a breakpoint without resizing the pane.
        InvalidationListener rearrange = _ -> arrangeCells();
        widthProperty().addListener(rearrange);
        hgapProperty().addListener(rearrange);
        insetsProperty().addListener(rearrange);
        this.cells.forEach(cell -> cell.prefWidthProperty().addListener(rearrange));
    }

    /// Without this cap, a parent handing out extra height would stretch the spacer rows beyond their CSS maximum.
    @Override
    protected double computeMaxHeight(double width) {
        double spacerGrowth = rowSpacers.stream()
                                        .mapToDouble(spacer -> spacer.maxHeight(width) - spacer.prefHeight(width))
                                        .sum();
        return computePrefHeight(width) + spacerGrowth;
    }

    private void arrangeCells() {
        int columns = fittingColumnCount();
        if (getColumnConstraints().size() == columns) {
            return;
        }

        getChildren().clear();
        getColumnConstraints().clear();
        getRowConstraints().clear();
        rowSpacers.clear();

        for (int column = 0; column < columns; column++) {
            ColumnConstraints constraints = new ColumnConstraints();
            constraints.setPercentWidth(100.0 / columns);
            getColumnConstraints().add(constraints);
        }

        int rows = (cells.size() + columns - 1) / columns;
        for (int row = 0; row < rows; row++) {
            if (row > 0) {
                Region spacer = new Region();
                spacer.getStyleClass().add(ROW_SPACER_STYLE_CLASS);
                rowSpacers.add(spacer);
                add(spacer, 0, gridRow(row) - 1, columns, 1);
                getRowConstraints().add(rowConstraints(Priority.ALWAYS));
            }
            getRowConstraints().add(rowConstraints(Priority.NEVER));
        }

        for (int i = 0; i < cells.size(); i++) {
            add(cells.get(i), i % columns, gridRow(i / columns));
        }
    }

    /// Every row of cells is preceded by a spacer row, except the first.
    private static int gridRow(int cellRow) {
        return 2 * cellRow;
    }

    private static RowConstraints rowConstraints(Priority vgrow) {
        RowConstraints constraints = new RowConstraints();
        constraints.setVgrow(vgrow);
        return constraints;
    }

    private int fittingColumnCount() {
        double cellWidth = cells.stream().mapToDouble(cell -> cell.prefWidth(UNCONSTRAINED_HEIGHT)).max().orElse(0);
        double gap = getHgap();
        double contentWidth = getWidth() - snappedLeftInset() - snappedRightInset();
        return WIDE_COLUMN_COUNTS.stream()
                                 .filter(count -> count <= cells.size())
                                 .filter(count -> contentWidth >= count * cellWidth + (count - 1) * gap)
                                 .findFirst()
                                 .orElse(1);
    }
}
