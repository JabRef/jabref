package org.jabref.gui.mergeentries.multiwaymerge;

import java.util.List;

import javafx.beans.DefaultProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.StringProperty;
import javafx.beans.value.ChangeListener;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.scene.Node;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;

import org.jabref.gui.mergeentries.DiffMode;

import com.tobiasdiez.easybind.EasyObservableValue;

@DefaultProperty("children")
public class DiffHighlightingEllipsingTextFlow extends TextFlow {

    private final static String DEFAULT_ELLIPSIS_STRING = "...";
    private StringProperty ellipsisString;

    private final ObservableList<Node> allChildren = FXCollections.observableArrayList();
    private final ChangeListener<Number> sizeChangeListener = (_, _, _) -> adjustText();
    private final ListChangeListener<Node> listChangeListener = this::adjustChildren;

    private final String fullText;
    private final EasyObservableValue<String> comparisonString;
    private final ObjectProperty<DiffMode> diffMode;

    public DiffHighlightingEllipsingTextFlow(String fullText, EasyObservableValue<String> comparisonString, ObjectProperty<DiffMode> diffMode) {
        this.fullText = fullText;
        allChildren.addListener(listChangeListener);
        widthProperty().addListener(sizeChangeListener);
        heightProperty().addListener(sizeChangeListener);
        maxWidthProperty().addListener(sizeChangeListener);
        maxHeightProperty().addListener(sizeChangeListener);

        this.comparisonString = comparisonString;
        this.diffMode = diffMode;
        comparisonString.addListener((_, _, _) -> highlightDiff());
        diffMode.addListener((_, _, _) -> highlightDiff());
        highlightDiff();
    }

    @Override
    public ObservableList<Node> getChildren() {
        return allChildren;
    }

    private void adjustChildren(ListChangeListener.Change<? extends Node> change) {
        super.getChildren().clear();
        super.getChildren().addAll(allChildren);
        super.autosize();
        adjustText();
    }

    private void adjustText() {
        if (allChildren.isEmpty()) {
            return;
        }
        // remove listeners
        widthProperty().removeListener(sizeChangeListener);
        heightProperty().removeListener(sizeChangeListener);
        maxWidthProperty().removeListener(sizeChangeListener);
        maxHeightProperty().removeListener(sizeChangeListener);

        if (removeUntilTextFits() && fillUntilOverflowing()) {
            ellipseUntilTextFits();
        }

        widthProperty().addListener(sizeChangeListener);
        heightProperty().addListener(sizeChangeListener);
        maxWidthProperty().addListener(sizeChangeListener);
        maxHeightProperty().addListener(sizeChangeListener);
    }

    private boolean removeUntilTextFits() {
        while (getHeight() > getMaxHeight() || getWidth() > getMaxWidth()) {
            if (super.getChildren().isEmpty()) {
                // nothing fits
                return false;
            }
            super.getChildren().removeLast();
            super.autosize();
        }
        return true;
    }

    private boolean fillUntilOverflowing() {
        while (getHeight() <= getMaxHeight() && getWidth() <= getMaxWidth()) {
            if (super.getChildren().size() == allChildren.size()) {
                if (!allChildren.isEmpty()) {
                    // all Texts are displayed, let's make sure all chars are as well
                    Node lastChildAsShown = super.getChildren().getLast();
                    Node lastChild = allChildren.getLast();
                    if (lastChildAsShown instanceof Text text && text.getText().length() < ((Text) lastChild).getText().length()) {
                        text.setText(((Text) lastChild).getText());
                    } else {
                        // nothing to fill the space with
                        return false;
                    }
                }
            } else {
                super.getChildren().add(allChildren.get(super.getChildren().size()));
            }
            super.autosize();
        }
        return true;
    }

    private boolean ellipseUntilTextFits() {
        while (getHeight() > getMaxHeight() || getWidth() > getMaxWidth()) {
            Text lastChildAsShown = (Text) super.getChildren().removeLast();
            while (getEllipsisString().equals(lastChildAsShown.getText()) || "".equals(lastChildAsShown.getText())) {
                if (super.getChildren().isEmpty()) {
                    return false;
                }
                lastChildAsShown = (Text) super.getChildren().removeLast();
            }
            Text shortenedChild = new Text(ellipseString(lastChildAsShown.getText()));
            shortenedChild.getStyleClass().addAll(lastChildAsShown.getStyleClass());
            super.getChildren().add(shortenedChild);
            shortenedChild.applyCss();
            super.autosize();
        }
        return true;
    }

    public void highlightDiff() {
        allChildren.clear();
        String comparison = comparisonString.get();
        if (comparison != null && !comparison.isEmpty() && !fullText.isEmpty() && !comparison.equals(fullText)) {
            final List<Text> highlightedText = switch (diffMode.getValue()) {
                case PLAIN -> {
                    Text text = new Text(fullText);
                    text.getStyleClass().add("text-unchanged");
                    yield List.of(text);
                }
                case WORD ->
                        DiffHighlighting.generateDiffHighlighting(comparison, fullText, " ");
                case CHARACTER ->
                        DiffHighlighting.generateDiffHighlighting(comparison, fullText, "");
                default ->
                        throw new UnsupportedOperationException("Not implemented " + diffMode.getValue());
            };
            allChildren.addAll(highlightedText);
        } else {
            Text text = new Text(fullText);
            text.getStyleClass().add("text-unchanged");
            allChildren.add(text);
        }
        super.autosize();
        adjustText();
    }

    private String ellipseString(String s) {
        int spacePos = s.lastIndexOf(' ');
        if (spacePos <= 0) {
            return "";
        }
        return s.substring(0, spacePos) + getEllipsisString();
    }

    public final void setEllipsisString(String value) {
        ellipsisString.set(value == null ? "" : value);
    }

    public String getEllipsisString() {
        return ellipsisString == null ? DEFAULT_ELLIPSIS_STRING : ellipsisString.get();
    }

    public final StringProperty ellipsisStringProperty() {
        return ellipsisString;
    }

    public String getFullText() {
        return fullText;
    }
}
