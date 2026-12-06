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

        // Subclasses adjust the width while being constructed (e.g., icon columns fit their header graphic). Writing
        // that to the model, which the column preferences share and observe, would make them re-apply the columns
        // before this column is in the table, which creates it again, endlessly.
        BindingsHelper.bindBidirectional(
                this.widthProperty(),
                model.widthProperty(),
                _ -> this.setPrefWidth(model.widthProperty().getValue()),
                _ -> {
                    if (this.getTableView() != null) {
                        model.widthProperty().setValue(this.getWidth());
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
