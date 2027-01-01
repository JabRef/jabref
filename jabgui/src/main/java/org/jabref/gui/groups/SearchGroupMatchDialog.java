package org.jabref.gui.groups;

import javafx.geometry.Insets;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import org.jabref.gui.icon.IconTheme;
import org.jabref.gui.util.BaseDialog;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.search.SearchMatchExplanation;
import org.jabref.model.entry.BibEntry;

import org.jspecify.annotations.NullMarked;

@NullMarked
class SearchGroupMatchDialog extends BaseDialog<Void> {
    SearchGroupMatchDialog(String groupName, BibEntry entry, SearchMatchExplanation explanation) {
        setTitle(Localization.lang("Search group match"));
        String entryName = entry.getCitationKey().or(entry::getTitle).orElse(Localization.lang("Untitled"));
        Label summary = wrappedLabel(explanation.matches()
                                     ? Localization.lang("%0 matches the search for \"%1\"", entryName, groupName)
                                     : Localization.lang("%0 does not match the search for \"%1\"", entryName, groupName));
        summary.getStyleClass().addAll("h4", "bold");

        VBox content = new VBox(12, summary, wrappedLabel(explanation.expression()));
        content.setPadding(new Insets(12));
        if (!explanation.conditions().isEmpty()) {
            GridPane grid = new GridPane(24, 10);
            Label conditionHeader = new Label(Localization.lang("Condition"));
            Label resultHeader = new Label(Localization.lang("Result"));
            conditionHeader.getStyleClass().add("bold");
            resultHeader.getStyleClass().add("bold");
            grid.addRow(0, conditionHeader, resultHeader);
            for (SearchMatchExplanation.Condition condition : explanation.conditions()) {
                Label expression = wrappedLabel(condition.expression());
                GridPane.setHgrow(expression, Priority.ALWAYS);
                Label result = condition.matches()
                               ? new Label(Localization.lang("Matches"), IconTheme.JabRefIcons.SUCCESS.getGraphicNode())
                               : new Label(Localization.lang("No match"), IconTheme.JabRefIcons.CLOSE.getGraphicNode());
                result.setMinWidth(Region.USE_PREF_SIZE);
                result.getStyleClass().add(condition.matches() ? "text-success" : "text-muted");
                grid.addRow(grid.getRowCount(), expression, result);
            }
            content.getChildren().addAll(new Separator(), grid);
        }

        ScrollPane scrollPane = new ScrollPane(content);
        scrollPane.setFitToWidth(true);
        scrollPane.setPrefViewportWidth(500);
        scrollPane.setMaxHeight(400);
        getDialogPane().setContent(scrollPane);
        getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
    }

    private static Label wrappedLabel(String text) {
        Label label = new Label(text);
        label.setWrapText(true);
        label.setMinWidth(0);
        label.setMinHeight(Region.USE_PREF_SIZE);
        return label;
    }
}
