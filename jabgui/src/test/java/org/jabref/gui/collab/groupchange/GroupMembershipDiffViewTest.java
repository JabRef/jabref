package org.jabref.gui.collab.groupchange;

import java.util.List;

import javafx.scene.Scene;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.TitledPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import org.jabref.gui.testutils.JavaFxExtension;
import org.jabref.logic.bibtex.comparator.GroupMembershipDiff;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.StandardField;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.parallel.ResourceLock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@NullMarked
@ResourceLock("Localization.lang")
@ExtendWith(JavaFxExtension.class)
class GroupMembershipDiffViewTest {
    @Test
    void expandedGroupsScrollWithinTheDialogHeader() {
        JavaFxExtension.invokeAndWait(() -> {
            BibEntry paper = new BibEntry().withCitationKey("B");
            GroupMembershipDiff removal = new GroupMembershipDiff("AI research", 2, 1, List.of(), List.of(paper), List.of(), List.of());
            GroupMembershipDiff addition = new GroupMembershipDiff("ML research", 0, 1, List.of(paper), List.of(), List.of(), List.of());
            GroupMembershipDiffView view = new GroupMembershipDiffView(List.of(removal, addition));
            DialogPane dialog = new DialogPane();
            dialog.setHeader(view);
            new Scene(dialog, 820, 560);
            VBox groups = (VBox) view.getContent();
            groups.getChildren().forEach(group -> ((TitledPane) group).setExpanded(true));
            dialog.applyCss();
            dialog.layout();

            assertEquals(view.getMaxHeight(), view.getHeight());
            assertTrue(groups.getHeight() > view.getViewportBounds().getHeight());
        });
    }

    @Test
    void longGroupPathWrapsWithoutHidingCountsOrDifference() {
        JavaFxExtension.invokeAndWait(() -> {
            BibEntry paper = new BibEntry().withCitationKey("B");
            GroupMembershipDiff removal = new GroupMembershipDiff("Machine learning > ".repeat(8) + "AI research", 2, 1, List.of(), List.of(paper), List.of(), List.of());
            GroupMembershipDiffView view = new GroupMembershipDiffView(List.of(removal));
            new Scene(view, 540, 100);
            TitledPane group = (TitledPane) ((VBox) view.getContent()).getChildren().getFirst();
            HBox summary = (HBox) group.getGraphic();
            view.applyCss();
            view.layout();
            view.layout();

            Label counts = (Label) summary.getChildren().getFirst();
            Label difference = (Label) summary.getChildren().getLast();
            assertTrue(counts.getHeight() > counts.prefHeight(-1));
            assertFalse(counts.isTextTruncated());
            assertFalse(difference.isTextTruncated());
            assertTrue(summary.localToScene(summary.getLayoutBounds()).getMaxX() <= group.localToScene(group.getLayoutBounds()).getMaxX());
        });
    }

    @Test
    void showsSwapsAndDistinguishesLibraryDeletions() {
        JavaFxExtension.invokeAndWait(() -> {
            BibEntry deleted = new BibEntry().withCitationKey("C");
            BibEntry joined = new BibEntry().withField(StandardField.TITLE, "Paper B").withCitationKey("B");
            GroupMembershipDiff diff = new GroupMembershipDiff("AI research", 2, 2, List.of(joined), List.of(), List.of(), List.of(deleted));
            GroupMembershipDiffView view = new GroupMembershipDiffView(List.of(diff));
            TitledPane group = (TitledPane) ((VBox) view.getContent()).getChildren().getFirst();

            HBox summary = (HBox) group.getGraphic();
            Label difference = (Label) summary.getChildren().getLast();
            assertEquals("1 entry removed, 1 entry added", difference.getText());
            assertFalse(difference.getStyleClass().contains("text-danger"));
            assertFalse(difference.getStyleClass().contains("text-success"));
            group.setExpanded(true);
            VBox details = (VBox) group.getContent();
            assertEquals("Removed from library: C", ((Label) details.getChildren().getFirst()).getText());
            assertEquals("Added to group: Paper B [B]", ((Label) details.getChildren().getLast()).getText());
        });
    }

    @Test
    void expandsChangedGroupWithoutDuplicatingEntries() {
        // [utest->req~jabgui.backup.group-membership~1]
        JavaFxExtension.invokeAndWait(() -> {
            BibEntry paper = new BibEntry().withField(StandardField.TITLE, "Paper B");
            GroupMembershipDiff diff = new GroupMembershipDiff("AI research", 3, 2, List.of(), List.of(paper), List.of(), List.of());
            GroupMembershipDiffView view = new GroupMembershipDiffView(List.of(diff));
            TitledPane group = (TitledPane) ((VBox) view.getContent()).getChildren().getFirst();
            HBox summary = (HBox) group.getGraphic();
            Label counts = (Label) summary.getChildren().getFirst();
            Label difference = (Label) summary.getChildren().getLast();
            assertFalse(group.isExpanded());
            assertEquals("AI research — Saved library: 3 → Backup: 2", counts.getText());
            assertFalse(counts.getStyleClass().contains("text-danger"));
            assertEquals("1 entry removed", difference.getText());
            assertTrue(difference.getStyleClass().contains("text-danger"));

            group.setExpanded(true);
            group.setExpanded(false);
            group.setExpanded(true);

            VBox details = (VBox) group.getContent();
            assertEquals(1, details.getChildren().size());
            assertEquals("Removed from group: Paper B", ((Label) details.getChildren().getFirst()).getText());
        });
    }
}
