package org.jabref.logic.bibtex.comparator;

import java.util.List;

import org.jabref.model.database.BibDatabase;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryTypesManager;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.groups.AllEntriesGroup;
import org.jabref.model.groups.ExplicitGroup;
import org.jabref.model.groups.GroupHierarchyType;
import org.jabref.model.groups.GroupTreeNode;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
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

        assertEquals(List.of(new GroupMembershipDiff(name, 1, 0, List.of(), List.of(paper), List.of(), List.of())), compare(original, backup));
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

        assertTrue(compare(original, backup).isEmpty());
    }

    @Test
    void removingMembershipKeepsTheEntryInTheLibrary() {
        BibEntry paper = member("Paper B");
        BibDatabaseContext original = library(member("Paper A"), paper, member("Paper C"));
        BibDatabaseContext backup = library(member("Paper A"), entry("Paper B"), member("Paper C"));

        assertEquals(List.of(new GroupMembershipDiff("AI research", 3, 2, List.of(), List.of(paper), List.of(), List.of())), compare(original, backup));
        assertEquals(3, backup.getDatabase().getEntries().size());
    }

    @Test
    void addingMembershipIncreasesCount() {
        BibEntry paper = member("Paper B");
        assertEquals(List.of(new GroupMembershipDiff("AI research", 0, 1, List.of(paper), List.of(), List.of(), List.of())),
                compare(library(entry("Paper B")), library(paper)));
    }

    @Test
    void equalCountsCanHideSwappedMembers() {
        BibEntry removed = member("Paper A").withCitationKey("A");
        BibEntry added = member("Paper B").withCitationKey("B");
        BibDatabaseContext original = library(removed, entry("Paper B").withCitationKey("B"));
        BibDatabaseContext backup = library(entry("Paper A").withCitationKey("A"), added);

        assertEquals(List.of(new GroupMembershipDiff("AI research", 1, 1, List.of(added), List.of(removed), List.of(), List.of())), compare(original, backup));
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
                new GroupMembershipDiff("AI research", 1, 0, List.of(), List.of(oldPaper), List.of(), List.of()),
                new GroupMembershipDiff("Projects > Robotics", 0, 1, List.of(newPaper), List.of(), List.of(), List.of())), compare(original, backup));
    }

    @Test
    void distinguishesLeavingGroupFromDeletingPaper() {
        BibEntry removed = member("Paper B").withCitationKey("B");
        BibEntry deleted = member("Paper C").withCitationKey("C");
        BibDatabaseContext original = library(member("Paper A"), removed, deleted);
        BibDatabaseContext backup = library(member("Paper A"), entry("Paper B").withCitationKey("B"));

        GroupMembershipDiff change = compare(original, backup).getFirst();

        assertEquals(3, change.originalCount());
        assertEquals(1, change.newCount());
        assertEquals(List.of(removed), change.removed());
        assertEquals(List.of(deleted), change.removedFromLibrary());
    }

    @Test
    void distinguishesJoiningGroupFromAddingPaper() {
        BibEntry joined = member("Paper B").withCitationKey("B");
        BibEntry created = member("Paper C").withCitationKey("C");
        BibDatabaseContext original = library(entry("Paper B").withCitationKey("B"));
        BibDatabaseContext backup = library(joined, created);

        assertEquals(List.of(new GroupMembershipDiff("AI research", 0, 2,
                List.of(joined), List.of(), List.of(created), List.of())), compare(original, backup));
    }

    @Test
    void ignoresOtherFieldsAndDeletedEntries() {
        assertTrue(compare(library(member("Paper A")), library(member("Paper A").withField(StandardField.YEAR, "2026"))).isEmpty());
        assertTrue(compare(library(member("Paper A")), library()).isEmpty());
    }

    private List<GroupMembershipDiff> compare(BibDatabaseContext original, BibDatabaseContext backup) {
        BibDatabaseDiff diff = BibDatabaseDiff.compare(original, backup, new BibEntryTypesManager());
        return GroupMembershipDiff.compare(original, backup, diff.getEntryDifferences());
    }

    private BibDatabaseContext library(BibEntry... entries) {
        BibDatabaseContext database = new BibDatabaseContext(new BibDatabase(List.of(entries)));
        GroupTreeNode root = GroupTreeNode.fromGroup(new AllEntriesGroup("All entries"));
        root.addSubgroup(new ExplicitGroup("AI research", GroupHierarchyType.INDEPENDENT, ','));
        database.getMetaData().setGroups(root);
        return database;
    }

    private BibEntry entry(String title) {
        return new BibEntry().withField(StandardField.TITLE, title);
    }

    private BibEntry member(String title) {
        return entry(title).withField(StandardField.GROUPS, "AI research");
    }
}
