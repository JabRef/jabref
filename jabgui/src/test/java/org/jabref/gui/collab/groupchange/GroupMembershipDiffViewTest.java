package org.jabref.gui.collab.groupchange;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

import javafx.scene.control.CheckBox;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import org.jabref.gui.mergeentries.threewaymerge.diffhighlighter.DiffHighlighter;
import org.jabref.gui.mergeentries.threewaymerge.diffhighlighter.DiffTextArea;
import org.jabref.gui.testutils.JavaFxExtension;
import org.jabref.logic.bibtex.comparator.GroupMembershipDiff;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.groups.AllEntriesGroup;
import org.jabref.model.groups.ExplicitGroup;
import org.jabref.model.groups.GroupHierarchyType;
import org.jabref.model.groups.GroupTreeNode;

import jfx.incubator.scene.control.richtext.TextPos;
import jfx.incubator.scene.control.richtext.model.StyleAttributeMap;
import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.parallel.ResourceLock;

import static org.junit.jupiter.api.Assertions.assertEquals;

@NullMarked
@ResourceLock("Localization.lang")
@ExtendWith(JavaFxExtension.class)
class GroupMembershipDiffViewTest {
    // [utest->req~jabgui.backup.group-membership~1]
    @Test
    void showsCountsAndSwappedKeysInExistingPanels() {
        JavaFxExtension.invokeAndWait(() -> {
            GroupTreeNode root = GroupTreeNode.fromGroup(new AllEntriesGroup("All entries"));
            root.addSubgroup(new ExplicitGroup("AI", GroupHierarchyType.INDEPENDENT, ','));
            var rows = List.of(
                    new GroupMembershipDiff(List.of("All entries"), OptionalInt.of(3), OptionalInt.of(3),
                            GroupMembershipDiff.Change.UNCHANGED, List.of(), List.of(), List.of(), List.of()),
                    new GroupMembershipDiff(List.of("All entries", "AI"), OptionalInt.of(2), OptionalInt.of(2),
                            GroupMembershipDiff.Change.CHANGED, List.of(new BibEntry().withCitationKey("C")), List.of(new BibEntry().withCitationKey("B")), List.of(), List.of()));
            SplitPane pane = GroupChangeDetailsView.createGroupDiffSplitPane(Optional.of(root), Optional.of(root),
                    "Saved", "Backup", DiffHighlighter.BasicDiffMethod.CHARS, rows);
            VBox content = (VBox) pane.getItems().getFirst();
            SplitPane comparison = (SplitPane) content.getChildren().getFirst();
            var left = area(comparison, 0);
            var right = area(comparison, 1);
            String tree = "All entries (3)\n|  AI (2)\n";
            assertEquals(tree, left.getText());
            assertEquals(tree, right.getText());
            assertEquals(StyleAttributeMap.EMPTY, left.getStyleAttributeMap(TextPos.ZERO, false));
            assertEquals(StyleAttributeMap.of(StyleAttributeMap.TEXT_HIGHLIGHT_2, true), left.getStyleAttributeMap(TextPos.ofLeading(1, 3), false));
            assertEquals(StyleAttributeMap.of(StyleAttributeMap.TEXT_HIGHLIGHT_2, true), right.getStyleAttributeMap(TextPos.ofLeading(1, 3), false));

            CheckBox show = (CheckBox) ((HBox) content.getChildren().getLast()).getChildren().getLast();
            show.fire();
            assertEquals(tree + "|     Removed from group: B\n", left.getText());
            assertEquals(tree + "|     Added to group: C\n", right.getText());
            show.fire();
            assertEquals(tree, right.getText());
            show.fire();
            assertEquals(tree + "|     Added to group: C\n", right.getText());
        });
    }

    @Test
    void addingDetailsOnOppositeSidesKeepsMatchingGroupsAligned() {
        JavaFxExtension.invokeAndWait(() -> {
            GroupTreeNode root = GroupTreeNode.fromGroup(new AllEntriesGroup("All entries"));
            root.addSubgroup(new ExplicitGroup("AI", GroupHierarchyType.INDEPENDENT, ','));
            root.addSubgroup(new ExplicitGroup("MI", GroupHierarchyType.INDEPENDENT, ','));
            var rows = List.of(
                    new GroupMembershipDiff(List.of("All entries"), OptionalInt.of(3), OptionalInt.of(3),
                            GroupMembershipDiff.Change.UNCHANGED, List.of(), List.of(), List.of(), List.of()),
                    new GroupMembershipDiff(List.of("All entries", "AI"), OptionalInt.of(2), OptionalInt.of(1),
                            GroupMembershipDiff.Change.CHANGED, List.of(), List.of(new BibEntry().withCitationKey("A")), List.of(), List.of()),
                    new GroupMembershipDiff(List.of("All entries", "MI"), OptionalInt.of(0), OptionalInt.of(1),
                            GroupMembershipDiff.Change.CHANGED, List.of(new BibEntry().withCitationKey("C")), List.of(), List.of(), List.of()));
            SplitPane pane = GroupChangeDetailsView.createGroupDiffSplitPane(Optional.of(root), Optional.of(root),
                    "Saved", "Backup", DiffHighlighter.BasicDiffMethod.CHARS, rows);
            VBox content = (VBox) pane.getItems().getFirst();
            SplitPane comparison = (SplitPane) content.getChildren().getFirst();
            CheckBox show = (CheckBox) ((HBox) content.getChildren().getLast()).getChildren().getLast();
            show.fire();
            var left = area(comparison, 0);
            var right = area(comparison, 1);
            assertEquals("All entries (3)\n|  AI (2)\n|     Removed from group: A\n|  MI (0)\n\n", left.getText());
            assertEquals("All entries (3)\n|  AI (1)\n\n|  MI (1)\n|     Added to group: C\n", right.getText());
            assertEquals(TextPos.ZERO, left.getCaretPosition());
            assertEquals(TextPos.ZERO, right.getCaretPosition());
            assertEquals(StyleAttributeMap.of(StyleAttributeMap.TEXT_HIGHLIGHT_2, true), right.getStyleAttributeMap(TextPos.ofLeading(3, 3), false));
        });
    }

    @Test
    void highlightsWholeAddedAndRemovedNames() {
        JavaFxExtension.invokeAndWait(() -> {
            var oldGroup = new GroupTreeNode(new ExplicitGroup("AI old", GroupHierarchyType.INDEPENDENT, ','));
            var newGroup = new GroupTreeNode(new ExplicitGroup("AI new", GroupHierarchyType.INDEPENDENT, ','));
            var rows = List.of(
                    new GroupMembershipDiff(List.of("AI old"), OptionalInt.of(2), OptionalInt.empty(),
                            GroupMembershipDiff.Change.REMOVED, List.of(), List.of(), List.of(), List.of()),
                    new GroupMembershipDiff(List.of("AI new"), OptionalInt.empty(), OptionalInt.of(3),
                            GroupMembershipDiff.Change.ADDED, List.of(), List.of(), List.of(), List.of()));
            var view = new GroupMembershipDiffView(
                    rows, Optional.of(oldGroup), Optional.of(newGroup));
            var area = new DiffTextArea();
            view.render(area, true, false);
            assertEquals("AI old (2)\n", area.getText());
            assertEquals(StyleAttributeMap.of(StyleAttributeMap.TEXT_HIGHLIGHT_1, true), area.getStyleAttributeMap(TextPos.ZERO, false));
            view.render(area, false, false);
            assertEquals("AI new (3)\n", area.getText());
            assertEquals(DiffTextArea.ADDITION, area.getStyleAttributeMap(TextPos.ZERO, false));
        });
    }

    @Test
    void insertedGroupKeepsFollowingGroupAligned() {
        JavaFxExtension.invokeAndWait(() -> {
            var saved = GroupTreeNode.fromGroup(new AllEntriesGroup("All entries"));
            var backup = GroupTreeNode.fromGroup(new AllEntriesGroup("All entries"));
            saved.addSubgroup(new ExplicitGroup("AI", GroupHierarchyType.INDEPENDENT, ','));
            saved.addSubgroup(new ExplicitGroup("ML", GroupHierarchyType.INDEPENDENT, ','));
            backup.addSubgroup(new ExplicitGroup("AI", GroupHierarchyType.INDEPENDENT, ','));
            backup.addSubgroup(new ExplicitGroup("New", GroupHierarchyType.INDEPENDENT, ','));
            backup.addSubgroup(new ExplicitGroup("ML", GroupHierarchyType.INDEPENDENT, ','));

            var rows = List.of(
                    new GroupMembershipDiff(List.of("All entries"), OptionalInt.of(3), OptionalInt.of(3),
                            GroupMembershipDiff.Change.UNCHANGED, List.of(), List.of(), List.of(), List.of()),
                    new GroupMembershipDiff(List.of("All entries", "AI"), OptionalInt.of(2), OptionalInt.of(2),
                            GroupMembershipDiff.Change.UNCHANGED, List.of(), List.of(), List.of(), List.of()),
                    new GroupMembershipDiff(List.of("All entries", "ML"), OptionalInt.of(1), OptionalInt.of(1),
                            GroupMembershipDiff.Change.UNCHANGED, List.of(), List.of(), List.of(), List.of()),
                    new GroupMembershipDiff(List.of("All entries", "New"), OptionalInt.empty(), OptionalInt.of(0),
                            GroupMembershipDiff.Change.ADDED, List.of(), List.of(), List.of(), List.of()));

            var view = new GroupMembershipDiffView(rows, Optional.of(saved), Optional.of(backup));
            var area = new DiffTextArea();

            view.render(area, true, false);
            assertEquals("All entries (3)\n|  AI (2)\n\n|  ML (1)\n", area.getText());

            view.render(area, false, false);
            assertEquals("All entries (3)\n|  AI (2)\n|  New (0)\n|  ML (1)\n", area.getText());
            assertEquals(DiffTextArea.ADDITION, area.getStyleAttributeMap(TextPos.ofLeading(2, 3), false));
            assertEquals(StyleAttributeMap.EMPTY, area.getStyleAttributeMap(TextPos.ofLeading(3, 3), false));
        });
    }

    @Test
    void movingFirstGroupToEndHighlightsOnlyThatGroupOnBothSides() {
        JavaFxExtension.invokeAndWait(() -> {
            var saved = GroupTreeNode.fromGroup(new AllEntriesGroup("All entries"));
            var backup = GroupTreeNode.fromGroup(new AllEntriesGroup("All entries"));
            for (String name : List.of("AI", "ML", "NLP")) {
                saved.addSubgroup(new ExplicitGroup(name, GroupHierarchyType.INDEPENDENT, ','));
            }
            for (String name : List.of("ML", "NLP", "AI")) {
                backup.addSubgroup(new ExplicitGroup(name, GroupHierarchyType.INDEPENDENT, ','));
            }
            var rows = saved.iterateOverTree()
                            .map(node -> new GroupMembershipDiff(GroupMembershipDiff.pathOf(node), OptionalInt.of(0), OptionalInt.of(0),
                                    GroupMembershipDiff.Change.UNCHANGED, List.of(), List.of(), List.of(), List.of()))
                            .toList();
            var view = new GroupMembershipDiffView(rows, Optional.of(saved), Optional.of(backup));
            var area = new DiffTextArea();
            var updated = StyleAttributeMap.of(StyleAttributeMap.TEXT_HIGHLIGHT_2, true);

            view.render(area, true, false);
            assertEquals("All entries (0)\n|  AI (0)\n|  ML (0)\n|  NLP (0)\n\n", area.getText());
            assertEquals(updated, area.getStyleAttributeMap(TextPos.ofLeading(1, 3), false));
            assertEquals(StyleAttributeMap.EMPTY, area.getStyleAttributeMap(TextPos.ofLeading(2, 3), false));
            assertEquals(StyleAttributeMap.EMPTY, area.getStyleAttributeMap(TextPos.ofLeading(3, 3), false));

            view.render(area, false, false);
            assertEquals("All entries (0)\n\n|  ML (0)\n|  NLP (0)\n|  AI (0)\n", area.getText());
            assertEquals(updated, area.getStyleAttributeMap(TextPos.ofLeading(4, 3), false));
            assertEquals(StyleAttributeMap.EMPTY, area.getStyleAttributeMap(TextPos.ofLeading(2, 3), false));
            assertEquals(StyleAttributeMap.EMPTY, area.getStyleAttributeMap(TextPos.ofLeading(3, 3), false));
        });
    }

    private DiffTextArea area(SplitPane comparison, int side) {
        VBox container = (VBox) comparison.getItems().get(side);
        return (DiffTextArea) ((ScrollPane) container.getChildren().getLast()).getContent();
    }
}
