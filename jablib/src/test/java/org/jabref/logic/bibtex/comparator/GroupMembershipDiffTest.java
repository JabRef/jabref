package org.jabref.logic.bibtex.comparator;

import java.util.EnumSet;
import java.util.List;
import java.util.OptionalInt;

import org.jabref.model.database.BibDatabase;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryTypesManager;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.groups.AllEntriesGroup;
import org.jabref.model.groups.AutomaticEntryTypeGroup;
import org.jabref.model.groups.ExplicitGroup;
import org.jabref.model.groups.GroupHierarchyType;
import org.jabref.model.groups.GroupTreeNode;
import org.jabref.model.groups.SearchGroup;
import org.jabref.model.groups.WordKeywordGroup;
import org.jabref.model.search.SearchFlags;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@NullMarked
class GroupMembershipDiffTest {
    @Test
    void matchesGroupWithPathDelimiterInItsName() {
        String name = "AI > Research";
        BibEntry paper = entry("Paper B").withField(StandardField.GROUPS, name);
        BibDatabaseContext original = library(paper);
        BibDatabaseContext backup = library(entry("Paper B"));
        for (BibDatabaseContext context : List.of(original, backup)) {
            context.getMetaData().getGroups().orElseThrow().addSubgroup(new ExplicitGroup(name, GroupHierarchyType.INDEPENDENT, ','));
        }

        assertEquals(List.of(change(name, 1, 0, List.of(), List.of(paper))), compare(original, backup));
    }

    @Test
    void doesNotMatchLiteralGroupNameToNestedPath() {
        String name = "AI > Research";
        BibDatabaseContext original = library(entry("Paper B").withField(StandardField.GROUPS, name));
        BibDatabaseContext backup = library(entry("Paper B"));
        original.getMetaData().getGroups().orElseThrow().addSubgroup(new ExplicitGroup(name, GroupHierarchyType.INDEPENDENT, ','));
        backup.getMetaData().getGroups().orElseThrow()
              .addSubgroup(new ExplicitGroup("AI", GroupHierarchyType.INDEPENDENT, ','))
              .addSubgroup(new ExplicitGroup("Research", GroupHierarchyType.INDEPENDENT, ','));

        assertEquals(List.of(GroupMembershipDiff.Change.REMOVED, GroupMembershipDiff.Change.ADDED, GroupMembershipDiff.Change.ADDED),
                compare(original, backup).stream().filter(diff -> diff.path().size() > 1)
                                         .filter(diff -> diff.change() != GroupMembershipDiff.Change.UNCHANGED)
                                         .map(GroupMembershipDiff::change).toList());
    }

    @Test
    void removingMembershipKeepsTheEntryInTheLibrary() {
        BibEntry paper = member("Paper B");
        BibDatabaseContext original = library(member("Paper A"), paper, member("Paper C"));
        BibDatabaseContext backup = library(member("Paper A"), entry("Paper B"), member("Paper C"));

        assertEquals(List.of(change("AI research", 3, 2, List.of(), List.of(paper))), compare(original, backup));
        assertEquals(3, backup.getDatabase().getEntries().size());
    }

    @Test
    void addingMembershipIncreasesCount() {
        BibEntry paper = member("Paper B");
        assertEquals(List.of(change("AI research", 0, 1, List.of(paper), List.of())),
                compare(library(entry("Paper B")), library(paper)));
    }

    @Test
    void equalCountsCanHideSwappedMembers() {
        BibEntry removed = member("Paper A").withCitationKey("A");
        BibEntry added = member("Paper B").withCitationKey("B");
        BibDatabaseContext original = library(removed, entry("Paper B").withCitationKey("B"));
        BibDatabaseContext backup = library(entry("Paper A").withCitationKey("A"), added);

        assertEquals(List.of(change("AI research", 1, 1, List.of(added), List.of(removed))), compare(original, backup));
    }

    @Test
    void movingEntryShowsBothGroupPaths() {
        BibEntry oldPaper = member("Paper B").withCitationKey("B");
        BibEntry newPaper = entry("Paper B").withCitationKey("B").withField(StandardField.GROUPS, "Robotics");
        BibDatabaseContext original = library(oldPaper);
        BibDatabaseContext backup = library(newPaper);
        for (BibDatabaseContext context : List.of(original, backup)) {
            context.getMetaData().getGroups().orElseThrow()
                   .addSubgroup(new ExplicitGroup("Projects", GroupHierarchyType.INDEPENDENT, ','))
                   .addSubgroup(new ExplicitGroup("Robotics", GroupHierarchyType.INDEPENDENT, ','));
        }

        assertEquals(List.of(
                change("AI research", 1, 0, List.of(), List.of(oldPaper)),
                new GroupMembershipDiff(List.of("All entries", "Projects", "Robotics"), OptionalInt.of(0), OptionalInt.of(1), GroupMembershipDiff.Change.CHANGED, List.of(newPaper), List.of(), List.of(), List.of())), compare(original, backup));
    }

    @Test
    void reportsGroupPropertyChangesWhenNoEntryChanged() {
        BibDatabaseContext original = library(member("Paper B"));
        BibDatabaseContext backup = library(member("Paper B"));
        backup.getMetaData().getGroups().orElseThrow().getChildren().getFirst().getGroup().setDescription("Revised");

        var rows = compare(original, backup);

        assertEquals(GroupMembershipDiff.Change.UNCHANGED, rows.getFirst().change());
        assertEquals(change("AI research", 1, 1, List.of(), List.of()), rows.getLast());
    }

    @Test
    void recognizesMembershipChangesFromParentKeywords() {
        BibEntry oldPaper = entry("Paper B").withCitationKey("B").withField(StandardField.GROUPS, "Robotics")
                                            .withField(StandardField.KEYWORDS, "AI");
        BibEntry newPaper = entry("Paper B").withCitationKey("B").withField(StandardField.GROUPS, "Robotics");
        BibDatabaseContext original = library(oldPaper);
        BibDatabaseContext backup = library(newPaper);
        for (var library : List.of(original, backup)) {
            library.getMetaData().getGroups().orElseThrow()
                   .addSubgroup(new WordKeywordGroup("Topics", GroupHierarchyType.INDEPENDENT, StandardField.KEYWORDS, "AI", true, ',', true))
                   .addSubgroup(new ExplicitGroup("Robotics", GroupHierarchyType.REFINING, ','));
        }

        var row = compare(original, backup).getLast();
        assertEquals(List.of("All entries", "Topics", "Robotics"), row.path());
        assertEquals(List.of(oldPaper), row.removed());
        assertEquals(OptionalInt.of(1), row.originalCount());
        assertEquals(OptionalInt.of(0), row.newCount());
    }

    @Test
    void changedParentRuleSwapsUneditedEntriesWithoutChangingCount() {
        BibEntry first = entry("A").withField(StandardField.GROUPS, "Reading").withField(StandardField.KEYWORDS, "AI");
        BibEntry second = entry("B").withField(StandardField.GROUPS, "Reading").withField(StandardField.KEYWORDS, "ML");
        var original = library(first, second);
        var backup = library(entry("A").withField(StandardField.GROUPS, "Reading").withField(StandardField.KEYWORDS, "AI"),
                entry("B").withField(StandardField.GROUPS, "Reading").withField(StandardField.KEYWORDS, "ML"));
        addReadingGroup(original, "AI");
        addReadingGroup(backup, "ML");

        var row = compare(original, backup).getLast();
        assertEquals(List.of("All entries", "Topic", "Reading"), row.path());
        assertEquals(GroupMembershipDiff.Change.CHANGED, row.change());
        assertEquals(OptionalInt.of(1), row.originalCount());
        assertEquals(OptionalInt.of(1), row.newCount());
        assertEquals(List.of(first), row.removed());
        assertEquals(List.of(second), row.added());
    }

    @Test
    void countsMembersOfNewAndDeletedGroups() {
        BibDatabaseContext original = library(member("Paper A"));
        BibDatabaseContext backup = library(member("Paper A"));
        original.getMetaData().getGroups().orElseThrow().addSubgroup(new ExplicitGroup("Old", GroupHierarchyType.INDEPENDENT, ','));
        backup.getMetaData().getGroups().orElseThrow().addSubgroup(new ExplicitGroup("New", GroupHierarchyType.INDEPENDENT, ','));

        var rows = compare(original, backup);
        assertEquals(GroupMembershipDiff.Change.REMOVED, rows.get(2).change());
        assertEquals(OptionalInt.of(0), rows.get(2).originalCount());
        assertEquals(OptionalInt.empty(), rows.get(2).newCount());
        assertEquals(GroupMembershipDiff.Change.ADDED, rows.getLast().change());
        assertEquals(OptionalInt.of(0), rows.getLast().newCount());
    }

    @Test
    void distinguishesMembershipEditsFromLibraryAdditionsAndDeletions() {
        BibEntry left = member("Paper B").withCitationKey("B");
        BibEntry deleted = member("Paper C").withCitationKey("C");
        var before = library(member("Paper A"), left, deleted);
        var after = library(member("Paper A"), entry("Paper B").withCitationKey("B"));
        var removal = compare(before, after).getFirst();
        assertEquals(List.of(left), removal.removed());
        assertEquals(List.of(deleted), removal.removedFromLibrary());
        var addition = compare(after, before).getFirst();
        assertEquals(List.of(left), addition.added());
        assertEquals(List.of(deleted), addition.addedToLibrary());
    }

    @Test
    void distinguishesAllDiffVariantsWhenGroupMetadataChanged() {
        BibEntry unchanged = member("Unchanged paper").withCitationKey("unchanged");
        BibEntry beforeEdit = entry("Modified paper").withCitationKey("modified");
        BibEntry afterEdit = member("Modified paper").withCitationKey("modified");
        BibEntry deleted = member("Deleted publication").withCitationKey("deleted");
        BibEntry created = member("New research result").withCitationKey("created");
        var original = library(unchanged, beforeEdit, deleted);
        var backup = library(member("Unchanged paper").withCitationKey("unchanged"), afterEdit, created);
        markTreeChanged(backup);

        var row = rowAt(compare(original, backup), "AI research");
        assertEquals(new GroupMembershipDiff(List.of("All entries", "AI research"),
                OptionalInt.of(2), OptionalInt.of(3), GroupMembershipDiff.Change.CHANGED,
                List.of(afterEdit), List.of(), List.of(created), List.of(deleted)), row);
    }

    @Test
    void ignoresUnrelatedFieldChanges() {
        assertTrue(compare(library(member("Paper A")), library(member("Paper A").withField(StandardField.YEAR, "2026"))).isEmpty());
    }

    @Test
    void searchParentOnlySuppressesDependentMembershipCounts() {
        var original = library(entry("A").withField(StandardField.GROUPS, "Reading, ML"));
        var backup = library(entry("A").withField(StandardField.GROUPS, "Reading, ML"));
        for (var context : List.of(original, backup)) {
            var topic = addSearchTopic(context);
            topic.addSubgroup(new ExplicitGroup("Reading", GroupHierarchyType.REFINING, ','));
            topic.addSubgroup(new ExplicitGroup("ML", GroupHierarchyType.INDEPENDENT, ','));
        }
        markTreeChanged(backup);

        var rows = compare(original, backup);
        var refining = rowAt(rows, "Topic", "Reading");
        assertEquals(OptionalInt.empty(), refining.originalCount());
        assertEquals(OptionalInt.empty(), refining.newCount());
        assertFalse(refining.hasEntryChanges());
        var independent = rowAt(rows, "Topic", "ML");
        assertEquals(OptionalInt.of(1), independent.originalCount());
        assertEquals(OptionalInt.of(1), independent.newCount());
        assertEquals(OptionalInt.of(1), rows.getFirst().originalCount());
        assertEquals(OptionalInt.of(1), rows.getFirst().newCount());
    }

    @Test
    void includingGroupOmitsIncompleteSearchAndAutomaticCounts() {
        var original = library(entry("A").withField(StandardField.GROUPS, "Research, Projects"));
        var backup = library(entry("A").withField(StandardField.GROUPS, "Research, Projects"));
        for (var context : List.of(original, backup)) {
            var root = context.getMetaData().getGroups().orElseThrow();
            root.addSubgroup(new ExplicitGroup("Research", GroupHierarchyType.INCLUDING, ','))
                .addSubgroup(new SearchGroup("Search", GroupHierarchyType.INDEPENDENT, "AI", EnumSet.noneOf(SearchFlags.class)));
            root.addSubgroup(new ExplicitGroup("Projects", GroupHierarchyType.INCLUDING, ','))
                .addSubgroup(new AutomaticEntryTypeGroup("Types", GroupHierarchyType.INDEPENDENT));
        }
        markTreeChanged(backup);

        var rows = compare(original, backup);
        for (String name : List.of("Research", "Projects")) {
            var row = rowAt(rows, name);
            assertEquals(OptionalInt.empty(), row.originalCount());
            assertEquals(OptionalInt.empty(), row.newCount());
            assertFalse(row.hasEntryChanges());
        }
    }

    @Test
    void unavailableBackupMembershipPreservesPropertyHighlightWithoutFalseRemovals() {
        var original = library(readingPaper("A"));
        var backup = library(readingPaper("A"));
        addSearchTopic(original).addSubgroup(new ExplicitGroup("Reading", GroupHierarchyType.INDEPENDENT, ','));
        addSearchTopic(backup).addSubgroup(new ExplicitGroup("Reading", GroupHierarchyType.REFINING, ','));

        var row = rowAt(compare(original, backup), "Topic", "Reading");
        assertEquals(OptionalInt.of(1), row.originalCount());
        assertEquals(OptionalInt.empty(), row.newCount());
        assertEquals(GroupMembershipDiff.Change.CHANGED, row.change());
        assertFalse(row.hasEntryChanges());
    }

    @Test
    void independentParentStopsSearchDependencyForRefiningGroup() {
        var original = library(entry("A").withField(StandardField.GROUPS, "Research, Reading"));
        var backup = library(entry("A").withField(StandardField.GROUPS, "Research, Reading"));
        for (var context : List.of(original, backup)) {
            addSearchTopic(context)
                    .addSubgroup(new ExplicitGroup("Research", GroupHierarchyType.INDEPENDENT, ','))
                    .addSubgroup(new ExplicitGroup("Reading", GroupHierarchyType.REFINING, ','));
        }
        markTreeChanged(backup);

        var row = rowAt(compare(original, backup), "Topic", "Research", "Reading");
        assertEquals(OptionalInt.of(1), row.originalCount());
        assertEquals(OptionalInt.of(1), row.newCount());
        assertFalse(row.hasEntryChanges());
    }

    @Test
    void countAvailabilityAloneDoesNotHighlightUnchangedChildInEitherDirection() {
        var known = library(readingPaper("A"), readingPaper("B"));
        var unknown = library(readingPaper("A"), readingPaper("B"));
        addReadingGroup(known, "AI");
        addSearchReadingGroup(unknown);

        var forward = rowAt(compare(known, unknown), "Topic", "Reading");
        assertEquals(OptionalInt.of(2), forward.originalCount());
        assertEquals(OptionalInt.empty(), forward.newCount());
        assertEquals(GroupMembershipDiff.Change.UNCHANGED, forward.change());
        assertFalse(forward.hasEntryChanges());

        var reverse = rowAt(compare(unknown, known), "Topic", "Reading");
        assertEquals(OptionalInt.empty(), reverse.originalCount());
        assertEquals(OptionalInt.of(2), reverse.newCount());
        assertEquals(GroupMembershipDiff.Change.UNCHANGED, reverse.change());
        assertFalse(reverse.hasEntryChanges());
    }

    @Test
    void knownLibraryDeletionHighlightsUnchangedChildWithUnavailableBackup() {
        BibEntry deleted = readingPaper("B");
        var original = library(readingPaper("A"), deleted);
        var backup = library(readingPaper("A"));
        addReadingGroup(original, "AI");
        addSearchReadingGroup(backup);

        var row = rowAt(compare(original, backup), "Topic", "Reading");
        assertEquals(new GroupMembershipDiff(List.of("All entries", "Topic", "Reading"),
                OptionalInt.of(2), OptionalInt.empty(), GroupMembershipDiff.Change.CHANGED,
                List.of(), List.of(), List.of(), List.of(deleted)), row);
        assertTrue(row.hasEntryChanges());
    }

    @Test
    void knownLibraryAdditionHighlightsUnchangedChildWithUnavailableOriginal() {
        BibEntry created = readingPaper("B");
        var original = library(readingPaper("A"));
        var backup = library(readingPaper("A"), created);
        addSearchReadingGroup(original);
        addReadingGroup(backup, "AI");

        var row = rowAt(compare(original, backup), "Topic", "Reading");
        assertEquals(new GroupMembershipDiff(List.of("All entries", "Topic", "Reading"),
                OptionalInt.empty(), OptionalInt.of(2), GroupMembershipDiff.Change.CHANGED,
                List.of(), List.of(), List.of(created), List.of()), row);
        assertTrue(row.hasEntryChanges());
    }

    private GroupMembershipDiff change(String name, int before, int after, List<BibEntry> added, List<BibEntry> removed) {
        return new GroupMembershipDiff(List.of("All entries", name), OptionalInt.of(before), OptionalInt.of(after),
                GroupMembershipDiff.Change.CHANGED, added, removed, List.of(), List.of());
    }

    private List<GroupMembershipDiff> compare(BibDatabaseContext original, BibDatabaseContext backup) {
        BibDatabaseDiff diff = BibDatabaseDiff.compare(original, backup, new BibEntryTypesManager());
        return GroupMembershipDiff.compare(original, backup, diff);
    }

    private BibDatabaseContext library(BibEntry... entries) {
        BibDatabaseContext library = new BibDatabaseContext(new BibDatabase(List.of(entries)));
        GroupTreeNode root = GroupTreeNode.fromGroup(new AllEntriesGroup("All entries"));
        root.addSubgroup(new ExplicitGroup("AI research", GroupHierarchyType.INDEPENDENT, ','));
        library.getMetaData().setGroups(root);
        return library;
    }

    private BibEntry entry(String title) {
        return new BibEntry().withField(StandardField.TITLE, title);
    }

    private BibEntry member(String title) {
        return entry(title).withField(StandardField.GROUPS, "AI research");
    }

    private void addReadingGroup(BibDatabaseContext context, String keyword) {
        context.getMetaData().getGroups().orElseThrow()
               .addSubgroup(new WordKeywordGroup("Topic", GroupHierarchyType.INDEPENDENT, StandardField.KEYWORDS, keyword, true, ',', true))
               .addSubgroup(new ExplicitGroup("Reading", GroupHierarchyType.REFINING, ','));
    }

    private GroupTreeNode addSearchTopic(BibDatabaseContext context) {
        return context.getMetaData().getGroups().orElseThrow()
                      .addSubgroup(new SearchGroup("Topic", GroupHierarchyType.INDEPENDENT, "AI", EnumSet.noneOf(SearchFlags.class)));
    }

    private void addSearchReadingGroup(BibDatabaseContext context) {
        addSearchTopic(context).addSubgroup(new ExplicitGroup("Reading", GroupHierarchyType.REFINING, ','));
    }

    private BibEntry readingPaper(String key) {
        return entry("Paper " + key).withCitationKey(key)
                                    .withField(StandardField.GROUPS, "Reading")
                                    .withField(StandardField.KEYWORDS, "AI");
    }

    private void markTreeChanged(BibDatabaseContext context) {
        // Change the unrelated AI research group created by library() to request the full tree.
        context.getMetaData().getGroups().orElseThrow().getChildren().getFirst().getGroup().setDescription("Revised");
    }

    private GroupMembershipDiff rowAt(List<GroupMembershipDiff> rows, String... names) {
        var path = List.of(names);
        return rows.stream()
                   .filter(row -> row.path().subList(1, row.path().size()).equals(path))
                   .findFirst().orElseThrow();
    }
}
