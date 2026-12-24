package org.jabref.logic.bibtex.comparator;

import java.util.Optional;

import org.jabref.logic.exporter.GroupSerializer;
import org.jabref.model.groups.GroupTreeNode;
import org.jabref.model.metadata.MetaData;

import org.jspecify.annotations.NullMarked;

/// A difference between the group trees of two libraries. A root is empty when the library has no groups.
@NullMarked
public record GroupDiff(Optional<GroupTreeNode> originalGroupRoot, Optional<GroupTreeNode> newGroupRoot) {
    /// This method only detects whether a change took place or not. It does not determine the type of change. This would
    /// be possible, but difficult to do properly, so we rather only report the change.
    public static Optional<GroupDiff> compare(MetaData originalMetaData, MetaData newMetaData) {
        final Optional<GroupTreeNode> originalGroups = originalMetaData.getGroups();
        final Optional<GroupTreeNode> newGroups = newMetaData.getGroups();

        if (originalGroups.equals(newGroups) && isWrittenAlike(originalGroups, newGroups)) {
            return Optional.empty();
        } else {
            return Optional.of(new GroupDiff(originalGroups, newGroups));
        }
    }

    /// Equality leaves out details such as the color for some types of groups, but the library file holds them.
    private static boolean isWrittenAlike(Optional<GroupTreeNode> originalGroups, Optional<GroupTreeNode> newGroups) {
        GroupSerializer serializer = new GroupSerializer();
        return originalGroups.map(serializer::serializeTree).equals(newGroups.map(serializer::serializeTree));
    }
}
