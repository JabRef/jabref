package org.jabref.gui.maintable;

import java.util.ArrayList;
import java.util.List;

import javafx.scene.Scene;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.HBox;
import javafx.stage.Stage;

import org.jabref.gui.maintable.columns.MainTableColumn;
import org.jabref.gui.testutils.JavaFxTest;
import org.jabref.model.entry.field.StandardField;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/// The main tables of all library tabs share the column preferences, while each table fits the columns to its own width
@NullMarked
class ConstrainedColumnsFitTest extends JavaFxTest {

    private TableView<BibEntryTableViewModel> firstTable;
    private TableView<BibEntryTableViewModel> secondTable;
    private ColumnPreferences columnPreferences;

    @Override
    public void start(Stage stage) {
        // Real instances, because the tables interact through the change notifications of the shared column list
        columnPreferences = new ColumnPreferences(
                List.of(new MainTableColumnModel(MainTableColumnModel.Type.FILES),
                        new MainTableColumnModel(MainTableColumnModel.Type.NORMALFIELD, StandardField.TITLE.getName(), 400),
                        new MainTableColumnModel(MainTableColumnModel.Type.NORMALFIELD, StandardField.YEAR.getName(), 200)),
                List.of());
        MainTablePreferences mainTablePreferences = new MainTablePreferences(columnPreferences, true, false);

        // Fixed column widths can differ per table, e.g., the ranking column fits the rating control of its cells.
        // Then each table fits the remaining columns differently.
        firstTable = createTable(mainTablePreferences, 40);
        secondTable = createTable(mainTablePreferences, 60);
        firstTable.setPrefWidth(600);
        secondTable.setPrefWidth(500);
        stage.setScene(new Scene(new HBox(firstTable, secondTable), 1100, 400));
        stage.show();
    }

    @Test
    void columnAddedInPreferencesFitsEveryTable() {
        awaitEvents();
        // Like the preferences dialog: new model instances, not those the table columns were created from
        List<MainTableColumnModel> columns = new ArrayList<>(columnPreferences.getColumns().stream()
                                                                              .map(model -> new MainTableColumnModel(model.getType(), model.getQualifier(), model.getWidth()))
                                                                              .toList());
        columns.add(new MainTableColumnModel(MainTableColumnModel.Type.NORMALFIELD, StandardField.AUTHOR.getName(), 150));

        interact(() -> columnPreferences.setColumns(columns));
        awaitEvents();

        interact(() -> {
            assertEquals(columns, visibleColumns(firstTable));
            assertEquals(columns, visibleColumns(secondTable));
            assertFits(firstTable);
            assertFits(secondTable);
        });
    }

    private TableView<BibEntryTableViewModel> createTable(MainTablePreferences mainTablePreferences, double iconColumnWidth) {
        TableView<BibEntryTableViewModel> table = new TableView<>();
        MainTableColumnFactory columnFactory = mock(MainTableColumnFactory.class);
        when(columnFactory.createColumn(any(MainTableColumnModel.class))).thenAnswer(invocation -> createColumn(invocation.getArgument(0), iconColumnWidth));
        when(columnFactory.createColumns()).thenAnswer(_ -> columnPreferences.getColumns().stream()
                                                                             .map(model -> createColumn(model, iconColumnWidth))
                                                                             .toList());
        new ColumnPreferencesApplier(table, columnFactory, mainTablePreferences).bind();
        new ColumnPreferencesRecorder(table, columnPreferences).bind();
        return table;
    }

    private static TableColumn<BibEntryTableViewModel, ?> createColumn(MainTableColumnModel model, double iconColumnWidth) {
        MainTableColumn<?> column = new MainTableColumn<>(model);
        if (model.getType() == MainTableColumnModel.Type.FILES) {
            MainTableColumnFactory.setExactWidth(column, iconColumnWidth);
        }
        return column;
    }

    private static List<MainTableColumnModel> visibleColumns(TableView<BibEntryTableViewModel> table) {
        return table.getColumns().stream()
                    .filter(TableColumn::isVisible)
                    .map(column -> ((MainTableColumn<?>) column).getModel())
                    .toList();
    }

    private static void assertFits(TableView<BibEntryTableViewModel> table) {
        double columnsWidth = table.getColumns().stream()
                                   .filter(TableColumn::isVisible)
                                   .mapToDouble(TableColumn::getWidth)
                                   .sum();
        assertTrue(columnsWidth <= table.getWidth(), () -> "Columns are %s wide, table only %s".formatted(columnsWidth, table.getWidth()));
    }
}
