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

        // The width flows only from the column to the model. The model is shared by the main tables of all library
        // tabs, and each table sizes its columns itself (e.g., to fit its width). Following the widths of another
        // table would undo that, so that the columns overflow the table.
        this.setPrefWidth(model.getWidth());
        // Subclasses adjust the width while being constructed (e.g., icon columns fit their header graphic). Writing
        // that to the model, which the column preferences observe, would make them re-apply the columns before this
        // column is in the table, which creates it again, endlessly.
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
