package org.jabref.gui.collab.groupchange;

import java.util.List;

import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TitledPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import org.jabref.logic.bibtex.comparator.GroupMembershipDiff;
import org.jabref.logic.l10n.Localization;
import org.jabref.model.entry.BibEntry;

import org.jspecify.annotations.NullMarked;

@NullMarked
public final class GroupMembershipDiffView extends ScrollPane {
    // Reserve room for the disclosure arrow and title padding on both sides.
    private static final int TITLE_INSETS = 64;

    /// [impl->req~jabgui.backup.group-membership~1]
    public GroupMembershipDiffView(List<GroupMembershipDiff> changes) {
        VBox groups = new VBox(4);
        for (GroupMembershipDiff change : changes) {
            groups.getChildren().add(createGroupPane(change));
        }
        setContent(groups);
        setFitToWidth(true);
        setMaxHeight(100);
        setHbarPolicy(ScrollBarPolicy.NEVER);
        setAccessibleText(Localization.lang("Group membership changes"));
    }

    @Override
    protected double computePrefHeight(double width) {
        // DialogPane sizes its header directly from prefHeight, ignoring maxHeight.
        return Math.min(super.computePrefHeight(width), getMaxHeight());
    }

    private TitledPane createGroupPane(GroupMembershipDiff change) {
        Label counts = new Label(GroupMembershipSummary.counts(change));
        counts.setWrapText(true);
        counts.setTooltip(new Tooltip(counts.getText()));
        counts.getStyleClass().add("bold");

        Label difference = new Label(GroupMembershipSummary.difference(change));
        difference.setWrapText(true);
        if (change.added().isEmpty() && change.addedToLibrary().isEmpty()) {
            difference.getStyleClass().add("text-danger");
        } else if (change.removed().isEmpty() && change.removedFromLibrary().isEmpty()) {
            difference.getStyleClass().add("text-success");
        }

        difference.setMinWidth(USE_PREF_SIZE);
        HBox summary = new HBox(12, counts, difference) {
            @Override
            protected double computePrefHeight(double width) {
                // TitledPane measures its graphic without a width, even when the labels wrap.
                return super.computePrefHeight(width < 0 ? getPrefWidth() : width);
            }
        };
        summary.setAlignment(Pos.CENTER_LEFT);
        VBox details = new VBox(4);
        TitledPane pane = new TitledPane();
        pane.getStyleClass().add("group-membership-change");
        summary.prefWidthProperty().bind(pane.widthProperty().subtract(TITLE_INSETS));
        pane.setGraphic(summary);
        pane.setAccessibleText(Localization.lang("%0, %1", counts.getText(), difference.getText()));
        pane.setContent(details);
        pane.setExpanded(false);
        pane.setAnimated(false);
        pane.expandedProperty().addListener((_, _, expanded) -> {
            if (expanded && details.getChildren().isEmpty()) {
                for (BibEntry entry : change.removed()) {
                    details.getChildren().add(detail(Localization.lang("Removed from group: %0", entryName(entry)), "text-danger"));
                }
                for (BibEntry entry : change.removedFromLibrary()) {
                    details.getChildren().add(detail(Localization.lang("Removed from library: %0", entryName(entry)), "text-danger"));
                }
                for (BibEntry entry : change.addedToLibrary()) {
                    details.getChildren().add(detail(Localization.lang("Added to library: %0", entryName(entry)), "text-success"));
                }
                for (BibEntry entry : change.added()) {
                    details.getChildren().add(detail(Localization.lang("Added to group: %0", entryName(entry)), "text-success"));
                }
            }
        });
        return pane;
    }

    private Label detail(String text, String style) {
        Label label = new Label(text);
        label.setWrapText(true);
        label.getStyleClass().add(style);
        return label;
    }

    private String entryName(BibEntry entry) {
        return entry.getTitle()
                    .map(title -> entry.getCitationKey().map(key -> Localization.lang("%0 [%1]", title, key)).orElse(title))
                    .or(entry::getCitationKey)
                    .orElseGet(() -> Localization.lang("Untitled"));
    }
}
