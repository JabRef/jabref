package org.jabref.gui.util;

import java.util.function.Consumer;
import java.util.function.UnaryOperator;

import javafx.css.PseudoClass;
import javafx.event.ActionEvent;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Cell;
import javafx.scene.control.DialogPane;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TextFormatter;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.input.DragEvent;

import org.jabref.gui.icon.JabRefIcon;
import org.jabref.gui.theme.StyleClasses;
import org.jabref.logic.util.BackgroundTask;
import org.jabref.logic.util.TaskExecutor;

public class ControlHelper {

    // Pseudo-classes for drag and drop
    private static final PseudoClass DRAG_OVER_BOTTOM = PseudoClass.getPseudoClass("drag-over-bottom");
    private static final PseudoClass DRAG_OVER_CENTER = PseudoClass.getPseudoClass("drag-over-center");
    private static final PseudoClass DRAG_OVER_TOP = PseudoClass.getPseudoClass("drag-over-top");

    public enum EllipsisPosition { BEGINNING, CENTER, ENDING }

    public static Button iconButton(JabRefIcon icon) {
        Button button = new Button();
        button.setGraphic(icon.getGraphicNode());
        button.getStyleClass().add("icon-button");
        return button;
    }

    /// An icon button that also carries its label, as used in the button rows under the editable
    /// tables ("Add", "Modify", "Remove", ...).
    public static Button labelledIconButton(JabRefIcon icon, String text, Runnable action) {
        Button button = new Button(text);
        button.setGraphic(icon.getGraphicNode());
        button.setOnAction(_ -> action.run());
        return button;
    }

    /// A [#labelledIconButton] forced to `prefWidth`, so that the buttons of one row come out
    /// uniformly wide however long their individual captions are.
    public static Button labelledIconButton(JabRefIcon icon, String text, double prefWidth, Runnable action) {
        Button button = labelledIconButton(icon, text, action);
        button.setPrefWidth(prefWidth);
        return button;
    }

    /// The compact 20x20 icon button used next to fields and lists (browse, reset, reorder, ...).
    public static Button narrowIconButton(JabRefIcon icon, String tooltip, Runnable action) {
        Button button = new Button();
        button.setGraphic(icon.getGraphicNode());
        button.getStyleClass().addAll(StyleClasses.NARROW_ICON_BUTTON);
        button.setPrefSize(20.0, 20.0);
        button.setTooltip(new Tooltip(tooltip));
        button.setOnAction(_ -> action.run());
        return button;
    }

    public static ToggleButton iconToggleButton(JabRefIcon icon) {
        ToggleButton button = new ToggleButton();
        button.setGraphic(icon.getGraphicNode());
        button.getStyleClass().add("icon-button");
        return button;
    }

    // [impl->req~ux.library-comparison.progress~1]
    public static <T> void executeWithProgress(Button button, String message, BackgroundTask<T> task, TaskExecutor taskExecutor) {
        if (button.isDisabled()) {
            return;
        }
        String text = button.getText();
        Node graphic = button.getGraphic();
        ProgressIndicator progress = new ProgressIndicator();
        progress.setPrefSize(16, 16);
        progress.setMaxSize(16, 16);
        button.setGraphic(progress);
        button.setText(message);
        button.setDisable(true);
        task.onFinished(() -> {
            button.setGraphic(graphic);
            button.setText(text);
            button.setDisable(false);
        }).executeWith(taskExecutor);
    }

    public static void setAction(ButtonType buttonType, DialogPane dialogPane, Consumer<Event> consumer) {
        Button button = (Button) dialogPane.lookupButton(buttonType);
        button.addEventFilter(ActionEvent.ACTION, event -> {
            consumer.accept(event);
            event.consume();
        });
    }

    public static boolean childIsFocused(Parent node) {
        return node.isFocused() || node.getChildrenUnmodifiable().stream().anyMatch(child -> {
            if (child instanceof Parent parent) {
                return childIsFocused(parent);
            } else {
                return child.isFocused();
            }
        });
    }

    /// Returns a text formatter that restricts input to integers
    public static TextFormatter<String> getIntegerTextFormatter() {
        UnaryOperator<TextFormatter.Change> filter = change -> {
            String text = change.getText();

            if (text.matches("[0-9]*")) {
                return change;
            }

            return null;
        };
        return new TextFormatter<>(filter);
    }

    public static void removePseudoClasses(Cell<?> cell, PseudoClass... pseudoClasses) {
        for (PseudoClass pseudoClass : pseudoClasses) {
            cell.pseudoClassStateChanged(pseudoClass, false);
        }
    }

    /// Determines where the mouse is in the given cell.
    public static DroppingMouseLocation getDroppingMouseLocation(Cell<?> cell, DragEvent event) {
        if ((cell.getHeight() * 0.25) > event.getY()) {
            return DroppingMouseLocation.TOP;
        } else if ((cell.getHeight() * 0.75) < event.getY()) {
            return DroppingMouseLocation.BOTTOM;
        } else {
            return DroppingMouseLocation.CENTER;
        }
    }

    public static void setDroppingPseudoClasses(Cell<?> cell, DragEvent event) {
        removeDroppingPseudoClasses(cell);
        switch (getDroppingMouseLocation(cell, event)) {
            case BOTTOM:
                cell.pseudoClassStateChanged(DRAG_OVER_BOTTOM, true);
                break;
            case CENTER:
                cell.pseudoClassStateChanged(DRAG_OVER_CENTER, true);
                break;
            case TOP:
                cell.pseudoClassStateChanged(DRAG_OVER_TOP, true);
                break;
        }
    }

    public static void setDroppingPseudoClasses(Cell<?> cell) {
        removeDroppingPseudoClasses(cell);
        cell.pseudoClassStateChanged(DRAG_OVER_CENTER, true);
    }

    public static void removeDroppingPseudoClasses(Cell<?> cell) {
        removePseudoClasses(cell, DRAG_OVER_BOTTOM, DRAG_OVER_CENTER, DRAG_OVER_TOP);
    }

    /// If needed, truncates a given string to `maxCharacters`, adding `ellipsisString` instead.
    ///
    /// @param text             text which should be truncated, if needed
    /// @param maxCharacters    maximum amount of characters which the resulting text should have, including the `ellipsisString`; if set to -1, then the default length of 75 characters will be used
    /// @param ellipsisString   string which should be used for indicating the truncation
    /// @param ellipsisPosition location in the given text where the truncation should be performed
    /// @return the new, truncated string
    public static String truncateString(String text, int maxCharacters, String ellipsisString, EllipsisPosition ellipsisPosition) {
        if (text == null || text.isEmpty()) {
            return text; // return original
        }

        if (ellipsisString == null) {
            ellipsisString = "";
        }

        if (maxCharacters == -1) {
            maxCharacters = 75; // default
        }

        maxCharacters = Math.max(ellipsisString.length(), maxCharacters);

        if (text.length() > maxCharacters) {
            // truncation necessary
            return switch (ellipsisPosition) {
                case BEGINNING ->
                        ellipsisString + text.substring(text.length() - (maxCharacters - ellipsisString.length()));
                case CENTER -> {
                    int partialLength = (int) Math.floor((maxCharacters - ellipsisString.length()) / 2f);
                    yield text.substring(0, partialLength) + ellipsisString + text.substring(text.length() - partialLength);
                }
                case ENDING ->
                        text.substring(0, maxCharacters - ellipsisString.length()) + ellipsisString;
            };
        }

        return text;
    }
}
