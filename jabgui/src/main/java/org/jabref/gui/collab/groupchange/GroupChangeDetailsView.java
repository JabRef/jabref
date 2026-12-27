package org.jabref.gui.collab.groupchange;

import java.util.List;
import java.util.Optional;

import javafx.geometry.Orientation;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.SplitPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import org.jabref.gui.collab.DatabaseChangeDetailsView;
import org.jabref.gui.mergeentries.threewaymerge.diffhighlighter.DiffHighlighter;
import org.jabref.gui.mergeentries.threewaymerge.diffhighlighter.DiffTextArea;
import org.jabref.gui.mergeentries.threewaymerge.diffhighlighter.SplitDiffHighlighter;
import org.jabref.gui.theme.StyleClasses;
import org.jabref.logic.bibtex.comparator.GroupMembershipDiff;
import org.jabref.logic.l10n.Localization;
import org.jabref.model.groups.GroupTreeNode;

import org.jspecify.annotations.NullMarked;

@NullMarked
public final class GroupChangeDetailsView extends DatabaseChangeDetailsView {

    public GroupChangeDetailsView(GroupChange groupChange) {
        this(groupChange, List.of());
    }

    public GroupChangeDetailsView(GroupChange groupChange, List<GroupMembershipDiff> memberships) {
        this(groupChange,
                Localization.lang("%0. Accepting the change replaces the complete groups tree with the externally modified groups tree.", groupChange.getName()),
                Localization.lang("In JabRef"),
                Localization.lang("On disk"),
                DiffHighlighter.BasicDiffMethod.CHARS, memberships);
    }

    public GroupChangeDetailsView(GroupChange groupChange, String labelValue, String leftLabelText, String rightLabelText, DiffHighlighter.BasicDiffMethod diffMethod) {
        this(groupChange, labelValue, leftLabelText, rightLabelText, diffMethod, List.of());
    }

    private GroupChangeDetailsView(GroupChange groupChange, String labelValue, String leftLabelText, String rightLabelText,
                                   DiffHighlighter.BasicDiffMethod diffMethod, List<GroupMembershipDiff> memberships) {
        Label label = new Label(labelValue);
        label.setWrapText(true);

        SplitPane diffPane = createGroupDiffSplitPane(
                Optional.ofNullable(groupChange.getGroupDiff().getOriginalGroupRoot()),
                Optional.ofNullable(groupChange.getGroupDiff().getNewGroupRoot()),
                leftLabelText, rightLabelText, diffMethod, memberships);
        VBox container = new VBox(12, label, diffPane);
        VBox.setVgrow(diffPane, Priority.ALWAYS);
        setAllAnchorsAndAttachChild(container);
    }

    /// Creates a split pane showing differences in groups tree structure.
    ///
    /// @return Configured SplitPane showing groups differences
    public static SplitPane createGroupDiffSplitPane(Optional<GroupTreeNode> originalGroups, Optional<GroupTreeNode> newGroups, String leftLabelText, String rightLabelText, DiffHighlighter.BasicDiffMethod diffMethod) {
        return createGroupDiffSplitPane(originalGroups, newGroups, leftLabelText, rightLabelText, diffMethod, List.of());
    }

    public static SplitPane createGroupDiffSplitPane(Optional<GroupTreeNode> originalGroups, Optional<GroupTreeNode> newGroups,
                                                     String leftLabelText, String rightLabelText, DiffHighlighter.BasicDiffMethod diffMethod,
                                                     List<GroupMembershipDiff> memberships) {
        DiffTextArea jabrefTextArea = createConfiguredTextArea();
        DiffTextArea diskTextArea = createConfiguredTextArea();

        CheckBox showEntries = new CheckBox(Localization.lang("Show changed entries"));
        if (memberships.isEmpty()) {
            String jabRefContent = originalGroups.map(GroupChangeDetailsView::convertGroupTreeToString).orElse("");
            String diskContent = newGroups.map(GroupChangeDetailsView::convertGroupTreeToString).orElse("");

            jabrefTextArea.setText(jabRefContent);
            diskTextArea.setText(diskContent);

            if (originalGroups.isEmpty()) {
                diskTextArea.highlight(0, diskTextArea.getText().length(), DiffTextArea.ADDITION);
            } else {
                SplitDiffHighlighter highlighter = new SplitDiffHighlighter(jabrefTextArea, diskTextArea, diffMethod);
                highlighter.highlight();
            }
        } else {
            GroupMembershipDiffView view = new GroupMembershipDiffView(
                    memberships, originalGroups, newGroups);
            Runnable render = () -> {
                view.render(jabrefTextArea, true, showEntries.isSelected());
                view.render(diskTextArea, false, showEntries.isSelected());
            };
            render.run();
            showEntries.selectedProperty().addListener((_, _, _) -> render.run());
        }

        javafx.scene.Node leftContent = jabrefTextArea;
        javafx.scene.Node rightContent = diskTextArea;
        if (!memberships.isEmpty()) {
            jabrefTextArea.setUseContentHeight(true);
            diskTextArea.setUseContentHeight(true);
            javafx.scene.control.ScrollPane leftScrollPane = new javafx.scene.control.ScrollPane(jabrefTextArea);
            javafx.scene.control.ScrollPane rightScrollPane = new javafx.scene.control.ScrollPane(diskTextArea);
            leftScrollPane.setFitToWidth(true);
            rightScrollPane.setFitToWidth(true);
            leftScrollPane.vvalueProperty().bindBidirectional(rightScrollPane.vvalueProperty());
            leftContent = leftScrollPane;
            rightContent = rightScrollPane;
        }
        Label inJabRef = new Label(leftLabelText);
        inJabRef.getStyleClass().addAll(StyleClasses.CHANGE_VIEW_HEADER);
        Label onDisk = new Label(rightLabelText);
        onDisk.getStyleClass().addAll(StyleClasses.CHANGE_VIEW_HEADER);

        VBox leftContainer = new VBox(4, inJabRef, leftContent);
        VBox rightContainer = new VBox(4, onDisk, rightContent);
        VBox.setVgrow(leftContent, Priority.ALWAYS);
        VBox.setVgrow(rightContent, Priority.ALWAYS);

        SplitPane splitPane = new SplitPane(leftContainer, rightContainer);
        splitPane.setOrientation(Orientation.HORIZONTAL);
        splitPane.setDividerPositions(0.5);

        Label legendLabel = new Label(Localization.lang("Red: Removed, Blue: Changed, Green: Added"));
        legendLabel.getStyleClass().addAll(StyleClasses.CHANGE_VIEW_LEGEND);

        HBox footer = new HBox(16, legendLabel);
        if (memberships.stream().anyMatch(GroupMembershipDiff::hasEntryChanges)) {
            footer.getChildren().add(showEntries);
        }
        VBox resultContainer = new VBox(4, splitPane, footer);
        VBox.setVgrow(splitPane, Priority.ALWAYS);

        return new SplitPane(resultContainer);
    }

    /// Creates a configured text area for displaying diff content.
    ///
    /// @return Configured DiffTextArea
    private static DiffTextArea createConfiguredTextArea() {
        DiffTextArea textArea = new DiffTextArea();
        textArea.getStyleClass().add("lib-change-text-area");
        return textArea;
    }

    /// Converts a group tree to a string representation with indentation.
    ///
    /// @param node The root node of the group tree
    /// @return String representation of the group tree
    private static String convertGroupTreeToString(GroupTreeNode node) {
        StringBuilder builder = new StringBuilder();
        appendGroupTreeNode(node, builder, 0);
        return builder.toString();
    }

    /// Recursively appends a group tree node to the string builder.
    ///
    /// @param node    The current node to append
    /// @param builder The string builder to append to
    /// @param level   The current depth level in the tree (for indentation)
    private static void appendGroupTreeNode(GroupTreeNode node, StringBuilder builder, int level) {
        builder.repeat("|  ", level)
               .append(node.getName())
               .append("\n");

        for (GroupTreeNode child : node.getChildren()) {
            appendGroupTreeNode(child, builder, level + 1);
        }
    }
}
