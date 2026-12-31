package org.jabref.gui.mergeentries.threewaymerge.cell;

import javafx.beans.property.StringProperty;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.layout.HBox;

import com.tobiasdiez.easybind.EasyBind;

public abstract class ThreeWayMergeCell extends HBox {
    public static final String ODD_PSEUDO_CLASS = "odd";
    public static final String EVEN_PSEUDO_CLASS = "even";
    public static final int HEADER_ROW = -1;
    public static final String DEFAULT_STYLE_CLASS = "field-cell";
    private static final String PADDING_STYLE_CLASS = "padding-8";
    private static final PseudoClass ODD = PseudoClass.getPseudoClass(ODD_PSEUDO_CLASS);
    private static final PseudoClass EVEN = PseudoClass.getPseudoClass(EVEN_PSEUDO_CLASS);

    private final ThreeWayMergeCellViewModel viewModel;

    public ThreeWayMergeCell(String text, int rowIndex) {
        getStyleClass().addAll(DEFAULT_STYLE_CLASS, PADDING_STYLE_CLASS);
        viewModel = new ThreeWayMergeCellViewModel(text, rowIndex);

        EasyBind.subscribe(viewModel.oddProperty(), isOdd -> pseudoClassStateChanged(ODD, isOdd));
        EasyBind.subscribe(viewModel.evenProperty(), isEven -> pseudoClassStateChanged(EVEN, isEven));
    }

    public static void applyRowParity(Node node, int rowIndex) {
        boolean isOdd = rowIndex >= 0 && rowIndex % 2 == 1;
        boolean isEven = rowIndex >= 0 && rowIndex % 2 == 0;
        node.pseudoClassStateChanged(ODD, isOdd);
        node.pseudoClassStateChanged(EVEN, isEven);
    }

    public String getText() {
        return viewModel.getText();
    }

    public StringProperty textProperty() {
        return viewModel.textProperty();
    }

    public void setText(String text) {
        viewModel.setText(text);
    }

    @Override
    public String toString() {
        return "ThreeWayMergeCell [getText()=" + getText() + "]";
    }
}
