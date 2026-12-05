package org.jabref.gui.welcome;

import javafx.scene.Node;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import org.jabref.gui.WorkspacePreferences;
import org.jabref.gui.testutils.JavaFxExtension;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@NullMarked
@ExtendWith(JavaFxExtension.class)
class WelcomeTabTest {

    @Test
    void layoutTransitionsAcrossWideMediumAndCompactWidths() {
        GridPane grid = new GridPane(24, 24);
        VBox startBox = new VBox();
        VBox recentBox = new VBox();
        VBox quickSettings = new VBox();
        VBox walkthroughs = new VBox();
        walkthroughs.getStyleClass().add("padding-top-12");

        WorkspacePreferences preferences = WorkspacePreferences.getDefault();
        double defaultFont = preferences.getMainFontSize();

        // Wide screen places all four sections in one row with adjusted min widths
        boolean wideScroll = WelcomeTab.applyColumnsLayout(
                grid, startBox, recentBox, quickSettings, walkthroughs, preferences, 1440);
        assertFalse(wideScroll);
        assertFalse(grid.getStyleClass().contains("compact"));
        assertFalse(walkthroughs.getStyleClass().contains("padding-top-12"));
        assertEquals(4, grid.getColumnConstraints().size());
        assertEquals(24 * defaultFont, startBox.getMinWidth());
        assertEquals(26 * defaultFont, recentBox.getMinWidth());
        assertCell(startBox, 0, 0);
        assertCell(recentBox, 1, 0);
        assertCell(quickSettings, 2, 0);
        assertCell(walkthroughs, 3, 0);

        // Medium widths (including 956px) use a 2x2 grid with Quick settings and Walkthroughs on row 1
        for (double width : new double[] {956, 700}) {
            boolean mediumScroll = WelcomeTab.applyColumnsLayout(
                    grid, startBox, recentBox, quickSettings, walkthroughs, preferences, width);
            assertFalse(mediumScroll);
            assertFalse(grid.getStyleClass().contains("compact"));
            assertFalse(walkthroughs.getStyleClass().contains("padding-top-12"));
            assertEquals(2, grid.getColumnConstraints().size());
            assertEquals(50, grid.getColumnConstraints().getFirst().getPercentWidth());
            assertEquals(50, grid.getColumnConstraints().get(1).getPercentWidth());
            assertEquals(24 * defaultFont, startBox.getMinWidth());
            assertEquals(26 * defaultFont, recentBox.getMinWidth());
            assertCell(startBox, 0, 0);
            assertCell(recentBox, 1, 0);
            assertCell(quickSettings, 0, 1);
            assertCell(walkthroughs, 1, 1);
        }

        // Narrow width switches to compact single-column scroll and resets explicit min widths
        boolean compactScroll = WelcomeTab.applyColumnsLayout(
                grid, startBox, recentBox, quickSettings, walkthroughs, preferences, 500);
        assertTrue(compactScroll);
        assertTrue(grid.getStyleClass().contains("compact"));
        assertEquals(1, grid.getColumnConstraints().size());
        assertEquals(Region.USE_COMPUTED_SIZE, startBox.getMinWidth());
        assertEquals(Region.USE_COMPUTED_SIZE, recentBox.getMinWidth());
        assertEquals(Region.USE_COMPUTED_SIZE, quickSettings.getMinWidth());
        assertEquals(Region.USE_COMPUTED_SIZE, walkthroughs.getMinWidth());
        assertCell(startBox, 0, 0);
        assertCell(recentBox, 0, 1);
        assertCell(quickSettings, 0, 2);
        assertCell(walkthroughs, 0, 3);
    }

    @Test
    void layoutIgnoresStoredMainFontSizeWhenOverrideIsDisabled() {
        GridPane grid = new GridPane(24, 24);
        VBox startBox = new VBox();
        VBox recentBox = new VBox();
        VBox quickSettings = new VBox();
        VBox walkthroughs = new VBox();

        WorkspacePreferences preferences = mock(WorkspacePreferences.class);
        when(preferences.shouldOverrideDefaultFontSize()).thenReturn(false);
        when(preferences.getMainFontSize()).thenReturn(15);

        double defaultFont = WorkspacePreferences.getDefault().getMainFontSize();
        WelcomeTab.applyColumnsLayout(
                grid, startBox, recentBox, quickSettings, walkthroughs, preferences, 1440);
        assertEquals(4, grid.getColumnConstraints().size());
        assertEquals(24 * defaultFont, startBox.getMinWidth());

        when(preferences.shouldOverrideDefaultFontSize()).thenReturn(true);
        WelcomeTab.applyColumnsLayout(
                grid, startBox, recentBox, quickSettings, walkthroughs, preferences, 1440);
        assertEquals(2, grid.getColumnConstraints().size());
    }

    private static void assertCell(Node node, int column, int row) {
        assertEquals(column, GridPane.getColumnIndex(node));
        assertEquals(row, GridPane.getRowIndex(node));
    }
}
