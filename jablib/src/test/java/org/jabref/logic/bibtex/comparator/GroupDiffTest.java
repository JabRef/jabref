package org.jabref.logic.bibtex.comparator;

import java.util.EnumSet;
import java.util.Optional;
import java.util.stream.Stream;

import org.jabref.model.entry.field.StandardField;
import org.jabref.model.groups.AbstractGroup;
import org.jabref.model.groups.AllEntriesGroup;
import org.jabref.model.groups.AutomaticKeywordGroup;
import org.jabref.model.groups.ExplicitGroup;
import org.jabref.model.groups.GroupHierarchyType;
import org.jabref.model.groups.GroupTreeNode;
import org.jabref.model.groups.SearchGroup;
import org.jabref.model.groups.WordKeywordGroup;
import org.jabref.model.metadata.MetaData;
import org.jabref.model.search.SearchFlags;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GroupDiffTest {

    private final MetaData originalMetaData = mock(MetaData.class);
    private final MetaData newMetaData = mock(MetaData.class);
    private GroupTreeNode rootOriginal;

    @BeforeEach
    void setup() {
        rootOriginal = GroupTreeNode.fromGroup(new AllEntriesGroup("All entries"));
        rootOriginal.addSubgroup(new ExplicitGroup("ExplicitA", GroupHierarchyType.INCLUDING, ','));
        GroupTreeNode parent = rootOriginal
                .addSubgroup(new ExplicitGroup("ExplicitParent", GroupHierarchyType.INDEPENDENT, ','));
        parent.addSubgroup(new ExplicitGroup("ExplicitNode", GroupHierarchyType.REFINING, ','));
    }

    @Test
    void compareEmptyGroups() {
        when(originalMetaData.getGroups()).thenReturn(Optional.empty());
        when(newMetaData.getGroups()).thenReturn(Optional.empty());

        assertEquals(Optional.empty(), GroupDiff.compare(originalMetaData, newMetaData));
    }

    @Test
    void compareGroupWithItself() {
        when(originalMetaData.getGroups()).thenReturn(Optional.of(rootOriginal));
        when(newMetaData.getGroups()).thenReturn(Optional.of(rootOriginal));

        assertEquals(Optional.empty(), GroupDiff.compare(originalMetaData, newMetaData));
    }

    @Test
    void compareWithChangedGroup() {
        GroupTreeNode rootModified = GroupTreeNode.fromGroup(new AllEntriesGroup("All entries"));
        rootModified.addSubgroup(new ExplicitGroup("ExplicitA", GroupHierarchyType.INCLUDING, ','));

        when(originalMetaData.getGroups()).thenReturn(Optional.of(rootOriginal));
        when(newMetaData.getGroups()).thenReturn(Optional.of(rootModified));

        assertEquals(Optional.of(new GroupDiff(Optional.of(rootOriginal), Optional.of(rootModified))),
                GroupDiff.compare(originalMetaData, newMetaData));
    }

    static Stream<AbstractGroup> compareWithRecoloredGroup() {
        return Stream.of(
                new ExplicitGroup("Explicit", GroupHierarchyType.INDEPENDENT, ','),
                new SearchGroup("Search", GroupHierarchyType.INDEPENDENT, "year > 2000", EnumSet.noneOf(SearchFlags.class)),
                new WordKeywordGroup("Keyword", GroupHierarchyType.INDEPENDENT, StandardField.KEYWORDS, "physics", false, ',', false),
                new AutomaticKeywordGroup("Automatic", GroupHierarchyType.INDEPENDENT, StandardField.KEYWORDS, ',', '>'));
    }

    @ParameterizedTest
    @MethodSource
    void compareWithRecoloredGroup(AbstractGroup group) {
        AbstractGroup recolored = group.deepCopy();
        recolored.setColor("#ff0000");
        Optional<GroupTreeNode> original = Optional.of(GroupTreeNode.fromGroup(group));
        Optional<GroupTreeNode> modified = Optional.of(GroupTreeNode.fromGroup(recolored));
        when(originalMetaData.getGroups()).thenReturn(original);
        when(newMetaData.getGroups()).thenReturn(modified);

        assertEquals(Optional.of(new GroupDiff(original, modified)), GroupDiff.compare(originalMetaData, newMetaData));
    }

    @Test
    void compareWithRemovedGroups() {
        when(originalMetaData.getGroups()).thenReturn(Optional.of(rootOriginal));
        when(newMetaData.getGroups()).thenReturn(Optional.empty());

        assertEquals(Optional.of(new GroupDiff(Optional.of(rootOriginal), Optional.empty())),
                GroupDiff.compare(originalMetaData, newMetaData));
    }
}
