package org.jabref.gui.util.component;

import java.util.List;

import javafx.beans.InvalidationListener;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Region;

import org.jspecify.annotations.NullMarked;

/// Lays out its cells in four, two, or one equal-width columns, picking the widest layout the current width allows.
///
/// The breakpoints follow from the cells' preferred width and the horizontal gap, so setting both in CSS (in `em`)
/// makes them scale with the font size.
@NullMarked
public class ResponsiveColumnsPane extends GridPane {

    /// Column counts above one, widest first. Three is left out: with four cells it would leave a lone cell in the second row.
    private static final List<Integer> WIDE_COLUMN_COUNTS = List.of(4, 2);
    private static final int SINGLE_COLUMN = 1;
    private static final double FULL_WIDTH_PERCENT = 100.0;
    private static final double UNCONSTRAINED_HEIGHT = -1;

    private final List<Region> cells;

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

    private void arrangeCells() {
        int columns = fittingColumnCount();
        if (getColumnConstraints().size() == columns) {
            return;
        }

        getChildren().clear();
        getColumnConstraints().clear();
        for (int column = 0; column < columns; column++) {
            ColumnConstraints constraints = new ColumnConstraints();
            constraints.setPercentWidth(FULL_WIDTH_PERCENT / columns);
            getColumnConstraints().add(constraints);
        }
        for (int i = 0; i < cells.size(); i++) {
            add(cells.get(i), i % columns, i / columns);
        }
    }

    private int fittingColumnCount() {
        double cellWidth = cells.stream().mapToDouble(cell -> cell.prefWidth(UNCONSTRAINED_HEIGHT)).max().orElse(0);
        double gap = getHgap();
        double contentWidth = getWidth() - snappedLeftInset() - snappedRightInset();
        return WIDE_COLUMN_COUNTS.stream()
                                 .filter(count -> count <= cells.size())
                                 .filter(count -> contentWidth >= count * cellWidth + (count - 1) * gap)
                                 .findFirst()
                                 .orElse(SINGLE_COLUMN);
    }
}
