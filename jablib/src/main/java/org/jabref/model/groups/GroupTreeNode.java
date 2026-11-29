package org.jabref.model.groups;

import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;

import org.jabref.model.FieldChange;
import org.jabref.model.TreeNode;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.search.SearchMatcher;
import org.jabref.model.search.matchers.MatcherSet;
import org.jabref.model.search.matchers.MatcherSets;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/// A node in the groups tree that holds exactly one AbstractGroup.
public class GroupTreeNode extends TreeNode<GroupTreeNode> {

    public static final String PATH_DELIMITER = " > ";
    private static final Logger LOGGER = LoggerFactory.getLogger(GroupTreeNode.class);

    private final ObjectProperty<AbstractGroup> groupProperty = new SimpleObjectProperty<>();

    /// Creates this node and associates the specified group with it.
    ///
    /// @param group the group underlying this node
    public GroupTreeNode(AbstractGroup group) {
        super(GroupTreeNode.class);
        setGroup(group, false, false, List.of());
    }

    public static GroupTreeNode fromGroup(AbstractGroup group) {
        return new GroupTreeNode(group);
    }

    /// Returns the group underlying this node.
    ///
    /// @return the group associated with this node
    public AbstractGroup getGroup() {
        return groupProperty.get();
    }

    public ObjectProperty<AbstractGroup> getGroupProperty() {
        return groupProperty;
    }

    /// Associates the specified group with this node.
    ///
    /// @param newGroup the new group (has to be non-null)
    public void setGroup(@NonNull AbstractGroup newGroup) {
        this.groupProperty.set(newGroup);
        notifyAboutDescendantChange(this);
    }

    /// Associates the specified group with this node while also providing the possibility to modify previous matched entries so that they are now matched by the new group.
    /// The group editor publishes the update when it writes the edited tree back to the library metadata.
    ///
    /// @param newGroup                        the new group (has to be non-null)
    /// @param shouldKeepPreviousAssignments   specifies whether previous matched entries should be added to the new group
    /// @param shouldRemovePreviousAssignments specifies whether previous matched entries should be removed from the old group
    /// @param entriesInDatabase               list of entries in the database
    public List<FieldChange> setGroup(@NonNull AbstractGroup newGroup,
                                      boolean shouldKeepPreviousAssignments,
                                      boolean shouldRemovePreviousAssignments,
                                      List<BibEntry> entriesInDatabase) {
        AbstractGroup oldGroup = getGroup();
        groupProperty.set(newGroup);

        boolean shouldRemoveFromOldGroup = shouldRemovePreviousAssignments && (oldGroup instanceof GroupEntryChanger);
        boolean shouldAddToNewGroup = shouldKeepPreviousAssignments && (newGroup instanceof GroupEntryChanger);
        // [impl->req~groups.edit.preserve-unchanged-assignments~1]
        if (shouldRemoveFromOldGroup && shouldAddToNewGroup
                && oldGroup instanceof WordKeywordGroup previous && newGroup instanceof WordKeywordGroup replacement
                && previous.getClass() == replacement.getClass()
                && previous.hasSameAssignmentRule(replacement)) {
            return List.of();
        }

        List<FieldChange> changes = new ArrayList<>();
        if (shouldAddToNewGroup || shouldRemoveFromOldGroup) {
            List<BibEntry> entriesMatchedByOldGroup = entriesInDatabase.stream().filter(oldGroup::isMatch)
                                                                       .collect(Collectors.toList());
            if (shouldRemoveFromOldGroup) {
                GroupEntryChanger entryChanger = (GroupEntryChanger) oldGroup;
                changes.addAll(entryChanger.remove(entriesMatchedByOldGroup));
            }

            if (shouldAddToNewGroup) {
                GroupEntryChanger entryChanger = (GroupEntryChanger) newGroup;
                changes.addAll(entryChanger.add(entriesMatchedByOldGroup));
            }
        }
        return changes;
    }

    /// Creates a [SearchMatcher] that matches entries of this group and that takes the hierarchical information into account. I.e., it finds elements contained in this nodes group, or the union of those elements in its own group and its children's groups (recursively), or the intersection of the elements in its own group and its parent's group (depending on the hierarchical settings stored in the involved groups)
    public SearchMatcher getSearchMatcher() {
        return getSearchMatcher(getGroup().getHierarchicalContext());
    }

    private SearchMatcher getSearchMatcher(GroupHierarchyType originalContext) {
        final GroupHierarchyType context = getGroup().getHierarchicalContext();
        if (context == GroupHierarchyType.INDEPENDENT) {
            return getGroup();
        }
        MatcherSet searchRule = MatcherSets.build(
                context == GroupHierarchyType.REFINING ? MatcherSets.MatcherType.AND : MatcherSets.MatcherType.OR);
        searchRule.addRule(getGroup());
        if ((context == GroupHierarchyType.INCLUDING) && (originalContext != GroupHierarchyType.REFINING)) {
            for (GroupTreeNode child : getChildren()) {
                searchRule.addRule(child.getSearchMatcher(originalContext));
            }
        } else if ((context == GroupHierarchyType.REFINING) && !isRoot() && (originalContext
                != GroupHierarchyType.INCLUDING)) {
            // noinspection OptionalGetWithoutIsPresent
            searchRule.addRule(getParent().get().getSearchMatcher(originalContext));
        }
        return searchRule;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if ((o == null) || (getClass() != o.getClass())) {
            return false;
        }
        GroupTreeNode that = (GroupTreeNode) o;
        return Objects.equals(getGroup(), that.getGroup()) &&
                Objects.equals(getChildren(), that.getChildren());
    }

    @Override
    public int hashCode() {
        return Objects.hash(getGroup());
    }

    /// Get only groups containing all the entries or just groups containing any of the
    ///
    /// @param entries    List of [BibEntry] to search for
    /// @param requireAll Whether to return only groups that must contain all entries
    /// @return List of [GroupTreeNode] containing the matches. [AllEntriesGroup] is always contained
    public List<GroupTreeNode> getContainingGroups(List<BibEntry> entries, boolean requireAll) {
        List<GroupTreeNode> groups = new ArrayList<>();

        // Add myself if I contain the entries
        if (requireAll) {
            if (this.getGroup().containsAll(entries)) {
                groups.add(this);
            }
        } else {
            if (this.getGroup().containsAny(entries)) {
                groups.add(this);
            }
        }

        // Traverse children
        for (GroupTreeNode child : getChildren()) {
            groups.addAll(child.getContainingGroups(entries, requireAll));
        }

        return groups;
    }

    /// Determines all groups in the subtree starting at this node which contain the given entry.
    public List<GroupTreeNode> getMatchingGroups(BibEntry entry) {
        return getMatchingGroups(List.of(entry));
    }

    /// Determines all groups in the subtree starting at this node which contain at least one of the given entries.
    public List<GroupTreeNode> getMatchingGroups(List<BibEntry> entries) {
        List<GroupTreeNode> groups = new ArrayList<>();
        // Identity-based cache: matching is evaluated repeatedly while walking the same in-memory tree,
        // so using object identity avoids hashing by value and keeps the cache local to this traversal.
        IdentityHashMap<BibEntry, IdentityHashMap<GroupTreeNode, MatchCache>> matchCaches = new IdentityHashMap<>();
        collectMatchingGroups(entries, groups, matchCaches);

        return groups;
    }

    public List<BibEntry> getEntriesInGroup(List<BibEntry> entries) {
        List<BibEntry> result = new ArrayList<>();
        for (BibEntry entry : entries) {
            if (this.getGroup().contains(entry)) {
                result.add(entry);
            }
        }
        return result;
    }

    /// Get the name of the underlying group
    ///
    /// @return String the name of the group
    public String getName() {
        return getGroup().getName();
    }

    public GroupTreeNode addSubgroup(AbstractGroup subgroup) {
        GroupTreeNode child = GroupTreeNode.fromGroup(subgroup);
        addChild(child);
        return child;
    }

    /// Returns the existing group with the given name from the subtree starting at this node, if any.
    /// The receiving node itself is excluded from the search (it is usually the synthetic "All entries" root).
    ///
    /// Group names are unique within a library, so the name identifies the group anywhere in the tree.
    public Optional<GroupTreeNode> findGroupByName(String name) {
        return iterateOverTree()
                .filter(node -> node != this)
                .filter(node -> name.equals(node.getName()))
                .findFirst();
    }

    /// Returns the existing group with the given name from the subtree starting at this node,
    /// or creates it as a top-level [ExplicitGroup] (direct subgroup of this node) using
    /// the given keyword separator if no such group exists.
    ///
    /// Note: the created group is attached to the tree immediately. Callers that need to assign
    /// entries to a freshly created group should instead use [#findGroupByName] and create
    /// the node themselves, so that the entries can be assigned BEFORE the node is attached - see
    /// [org.jabref.logic.groups.GroupsHelper#assignEntriesToGroup].
    public GroupTreeNode findOrCreateExplicitGroup(String name, Character keywordSeparator) {
        return findGroupByName(name)
                .orElseGet(() -> addSubgroup(new ExplicitGroup(name, GroupHierarchyType.INDEPENDENT, keywordSeparator)));
    }

    @Override
    public GroupTreeNode copyNode() {
        return GroupTreeNode.fromGroup(getGroup());
    }

    /// Determines the entries in the specified list which are matched by this group.
    ///
    /// @param entries list of entries to be searched
    /// @return matched entries
    public List<BibEntry> findMatches(List<BibEntry> entries) {
        SearchMatcher matcher = getSearchMatcher();
        return entries.stream()
                      .filter(matcher::isMatch)
                      .collect(Collectors.toList());
    }

    /// Determines the entries in the specified database which are matched by this group.
    ///
    /// @param database database to be searched
    /// @return matched entries
    public List<BibEntry> findMatches(BibDatabase database) {
        return findMatches(database.getEntries());
    }

    /// Returns whether this group matches the specified [BibEntry] while taking the hierarchical information into account.
    public boolean matches(BibEntry entry) {
        GroupHierarchyType context = getGroup().getHierarchicalContext();
        if (context == GroupHierarchyType.INDEPENDENT) {
            return getGroup().contains(entry);
        }

        return matches(entry, context, new IdentityHashMap<>());
    }

    private boolean matches(BibEntry entry,
                            GroupHierarchyType originalContext,
                            @Nullable IdentityHashMap<GroupTreeNode, MatchCache> cache) {
        MatchCache cachedByContext = null;
        if (cache != null) {
            cachedByContext = cache.computeIfAbsent(this, _ -> new MatchCache());
            if (cachedByContext.hasValue(originalContext)) {
                return cachedByContext.get(originalContext);
            }
        }

        GroupHierarchyType context = getGroup().getHierarchicalContext();
        boolean matches = getGroup().contains(entry);
        if ((context == GroupHierarchyType.INCLUDING) && !matches && (originalContext != GroupHierarchyType.REFINING)) {
            List<GroupTreeNode> children = getChildrenInternal();
            for (int i = 0; i < children.size(); i++) {
                if (children.get(i).matches(entry, originalContext, cache)) {
                    matches = true;
                    break;
                }
            }
        } else if ((context == GroupHierarchyType.REFINING) && matches && !isRoot() && (originalContext != GroupHierarchyType.INCLUDING)) {
            // noinspection OptionalGetWithoutIsPresent
            matches = getParent().get().matches(entry, originalContext, cache);
        }

        if (cachedByContext != null) {
            cachedByContext.put(originalContext, matches);
        }
        return matches;
    }

    private void collectMatchingGroups(List<BibEntry> entries,
                                       List<GroupTreeNode> groups,
                                       IdentityHashMap<BibEntry, IdentityHashMap<GroupTreeNode, MatchCache>> matchCaches) {
        GroupHierarchyType context = getGroup().getHierarchicalContext();
        for (BibEntry entry : entries) {
            @Nullable IdentityHashMap<GroupTreeNode, MatchCache> cacheForEntry = null;
            if (context != GroupHierarchyType.INDEPENDENT) {
                // Reuse all match decisions already computed for this exact entry while visiting sibling groups.
                cacheForEntry = matchCaches.computeIfAbsent(entry, _ -> new IdentityHashMap<>());
            }
            if (matches(entry, context, cacheForEntry)) {
                groups.add(this);
                break;
            }
        }

        List<GroupTreeNode> children = getChildrenInternal();
        for (GroupTreeNode child : children) {
            child.collectMatchingGroups(entries, groups, matchCaches);
        }
    }

    private static final class MatchCache {
        // GroupHierarchyType has only a few enum constants, so two bit masks are cheaper than an EnumMap:
        // one marks which contexts were computed, the other stores which of those computed to true.
        private int knownMask;
        private int trueMask;

        boolean hasValue(GroupHierarchyType context) {
            return (knownMask & bit(context)) != 0;
        }

        boolean get(GroupHierarchyType context) {
            return (trueMask & bit(context)) != 0;
        }

        void put(GroupHierarchyType context, boolean value) {
            int bit = bit(context);
            knownMask |= bit;
            if (value) {
                trueMask |= bit;
            } else {
                trueMask &= ~bit;
            }
        }

        private static int bit(GroupHierarchyType context) {
            return 1 << context.ordinal();
        }
    }

    /// Get the path from the root of the tree as a string (every group name is separated by [#PATH_DELIMITER]).
    ///
    /// The name of the root is not included.
    public String getPath() {
        return getPathFromRoot().stream()
                                .skip(1) // Skip root
                                .map(GroupTreeNode::getName)
                                .collect(Collectors.joining(PATH_DELIMITER));
    }

    @Override
    public String toString() {
        return "GroupTreeNode{" +
                "group=" + getGroup() +
                '}';
    }

    /// Finds a children using the given path. Each group name should be separated by [#PATH_DELIMITER].
    ///
    /// The path should be generated using [#getPath()].
    public Optional<GroupTreeNode> getChildByPath(String pathToSource) {
        GroupTreeNode present = this;
        for (String groupName : pathToSource.split(PATH_DELIMITER)) {
            Optional<GroupTreeNode> childWithName = present
                    .getChildren().stream()
                    .filter(group -> Objects.equals(group.getName(), groupName))
                    .findFirst();
            if (childWithName.isPresent()) {
                present = childWithName.get();
            } else {
                // No child with that name found -> path seems to be invalid
                return Optional.empty();
            }
        }

        return Optional.of(present);
    }

    /// Adds the specified entries to this group. If the group does not support explicit adding of entries (i.e., does not implement [GroupEntryChanger]), then no action is performed.
    public List<FieldChange> addEntriesToGroup(Collection<BibEntry> entries) {
        if (getGroup() instanceof GroupEntryChanger) {
            return ((GroupEntryChanger) getGroup()).add(entries);
        } else {
            return List.of();
        }
    }

    /// Removes the given entries from this group. If the group does not support the explicit removal of entries (i.e., does not implement [GroupEntryChanger]), then no action is performed.
    public List<FieldChange> removeEntriesFromGroup(List<BibEntry> entries) {
        if (getGroup() instanceof GroupEntryChanger entryChanger) {
            return entryChanger.remove(entries);
        } else {
            LOGGER.warn("Tried to remove entries from a group that does not support entry changing: {}", getGroup().getName());
            return List.of();
        }
    }

    public boolean containsGroup(AbstractGroup other) {
        if (this.getGroup() == other) {
            return true;
        } else {
            return this.getChildren().stream().anyMatch(child -> child.getGroup() == other);
        }
    }
}
