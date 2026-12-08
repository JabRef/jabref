package org.jabref.gui.maintable.columns;

import javafx.beans.value.ObservableValue;
import javafx.scene.control.TableColumn;

import org.jabref.gui.maintable.BibEntryTableViewModel;
import org.jabref.gui.maintable.MainTableColumnModel;
import org.jabref.gui.util.BindingsHelper;

public class MainTableColumn<T> extends TableColumn<BibEntryTableViewModel, T> {

    private final MainTableColumnModel model;

    public MainTableColumn(MainTableColumnModel model) {
        this.model = model;

        // The model only provides the initial width and stores later widths; the column never follows it. The model is
        // shared by the main tables of all library tabs, and each table sizes its own columns, e.g., to fit its own
        // width. A column following the model would take over widths fitted by another table and overflow its table.
        this.setPrefWidth(model.getWidth());
        // Only a column that is in a table stores its width. Subclasses adjust the width in their constructor (e.g.,
        // icon columns fit their header graphic). [org.jabref.gui.maintable.ColumnPreferencesApplier] observes the
        // models and adds missing columns to the table. A width stored before the column is in the table would make
        // it consider the column missing and create it again, recursively.
        this.widthProperty().addListener((_, _, width) -> {
            if (this.getTableView() != null) {
                model.widthProperty().set(width.doubleValue());
            }
        });

        BindingsHelper.bindBidirectional(
                this.sortTypeProperty(),
                (ObservableValue<SortType>) model.sortTypeProperty(),
                _ -> this.setSortType(model.sortTypeProperty().getValue()),
                _ -> model.sortTypeProperty().setValue(this.getSortType()));
    }

    public MainTableColumnModel getModel() {
        return model;
    }

    public String getDisplayName() {
        return model.getDisplayName();
    }
}
