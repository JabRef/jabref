package org.jabref.gui.collab.groupchange;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.jabref.gui.collab.DatabaseChange;
import org.jabref.gui.collab.DatabaseChangeResolverFactory;
import org.jabref.logic.bibtex.comparator.GroupDiff;
import org.jabref.logic.exporter.GroupSerializer;
import org.jabref.logic.groups.GroupsFactory;
import org.jabref.logic.l10n.Localization;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.groups.GroupTreeNode;
import org.jabref.model.metadata.event.MetaDataChangeSource;
import org.jabref.model.undo.CompoundEdit;
import org.jabref.model.undo.UndoableGroupTreeChange;

public final class GroupChange extends DatabaseChange {
    private final GroupDiff groupDiff;

    public GroupChange(GroupDiff groupDiff, BibDatabaseContext databaseContext, DatabaseChangeResolverFactory databaseChangeResolverFactory) {
        super(databaseContext, databaseChangeResolverFactory);
        this.groupDiff = groupDiff;
        setChangeName(groupDiff.originalGroupRoot().isEmpty() ? Localization.lang("Removed all groups")
                                                              : Localization.lang("Modified groups tree"));
    }

    @Override
    public void applyChange(CompoundEdit undoEdit) {
        // Before the root below is installed: a library that had no groups has to end up with none
        // again when this change is undone, not with the empty root accepting it created.
        Optional<GroupTreeNode> before = databaseContext.getMetaData().getGroups().map(GroupTreeNode::copySubtree);

        GroupTreeNode root = databaseContext.getMetaData().getGroups().orElseGet(() -> {
            GroupTreeNode groupTreeNode = new GroupTreeNode(GroupsFactory.createAllEntriesGroup());
            databaseContext.getMetaData().setGroups(groupTreeNode, MetaDataChangeSource.JOURNAL);
            return groupTreeNode;
        });

        GroupTreeNode newRoot = groupDiff.newGroupRoot().orElseGet(() -> new GroupTreeNode(GroupsFactory.createAllEntriesGroup()));
        // change root group, even though it'll be AllEntries anyway
        root.setGroup(newRoot.getGroup(), false, false, List.of());
        updateChildren(root, newRoot);
        // Recorded as the whole tree, like every other group operation: a record that holds nodes
        // is undone silently once a later operation installs a fresh tree, and those nodes are then
        // no longer the ones the library holds.
        undoEdit.addEdit(new UndoableGroupTreeChange(
                databaseContext.getMetaData(), before, databaseContext.getMetaData().getGroups()));
    }

    /// Makes the children of `current` those of `target`, keeping the nodes of unchanged groups: the group panel
    /// recomputes the entries of every node that is new to it, which for a search group means running its query.
    private static void updateChildren(GroupTreeNode current, GroupTreeNode target) {
        List<GroupTreeNode> unmatched = new ArrayList<>(current.getChildren());
        List<GroupTreeNode> kept = new ArrayList<>();
        List<GroupTreeNode> desired = new ArrayList<>();
        for (GroupTreeNode targetChild : target.getChildren()) {
            String definition = definitionOf(targetChild);
            Optional<GroupTreeNode> unchanged = unmatched.stream().filter(child -> definitionOf(child).equals(definition)).findFirst();
            unchanged.ifPresentOrElse(child -> {
                unmatched.remove(indexOf(unmatched, child));
                updateChildren(child, targetChild);
                kept.add(child);
                desired.add(child);
            }, () -> desired.add(targetChild.copySubtree()));
        }

        for (int i = current.getNumberOfChildren() - 1; i >= 0; i--) {
            if (indexOf(kept, current.getChildren().get(i)) == -1) {
                current.removeChild(i);
            }
        }
        for (int i = 0; i < desired.size(); i++) {
            GroupTreeNode child = desired.get(i);
            int position = indexOf(current.getChildren(), child);
            if (position == i) {
                continue;
            }
            if (position != -1) {
                current.removeChild(position);
            }
            current.addChild(child, i);
        }
    }

    /// The group as written to the library file, without its subgroups. Unlike equality, this covers details such as the color.
    private static String definitionOf(GroupTreeNode node) {
        return new GroupSerializer().serializeTree(GroupTreeNode.fromGroup(node.getGroup())).getFirst();
    }

    /// By identity, since siblings can be equal
    private static int indexOf(List<GroupTreeNode> nodes, GroupTreeNode node) {
        for (int i = 0; i < nodes.size(); i++) {
            if (nodes.get(i) == node) {
                return i;
            }
        }
        return -1;
    }

    public GroupDiff getGroupDiff() {
        return groupDiff;
    }
}
