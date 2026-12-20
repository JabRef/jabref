package org.jabref.logic.bibtex.comparator;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.groups.ExplicitGroup;
import org.jabref.model.groups.GroupTreeNode;

import org.jspecify.annotations.NullMarked;

@NullMarked
public record GroupMembershipDiff(
        String groupPath,
        int originalCount,
        int newCount,
        List<BibEntry> added,
        List<BibEntry> removed,
        List<BibEntry> addedToLibrary,
        List<BibEntry> removedFromLibrary) {

    public GroupMembershipDiff {
        added = List.copyOf(added);
        removed = List.copyOf(removed);
        addedToLibrary = List.copyOf(addedToLibrary);
        removedFromLibrary = List.copyOf(removedFromLibrary);
    }

    public static List<GroupMembershipDiff> compare(BibDatabaseContext original, BibDatabaseContext backup, List<BibEntryDiff> entryDiffs) {
        var originalRoot = original.getMetaData().getGroups();
        var backupRoot = backup.getMetaData().getGroups();
        if (originalRoot.isEmpty() || backupRoot.isEmpty()) {
            return List.of();
        }

        List<BibEntryDiff> changes = new ArrayList<>();
        List<BibEntry> created = new ArrayList<>();
        List<BibEntry> deleted = new ArrayList<>();
        for (BibEntryDiff diff : entryDiffs) {
            var before = Optional.ofNullable(diff.originalEntry());
            var after = Optional.ofNullable(diff.newEntry());
            if (before.isEmpty()) {
                after.ifPresent(created::add);
            } else if (after.isEmpty()) {
                before.ifPresent(deleted::add);
            } else if (!before.orElseThrow().getField(StandardField.GROUPS).equals(after.orElseThrow().getField(StandardField.GROUPS))) {
                changes.add(diff);
            }
        }
        if (changes.isEmpty()) {
            return List.of();
        }

        List<GroupMembershipDiff> result = new ArrayList<>();
        Map<List<String>, GroupTreeNode> backupGroups = new HashMap<>();
        for (GroupTreeNode group : backupRoot.orElseThrow().findChildrenSatisfying(node -> node.getGroup() instanceof ExplicitGroup)) {
            backupGroups.putIfAbsent(pathSegments(group), group);
        }

        for (GroupTreeNode group : originalRoot.orElseThrow().findChildrenSatisfying(node -> node.getGroup() instanceof ExplicitGroup)) {
            Optional.ofNullable(backupGroups.get(pathSegments(group)))
                    .ifPresent(backupGroup -> {

                        List<BibEntry> added = new ArrayList<>();
                        List<BibEntry> removed = new ArrayList<>();
                        for (BibEntryDiff change : changes) {
                            boolean wasMember = group.matches(change.originalEntry());
                            boolean isMember = backupGroup.matches(change.newEntry());
                            if (wasMember && !isMember) {
                                removed.add(change.originalEntry());
                            } else if (!wasMember && isMember) {
                                added.add(change.newEntry());
                            }
                        }

                        if (!added.isEmpty() || !removed.isEmpty()) {
                            result.add(new GroupMembershipDiff(group.getPath(),
                                    countMembers(group, original), countMembers(backupGroup, backup),
                                    added, removed, backupGroup.findMatches(created), group.findMatches(deleted)));
                        }
                    });
        }
        return List.copyOf(result);
    }

    // A name can contain the display separator " > ", so keep each level separate when matching groups.
    private static List<String> pathSegments(GroupTreeNode group) {
        return group.getPathFromRoot().stream().skip(1).map(GroupTreeNode::getName).toList();
    }

    private static int countMembers(GroupTreeNode group, BibDatabaseContext database) {
        return Math.toIntExact(database.getDatabase().getEntries().stream().filter(group.getSearchMatcher()::isMatch).count());
    }
}
