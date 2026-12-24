package org.jabref.gui.collab.groupchange;

import java.util.EnumSet;
import java.util.List;
import java.util.Optional;

import org.jabref.gui.collab.DatabaseChangeResolverFactory;
import org.jabref.logic.bibtex.comparator.GroupDiff;
import org.jabref.logic.groups.GroupsFactory;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.groups.ExplicitGroup;
import org.jabref.model.groups.GroupHierarchyType;
import org.jabref.model.groups.GroupTreeNode;
import org.jabref.model.groups.SearchGroup;
import org.jabref.model.metadata.MetaData;
import org.jabref.model.search.SearchFlags;
import org.jabref.model.undo.CompoundEdit;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;

@NullMarked
@ResourceLock("Localization.lang")
class GroupChangeTest {

    private final BibDatabaseContext databaseContext = new BibDatabaseContext();
    private final MetaData metaData = databaseContext.getMetaData();
    private final MetaData onDisk = new MetaData();
    private final CompoundEdit edit = new CompoundEdit("external change");

    @Test
    void acceptingAddedGroupsInstallsGroupsAndUndoRemovesThem() {
        onDisk.setGroups(groupTree("Books"));

        acceptChange();
        assertEquals(Optional.of(groupTree("Books")), metaData.getGroups());

        edit.toChangeSet().inverted().apply();
        assertEquals(Optional.empty(), metaData.getGroups());
    }

    @Test
    void acceptingModifiedGroupsReplacesGroupsAndUndoRestoresThem() {
        metaData.setGroups(groupTree("Books"));
        onDisk.setGroups(groupTree("Articles"));

        acceptChange();
        assertEquals(Optional.of(groupTree("Articles")), metaData.getGroups());

        edit.toChangeSet().inverted().apply();
        assertEquals(Optional.of(groupTree("Books")), metaData.getGroups());
    }

    @Test
    void acceptingRemovedGroupsKeepsOnlyAllEntriesAndUndoRestoresGroups() {
        metaData.setGroups(groupTree("Books"));

        acceptChange();
        assertEquals(Optional.of(new GroupTreeNode(GroupsFactory.createAllEntriesGroup())), metaData.getGroups());

        edit.toChangeSet().inverted().apply();
        assertEquals(Optional.of(groupTree("Books")), metaData.getGroups());
    }

    @Test
    void unchangedGroupsKeepTheirNodesWhenAnotherGroupChanges() {
        GroupTreeNode root = groupTree("First");
        root.addSubgroup(new ExplicitGroup("Second", GroupHierarchyType.INDEPENDENT, ','));
        root.addSubgroup(new ExplicitGroup("Third", GroupHierarchyType.INDEPENDENT, ','));
        metaData.setGroups(root);
        List<GroupTreeNode> before = List.copyOf(root.getChildren());
        GroupTreeNode rootOnDisk = groupTree("First");
        rootOnDisk.addSubgroup(new ExplicitGroup("Second", GroupHierarchyType.REFINING, ','));
        rootOnDisk.addSubgroup(new ExplicitGroup("Third", GroupHierarchyType.INDEPENDENT, ','));
        onDisk.setGroups(rootOnDisk);

        acceptChange();

        assertEquals(Optional.of(rootOnDisk), metaData.getGroups());
        assertSame(before.getFirst(), root.getChildren().getFirst());
        assertNotSame(before.get(1), root.getChildren().get(1));
        assertSame(before.getLast(), root.getChildren().getLast());
    }

    /// A replaced node makes the group panel determine its entries again, which for a search group means running its query.
    @Test
    void onlyARecoloredSearchGroupGetsANewNode() {
        GroupTreeNode root = groupTree("First");
        root.addSubgroup(new SearchGroup("Recent", GroupHierarchyType.INDEPENDENT, "year > 2000", EnumSet.noneOf(SearchFlags.class)));
        root.addSubgroup(new SearchGroup("Old", GroupHierarchyType.INDEPENDENT, "year < 1900", EnumSet.noneOf(SearchFlags.class)));
        metaData.setGroups(root);
        List<GroupTreeNode> before = List.copyOf(root.getChildren());
        GroupTreeNode rootOnDisk = root.copySubtree();
        SearchGroup recolored = new SearchGroup("Recent", GroupHierarchyType.INDEPENDENT, "year > 2000", EnumSet.noneOf(SearchFlags.class));
        recolored.setColor("#ff0000");
        rootOnDisk.getChildren().get(1).setGroup(recolored, false, false, List.of());
        onDisk.setGroups(rootOnDisk);

        acceptChange();

        assertSame(before.getFirst(), root.getChildren().getFirst());
        assertNotSame(before.get(1), root.getChildren().get(1));
        assertEquals(Optional.of("#ff0000"), root.getChildren().get(1).getGroup().getColor());
        assertSame(before.getLast(), root.getChildren().getLast());
    }

    @Test
    void acceptingReorderedNestedGroupsTakesOverOrderColorAndNesting() {
        GroupTreeNode root = groupTree("First");
        root.addSubgroup(new ExplicitGroup("Second", GroupHierarchyType.INDEPENDENT, ','));
        metaData.setGroups(root);
        GroupTreeNode second = root.getChildren().getLast();
        ExplicitGroup coloredGroup = new ExplicitGroup("First", GroupHierarchyType.INDEPENDENT, ',');
        coloredGroup.setColor("#ff0000");
        GroupTreeNode rootOnDisk = groupTree("Second");
        rootOnDisk.getChildren().getFirst().addSubgroup(new ExplicitGroup("Nested", GroupHierarchyType.INDEPENDENT, ','));
        rootOnDisk.addSubgroup(coloredGroup);
        onDisk.setGroups(rootOnDisk);

        acceptChange();

        assertEquals(Optional.of(rootOnDisk), metaData.getGroups());
        assertSame(second, root.getChildren().getFirst());
        assertEquals(Optional.of("#ff0000"), root.getChildren().getLast().getGroup().getColor());
    }

    private void acceptChange() {
        GroupDiff diff = GroupDiff.compare(metaData, onDisk).orElseThrow();
        new GroupChange(diff, databaseContext, mock(DatabaseChangeResolverFactory.class)).applyChange(edit);
    }

    private static GroupTreeNode groupTree(String subgroupName) {
        GroupTreeNode root = new GroupTreeNode(GroupsFactory.createAllEntriesGroup());
        root.addSubgroup(new ExplicitGroup(subgroupName, GroupHierarchyType.INDEPENDENT, ','));
        return root;
    }
}
