package org.jabref.logic.bibtex.comparator;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;

import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.groups.AllEntriesGroup;
import org.jabref.model.groups.AutomaticGroup;
import org.jabref.model.groups.GroupHierarchyType;
import org.jabref.model.groups.GroupTreeNode;
import org.jabref.model.groups.SearchGroup;

import org.jspecify.annotations.NullMarked;

/// A snapshot of one group before any decisions in Review backup are applied.
@NullMarked
public record GroupMembershipDiff(
        List<String> path,
        OptionalInt originalCount,
        OptionalInt newCount,
        Change change,
        List<BibEntry> added,
        List<BibEntry> removed,
        List<BibEntry> addedToLibrary,
        List<BibEntry> removedFromLibrary) {

    public enum Change {
        ADDED, CHANGED, REMOVED, UNCHANGED
    }

    public GroupMembershipDiff {
        path = List.copyOf(path);
        added = List.copyOf(added);
        removed = List.copyOf(removed);
        addedToLibrary = List.copyOf(addedToLibrary);
        removedFromLibrary = List.copyOf(removedFromLibrary);
    }

    public record Comparison(List<GroupMembershipDiff> memberships, boolean highlightGroupChanges) {
        public static final Comparison EMPTY = new Comparison(List.of(), false);

        public Comparison {
            memberships = List.copyOf(memberships);
        }
    }

    // Membership can change even for entries unchanged by the database diff.
    private record EntryPair(BibEntry originalEntry, BibEntry newEntry) {
    }

    public static List<GroupMembershipDiff> compare(BibDatabaseContext original, BibDatabaseContext backup, BibDatabaseDiff differences) {
        return compareForBackup(original, backup, differences).memberships();
    }

    public static Comparison compareForBackup(BibDatabaseContext original, BibDatabaseContext backup, BibDatabaseDiff differences) {
        boolean showTree = differences.getMetaDataDifferences().flatMap(MetaDataDiff::getGroupDifferences).isPresent();
        List<BibEntryDiff> entries = differences.getEntryDifferences();
        if (!showTree && entries.isEmpty()) {
            return Comparison.EMPTY;
        }

        List<EntryPair> pairs = new ArrayList<>();
        Set<String> changedIds = new HashSet<>();
        List<BibEntry> created = new ArrayList<>();
        List<BibEntry> deleted = new ArrayList<>();
        for (BibEntryDiff entry : entries) {
            switch (entry) {
                case BibEntryDiff.Added addition ->
                        created.add(addition.newEntry());
                case BibEntryDiff.Deleted deletion -> {
                    changedIds.add(deletion.originalEntry().getId());
                    deleted.add(deletion.originalEntry());
                }
                case BibEntryDiff.Modified modification -> {
                    changedIds.add(modification.originalEntry().getId());
                    pairs.add(new EntryPair(modification.originalEntry(), modification.newEntry()));
                }
            }
        }
        if (!showTree && pairs.isEmpty()) {
            return Comparison.EMPTY;
        }

        if (showTree) {
            // Parent rules can change membership for exact matches omitted by BibDatabaseDiff.
            original.getDatabase().getEntries().stream()
                    .filter(entry -> !changedIds.contains(entry.getId()))
                    .forEach(entry -> pairs.add(new EntryPair(entry, entry)));
        }

        var before = index(original);
        var after = index(backup);
        var paths = new LinkedHashSet<>(before.keySet());
        paths.addAll(after.keySet());
        List<GroupMembershipDiff> result = new ArrayList<>();
        boolean sourceChange = false;
        for (List<String> path : paths) {
            var left = Optional.ofNullable(before.get(path));
            var right = Optional.ofNullable(after.get(path));
            if (left.isEmpty() || right.isEmpty()) {
                result.add(new GroupMembershipDiff(path, count(left, original), count(right, backup),
                        left.isEmpty() ? Change.ADDED : Change.REMOVED, List.of(), List.of(), List.of(), List.of()));
                continue;
            }

            GroupTreeNode oldGroup = left.orElseThrow();
            GroupTreeNode newGroup = right.orElseThrow();
            boolean oldAvailable = canEvaluateMembership(oldGroup);
            boolean newAvailable = canEvaluateMembership(newGroup);
            List<BibEntry> added = new ArrayList<>();
            List<BibEntry> removed = new ArrayList<>();

            // Membership changes require reliable matches on both sides.
            if (oldAvailable && newAvailable) {
                var oldMatcher = oldGroup.getSearchMatcher();
                var newMatcher = newGroup.getSearchMatcher();
                for (EntryPair entry : pairs) {
                    boolean wasMember = oldMatcher.isMatch(entry.originalEntry());
                    boolean isMember = newMatcher.isMatch(entry.newEntry());
                    if (wasMember && !isMember) {
                        removed.add(entry.originalEntry());
                    } else if (!wasMember && isMember) {
                        added.add(entry.newEntry());
                    }
                }
            } else if (!showTree && result.isEmpty() && !sourceChange) {
                // Preserve the previous source display trigger without reporting unreliable memberships.
                var oldMatcher = oldGroup.getSearchMatcher();
                var newMatcher = newGroup.getSearchMatcher();
                sourceChange = pairs.stream().anyMatch(entry ->
                        oldMatcher.isMatch(entry.originalEntry()) != newMatcher.isMatch(entry.newEntry()));
            }

            boolean membersChanged = !added.isEmpty() || !removed.isEmpty();
            if (!showTree && !membersChanged) {
                continue;
            }

            OptionalInt oldCount = count(left, original);
            OptionalInt newCount = count(right, backup);
            List<BibEntry> createdMembers = newAvailable ? newGroup.findMatches(created) : List.of();
            List<BibEntry> deletedMembers = oldAvailable ? oldGroup.findMatches(deleted) : List.of();
            boolean changed = membersChanged || !createdMembers.isEmpty() || !deletedMembers.isEmpty()
                    || (oldAvailable && newAvailable && !oldCount.equals(newCount))
                    || !oldGroup.getGroup().equals(newGroup.getGroup());
            result.add(new GroupMembershipDiff(path, oldCount, newCount, changed ? Change.CHANGED : Change.UNCHANGED,
                    added, removed, createdMembers, deletedMembers));
        }
        return new Comparison(result, !result.isEmpty() || sourceChange);
    }

    public boolean hasEntryChanges() {
        return !added.isEmpty() || !removed.isEmpty() || !addedToLibrary.isEmpty() || !removedFromLibrary.isEmpty();
    }

    public boolean affects(BibEntry original, BibEntry backup) {
        return removed.stream().anyMatch(entry -> entry.getId().equals(original.getId()))
                || added.stream().anyMatch(entry -> entry.getId().equals(backup.getId()));
    }

    private static Map<List<String>, GroupTreeNode> index(BibDatabaseContext library) {
        Map<List<String>, GroupTreeNode> groups = new LinkedHashMap<>();
        library.getMetaData().getGroups().stream().flatMap(GroupTreeNode::iterateOverTree)
               .forEach(node -> groups.putIfAbsent(pathOf(node), node));
        return groups;
    }

    public static List<String> pathOf(GroupTreeNode node) {
        return node.getPathFromRoot().stream().map(GroupTreeNode::getName).toList();
    }

    private static boolean canEvaluateMembership(GroupTreeNode node) {
        return canEvaluateMembership(node, node.getGroup().getHierarchicalContext());
    }

    private static boolean canEvaluateMembership(GroupTreeNode node, GroupHierarchyType originalContext) {
        var group = node.getGroup();
        if (group instanceof SearchGroup || group instanceof AutomaticGroup) {
            return false;
        }

        // Follow the same traversal boundaries as GroupTreeNode.getSearchMatcher().
        return switch (group.getHierarchicalContext()) {
            case INDEPENDENT ->
                    true;
            case REFINING ->
                    originalContext == GroupHierarchyType.INCLUDING
                            || node.getParent()
                                   .map(parent -> canEvaluateMembership(parent, originalContext))
                                   .orElse(true);
            case INCLUDING ->
                    originalContext == GroupHierarchyType.REFINING
                            || node.getChildren().stream()
                                   .allMatch(child -> canEvaluateMembership(child, originalContext));
        };
    }

    private static OptionalInt count(Optional<GroupTreeNode> node, BibDatabaseContext library) {
        // Search results and automatically generated subgroups aren't populated while a backup is loading.
        return node.stream()
                   .filter(GroupMembershipDiff::canEvaluateMembership)
                   .mapToInt(group -> group.getGroup() instanceof AllEntriesGroup
                                      ? library.getDatabase().getEntries().size()
                                      : Math.toIntExact(library.getDatabase().getEntries().stream().filter(group.getSearchMatcher()::isMatch).count()))
                   .findFirst();
    }
}
