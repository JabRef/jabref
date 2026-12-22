package org.jabref.gui.collab.groupchange;

import java.util.Optional;

import org.jabref.gui.collab.DatabaseChangeResolverFactory;
import org.jabref.logic.bibtex.comparator.GroupDiff;
import org.jabref.logic.l10n.Localization;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.groups.AllEntriesGroup;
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
    void acceptingRemovedGroupsClearsGroups() {
        metaData.setGroups(groupTree());

        GroupChange change = acceptChange();

        assertEquals(Localization.lang("Removed all groups"), change.getName());
        assertEquals(Optional.empty(), metaData.getGroups());

        edit.toChangeSet().inverted().apply();
        assertEquals(Optional.of(groupTree()), metaData.getGroups());
    }

    @Test
    void acceptingAddedGroupsInstallsGroups() {
        onDisk.setGroups(groupTree());

        GroupChange change = acceptChange();

        assertEquals(Localization.lang("Modified groups tree"), change.getName());
        assertEquals(Optional.of(groupTree()), metaData.getGroups());

        edit.toChangeSet().inverted().apply();
        assertEquals(Optional.empty(), metaData.getGroups());
    }

    private GroupChange acceptChange() {
        GroupDiff diff = GroupDiff.compare(metaData, onDisk).orElseThrow();
        GroupChange change = new GroupChange(diff, databaseContext, mock(DatabaseChangeResolverFactory.class));
        change.applyChange(edit);
        return change;
    }

    private static GroupTreeNode groupTree() {
        GroupTreeNode root = GroupTreeNode.fromGroup(new AllEntriesGroup("All entries"));
        root.addSubgroup(new ExplicitGroup("Books", GroupHierarchyType.INDEPENDENT, ','));
        return root;
    }
}
