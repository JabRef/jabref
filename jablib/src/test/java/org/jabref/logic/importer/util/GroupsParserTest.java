package org.jabref.logic.importer.util;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;

import javafx.scene.paint.Color;

import org.jabref.logic.auxparser.DefaultAuxParser;
import org.jabref.logic.exporter.GroupSerializer;
import org.jabref.logic.importer.ParseException;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.groups.AbstractGroup;
import org.jabref.model.groups.AllEntriesGroup;
import org.jabref.model.groups.AutomaticDateGroup;
import org.jabref.model.groups.AutomaticEntryTypeGroup;
import org.jabref.model.groups.AutomaticGroup;
import org.jabref.model.groups.AutomaticKeywordGroup;
import org.jabref.model.groups.AutomaticPersonsGroup;
import org.jabref.model.groups.DateGranularity;
import org.jabref.model.groups.ExplicitGroup;
import org.jabref.model.groups.GroupHierarchyType;
import org.jabref.model.groups.GroupTreeNode;
import org.jabref.model.groups.SearchGroup;
import org.jabref.model.groups.TexGroup;
import org.jabref.model.groups.UnknownGroup;
import org.jabref.model.metadata.MetaData;
import org.jabref.model.search.SearchFlags;
import org.jabref.model.util.DummyFileUpdateMonitor;
import org.jabref.model.util.FileUpdateMonitor;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GroupsParserTest {
    private FileUpdateMonitor fileMonitor;
    private MetaData metaData;

    @BeforeEach
    void setUp() {
        fileMonitor = new DummyFileUpdateMonitor();
        metaData = new MetaData();
    }

    // For https://github.com/JabRef/jabref/issues/1681
    @Test
    void fromStringParsesExplicitGroupWithEscapedCharacterInName() throws ParseException {
        ExplicitGroup expected = new ExplicitGroup("B{\\\"{o}}hmer", GroupHierarchyType.INDEPENDENT, ',');
        AbstractGroup parsed = GroupsParser.fromString("ExplicitGroup:B{\\\\\"{o}}hmer;0;", ',', fileMonitor, metaData, "userAndHost");

        assertEquals(expected, parsed);
    }

    @Test
    void keywordDelimiterThatNeedsToBeEscaped() throws ParseException {
        AutomaticGroup expected = new AutomaticKeywordGroup("group1", GroupHierarchyType.INDEPENDENT, StandardField.KEYWORDS, ';', '>');
        AbstractGroup parsed = GroupsParser.fromString("AutomaticKeywordGroup:group1;0;keywords;\\;;>;1;;;;;", ';', fileMonitor, metaData, "userAndHost");
        assertEquals(expected, parsed);
    }

    @Test
    void hierarchicalDelimiterThatNeedsToBeEscaped() throws ParseException {
        AutomaticGroup expected = new AutomaticKeywordGroup("group1", GroupHierarchyType.INDEPENDENT, StandardField.KEYWORDS, ',', ';');
        AbstractGroup parsed = GroupsParser.fromString("AutomaticKeywordGroup:group1;0;keywords;,;\\;;1;;;;;", ';', fileMonitor, metaData, "userAndHost");
        assertEquals(expected, parsed);
    }

    @Test
    void fromStringThrowsParseExceptionForNotEscapedGroupName() {
        assertThrows(ParseException.class, () -> GroupsParser.fromString("ExplicitGroup:slit\\\\;0\\;mertsch_slit2_2007\\;;", ',', fileMonitor, metaData, "userAndHost"));
    }

    @Test
    void importSubGroups() throws ParseException {

        List<String> orderedData = Arrays.asList("0 AllEntriesGroup:", "1 ExplicitGroup:1;0;",
                "2 ExplicitGroup:2;0;", "0 ExplicitGroup:3;0;");
        // Create group hierarchy:
        //  Level 0 Name: All entries
        //  Level 1 Name: 1
        //  Level 2 Name: 2
        //  Level 1 Name: 3

        GroupTreeNode rootNode = new GroupTreeNode(
                new ExplicitGroup("All entries", GroupHierarchyType.INDEPENDENT, ','));

        AbstractGroup firstSubGrpLvl1 = new ExplicitGroup("1", GroupHierarchyType.INDEPENDENT, ',');
        rootNode.addSubgroup(firstSubGrpLvl1);

        AbstractGroup subLvl2 = new ExplicitGroup("2", GroupHierarchyType.INDEPENDENT, ',');
        rootNode.getFirstChild().ifPresent(c -> c.addSubgroup(subLvl2));

        AbstractGroup thirdSubGrpLvl1 = new ExplicitGroup("3", GroupHierarchyType.INDEPENDENT, ',');
        rootNode.addSubgroup(thirdSubGrpLvl1);

        GroupTreeNode parsedNode = GroupsParser.importGroups(orderedData, ',', fileMonitor, metaData, "userAndHost").orElseThrow();
        assertEquals(rootNode.getChildren(), parsedNode.getChildren());
    }

    @Test
    void fromStringParsesExplicitGroupWithIconAndDescription() throws ParseException {
        ExplicitGroup expected = new ExplicitGroup("myExplicitGroup", GroupHierarchyType.INDEPENDENT, ',');
        expected.setIconName("test icon");
        expected.setExpanded(true);
        expected.setColor(Color.ALICEBLUE.toString());
        expected.setDescription("test description");
        AbstractGroup parsed = GroupsParser.fromString("StaticGroup:myExplicitGroup;0;1;0xf0f8ffff;test icon;test description;", ',', fileMonitor, metaData, "userAndHost");

        assertEquals(expected, parsed);
    }

    @Test
    void fromStringParsesAutomaticKeywordGroup() throws ParseException {
        AutomaticGroup expected = new AutomaticKeywordGroup("myAutomaticGroup", GroupHierarchyType.INDEPENDENT, StandardField.KEYWORDS, ',', '>');
        AbstractGroup parsed = GroupsParser.fromString("AutomaticKeywordGroup:myAutomaticGroup;0;keywords;,;>;1;;;;", ',', fileMonitor, metaData, "userAndHost");
        assertEquals(expected, parsed);
    }

    @Test
    void fromStringParsesAutomaticPersonGroup() throws ParseException {
        AutomaticPersonsGroup expected = new AutomaticPersonsGroup("myAutomaticGroup", GroupHierarchyType.INDEPENDENT, StandardField.AUTHOR);
        AbstractGroup parsed = GroupsParser.fromString("AutomaticPersonsGroup:myAutomaticGroup;0;author;1;;;;", ',', fileMonitor, metaData, "userAndHost");
        assertEquals(expected, parsed);
    }

    @Test
    void fromStringParsesAutomaticEntryTypeGroupWithDescription() throws ParseException {
        AutomaticEntryTypeGroup expected = new AutomaticEntryTypeGroup("Entry types", GroupHierarchyType.INDEPENDENT);
        expected.setDescription("Group by entry type");
        AbstractGroup parsed = GroupsParser.fromString("AutomaticEntryTypeGroup:Entry types;0;1;;;Group by entry type;", ',', fileMonitor, metaData, "userAndHost");
        assertEquals(expected, parsed);
    }

    @Test
    void fromStringParsesTexGroup() throws ParseException, IOException {
        TexGroup expected = TexGroup.create("myTexGroup", GroupHierarchyType.INDEPENDENT, Path.of("path", "To", "File"), new DefaultAuxParser(new BibDatabase()), metaData, "userAndHost");
        AbstractGroup parsed = GroupsParser.fromString("TexGroup:myTexGroup;0;path/To/File;1;;;;", ',', fileMonitor, metaData, "userAndHost");
        assertEquals(expected, parsed);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            FutureGroup:From the future;0;some data;1;;;; | From the future
            FutureGroup:Semi\\;colon;0;                  | Semi;colon
            FutureGroup:                                  | FutureGroup:
            FutureGroup:;                                 | FutureGroup:;
            No type prefix                                | No type prefix
            """)
    void fromStringKeepsUnknownGroup(String serializedGroup, String expectedName) throws ParseException {
        AbstractGroup parsed = GroupsParser.fromString(serializedGroup, ',', fileMonitor, metaData, "userAndHost");

        assertEquals(new UnknownGroup(expectedName, serializedGroup), parsed);
        assertEquals(expectedName, parsed.getName());
    }

    @Test
    void fromStringParsesSearchGroup() throws ParseException {
        SearchGroup expected = new SearchGroup("Data", GroupHierarchyType.INCLUDING, "project=data|number|quant*", EnumSet.of(SearchFlags.REGULAR_EXPRESSION));
        AbstractGroup parsed = GroupsParser.fromString("SearchGroup:Data;2;project=data|number|quant*;0;1;1;;;;;", ',', fileMonitor, metaData, "userAndHost");
        assertEquals(expected, parsed);
    }

    @Test
    void importGroupsMarksSearchGroupPresenceInMetaData() throws ParseException {
        List<String> groupData = List.of(
                "0 AllEntriesGroup:;",
                "1 SearchGroup:Data;2;project=data|number|quant*;0;1;1;;;;;"
        );

        GroupsParser.importGroups(groupData, ',', fileMonitor, metaData, "userAndHost");

        assertTrue(metaData.containsSearchGroups());
    }

    @Test
    void fromStringParsesAutomaticDateGroupWithYearGranularity() throws ParseException {
        AutomaticDateGroup expected = new AutomaticDateGroup("By Year", GroupHierarchyType.INDEPENDENT, StandardField.DATE, DateGranularity.YEAR);
        AbstractGroup parsed = GroupsParser.fromString("AutomaticDateGroup:By Year;0;date;YEAR;1;;;;", ',', fileMonitor, metaData, "userAndHost");
        assertEquals(expected, parsed);
    }

    @Test
    void fromStringParsesAutomaticDateGroupWithMonthGranularity() throws ParseException {
        AutomaticDateGroup expected = new AutomaticDateGroup("By Month", GroupHierarchyType.INCLUDING, StandardField.YEAR, DateGranularity.MONTH);
        AbstractGroup parsed = GroupsParser.fromString("AutomaticDateGroup:By Month;2;year;MONTH;1;;;;", ',', fileMonitor, metaData, "userAndHost");
        assertEquals(expected, parsed);
    }

    @Test
    void fromStringParsesAutomaticDateGroupWithFullDateGranularity() throws ParseException {
        AutomaticDateGroup expected = new AutomaticDateGroup("By Date", GroupHierarchyType.REFINING, StandardField.DATE, DateGranularity.FULL_DATE);
        AbstractGroup parsed = GroupsParser.fromString("AutomaticDateGroup:By Date;1;date;FULL_DATE;1;;;;", ',', fileMonitor, metaData, "userAndHost");
        assertEquals(expected, parsed);
    }

    @Test
    void fromStringParsesAutomaticDateGroupWithColorAndIcon() throws ParseException {
        AutomaticDateGroup expected = new AutomaticDateGroup("Publications", GroupHierarchyType.INDEPENDENT, StandardField.YEAR, DateGranularity.YEAR);
        expected.setColor(Color.BLUE.toString());
        expected.setIconName("calendar");
        expected.setDescription("Group by publication year");
        AbstractGroup parsed = GroupsParser.fromString("AutomaticDateGroup:Publications;0;year;YEAR;1;0x0000ffff;calendar;Group by publication year;", ',', fileMonitor, metaData, "userAndHost");
        assertEquals(expected, parsed);
    }

    @Test
    void fromStringParsesSmartGroupAndMigratesToExplicitGroup() throws ParseException {
        ExplicitGroup expected = new ExplicitGroup("MySmartGroup", GroupHierarchyType.INDEPENDENT, ',');
        AbstractGroup parsed = GroupsParser.fromString("SmartGroup:MySmartGroup;0;", ',', fileMonitor, metaData, "userAndHost");

        assertEquals(expected, parsed);
    }

    @Test
    void roundtripSmartGroupToExplicitGroup() throws ParseException {
        // Read old SmartGroup format
        String smartGroupString = "SmartGroup:MyGroup;0;1;0xf0f8ffff;icon-name;Group description;";
        AbstractGroup parsed = GroupsParser.fromString(smartGroupString, ',', fileMonitor, metaData, "userAndHost");
        assertEquals(ExplicitGroup.class, parsed.getClass());

        // Store in new format (serialize)
        GroupSerializer serializer = new GroupSerializer();
        List<String> serialized = serializer.serializeTree(GroupTreeNode.fromGroup(parsed));
        String serializedString = serialized.getFirst().substring(2); // Remove level prefix "0 "

        // Verify it's stored as StaticGroup (ExplicitGroup format), not SmartGroup
        assertTrue(serializedString.startsWith("StaticGroup:"));

        // Read the new format
        AbstractGroup roundtripParsed = GroupsParser.fromString(serializedString, ',', fileMonitor, metaData, "userAndHost");

        assertEquals(ExplicitGroup.class, roundtripParsed.getClass());
        assertEquals(parsed, roundtripParsed);
    }

    // [utest->req~groups.unknown-types.preserved~1]
    @Test
    void subgroupsOfUnknownGroupStayBelowIt() throws ParseException {
        List<String> groupData = List.of(
                "0 AllEntriesGroup:;",
                "1 StaticGroup:Known;0;1;;;;",
                "1 FutureGroup:From the future;0;some data;1;;;;",
                "2 StaticGroup:Child;0;1;;;;"
        );

        GroupTreeNode expected = GroupTreeNode.fromGroup(new AllEntriesGroup("All entries"));
        expected.addSubgroup(new ExplicitGroup("Known", GroupHierarchyType.INDEPENDENT, ','));
        expected.addSubgroup(new UnknownGroup("From the future", "FutureGroup:From the future;0;some data;1;;;;"))
                .addSubgroup(new ExplicitGroup("Child", GroupHierarchyType.INDEPENDENT, ','));

        assertEquals(expected.getChildren(), GroupsParser.importGroups(groupData, ',', fileMonitor, metaData, "userAndHost").orElseThrow().getChildren());
    }

    // [utest->req~groups.unknown-types.preserved~1]
    @Test
    void unknownGroupIsWrittenBackUnchanged() throws ParseException {
        List<String> groupData = List.of(
                "0 AllEntriesGroup:",
                "1 FutureGroup:Semi\\;colon;0;C:\\\\data\\;more;x\\y; ",
                "2 StaticGroup:Child;0;1;;;;"
        );

        GroupTreeNode root = GroupsParser.importGroups(groupData, ',', fileMonitor, metaData, "userAndHost").orElseThrow();

        assertEquals(groupData, new GroupSerializer().serializeTree(root));
    }

    @Test
    void importGroupsReturnsEmptyWithoutGroups() throws ParseException {
        assertEquals(Optional.empty(), GroupsParser.importGroups(List.of(), ',', fileMonitor, metaData, "userAndHost"));
    }
}
