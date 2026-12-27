package org.jabref.gui.collab.groupchange;

import java.util.Optional;

import org.jabref.gui.collab.DatabaseChangeResolverFactory;
import org.jabref.logic.bibtex.comparator.GroupDiff;
import org.jabref.logic.groups.GroupsFactory;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.groups.ExplicitGroup;
import org.jabref.model.groups.GroupHierarchyType;
import org.jabref.model.groups.GroupTreeNode;
import org.jabref.model.metadata.MetaData;
import org.jabref.model.undo.CompoundEdit;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
