package org.jabref.gui.collab.groupchange;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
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

import com.google.common.collect.Comparators;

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
        // Siblings can be equal, so nodes are told apart by identity
        Map<String, Deque<GroupTreeNode>> unmatched = new HashMap<>();
        for (GroupTreeNode child : current.getChildren()) {
            unmatched.computeIfAbsent(definitionOf(child), _ -> new ArrayDeque<>()).add(child);
        }
        Map<GroupTreeNode, Integer> positions = new IdentityHashMap<>();
        List<GroupTreeNode> added = new ArrayList<>();
        for (GroupTreeNode targetChild : target.getChildren()) {
            GroupTreeNode child = Optional.ofNullable(unmatched.get(definitionOf(targetChild)))
                                          .map(Deque::poll)
                                          .orElse(null);
            if (child == null) {
                child = targetChild.copySubtree();
                added.add(child);
            } else {
                updateChildren(child, targetChild);
            }
            positions.put(child, positions.size());
        }

        for (int i = current.getNumberOfChildren() - 1; i >= 0; i--) {
            if (!positions.containsKey(current.getChildren().get(i))) {
                current.removeChild(i);
            }
        }
        // Reordered in place: the group panel would take a node removed and added again for a new one
        Comparator<GroupTreeNode> byPosition = Comparator.comparing(positions::get);
        if (!Comparators.isInOrder(current.getChildren(), byPosition)) {
            current.reorderChildren(byPosition);
        }
        // Inserted where they belong: appended and sorted into place, they would reorder their siblings, and the
        // group panel drops its selection on a reordering
        added.forEach(child -> current.addChild(child, positions.get(child)));
    }

    /// The group as written to the library file, without its subgroups. Unlike equality, this covers details such as the color.
    private static String definitionOf(GroupTreeNode node) {
        return new GroupSerializer().serializeTree(GroupTreeNode.fromGroup(node.getGroup())).getFirst();
    }

    public GroupDiff getGroupDiff() {
        return groupDiff;
    }
}
