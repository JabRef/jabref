package org.jabref.logic.bibtex.comparator;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;

import org.jabref.model.database.BibDatabase;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.database.BibDatabaseMode;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryTypeBuilder;
import org.jabref.model.entry.BibEntryTypesManager;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.types.EntryType;
import org.jabref.model.entry.types.UnknownEntryType;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

class BibDatabaseDiffTest {

    private static final EntryType MEASUREMENT = new UnknownEntryType("measurement");

    private final BibEntryTypesManager entryTypesManager = new BibEntryTypesManager();

    @Test
    void compareOfEmptyDatabasesReportsNoDifferences() {
        BibDatabaseDiff diff = BibDatabaseDiff.compare(new BibDatabaseContext(), new BibDatabaseContext(), entryTypesManager);

        assertEquals(Optional.empty(), diff.getPreambleDifferences());
        assertEquals(Optional.empty(), diff.getMetaDataDifferences());
        assertEquals(List.of(), diff.getBibStringDifferences());
        assertEquals(List.of(), diff.getEntryDifferences());
    }

    @Test
    void compareOfSameEntryReportsNoDifferences() {
        BibEntry entry = new BibEntry(BibEntry.DEFAULT_TYPE).withField(StandardField.TITLE, "test");

        BibDatabaseDiff diff = compareEntries(entry, entry);

        assertEquals(List.of(), diff.getEntryDifferences());
    }

    @Test
    void compareOfDifferentEntriesWithSameDataReportsNoDifferences() {
        BibEntry entryOne = new BibEntry(BibEntry.DEFAULT_TYPE).withField(StandardField.TITLE, "test");
        BibEntry entryTwo = new BibEntry(BibEntry.DEFAULT_TYPE).withField(StandardField.TITLE, "test");

        BibDatabaseDiff diff = compareEntries(entryOne, entryTwo);

        assertEquals(List.of(), diff.getEntryDifferences());
    }

    @Test
    void compareOfTwoEntriesWithSameContentAndLfEndingsReportsNoDifferences() {
        BibEntry entryOne = new BibEntry().withField(StandardField.COMMENT, "line1\n\nline3\n\nline5");
        BibEntry entryTwo = new BibEntry().withField(StandardField.COMMENT, "line1\n\nline3\n\nline5");

        BibDatabaseDiff diff = compareEntries(entryOne, entryTwo);

        assertEquals(List.of(), diff.getEntryDifferences());
    }

    @Test
    void compareOfTwoEntriesWithSameContentAndCrLfEndingsReportsNoDifferences() {
        BibEntry entryOne = new BibEntry().withField(StandardField.COMMENT, "line1\r\n\r\nline3\r\n\r\nline5");
        BibEntry entryTwo = new BibEntry().withField(StandardField.COMMENT, "line1\r\n\r\nline3\r\n\r\nline5");

        BibDatabaseDiff diff = compareEntries(entryOne, entryTwo);

        assertEquals(List.of(), diff.getEntryDifferences());
    }

    @Test
    void compareOfTwoEntriesWithSameContentAndMixedLineEndingsReportsNoDifferences() {
        BibEntry entryOne = new BibEntry().withField(StandardField.COMMENT, "line1\n\nline3\n\nline5");
        BibEntry entryTwo = new BibEntry().withField(StandardField.COMMENT, "line1\r\n\r\nline3\r\n\r\nline5");

        BibDatabaseDiff diff = compareEntries(entryOne, entryTwo);

        assertEquals(List.of(), diff.getEntryDifferences());
    }

    @Test
    void compareOfTwoDifferentEntriesWithDifferentDataReportsDifferences() {
        BibEntry entryOne = new BibEntry(BibEntry.DEFAULT_TYPE).withField(StandardField.TITLE, "test");
        BibEntry entryTwo = new BibEntry(BibEntry.DEFAULT_TYPE).withField(StandardField.TITLE, "another test");

        BibDatabaseDiff diff = compareEntries(entryOne, entryTwo);

        // two different entries between the databases
        assertEquals(2, diff.getEntryDifferences().size(), "incorrect amount of different entries");

        assertEquals(entryOne, diff.getEntryDifferences().getFirst().originalEntry(), "there is another value as originalEntry");
        assertNull(diff.getEntryDifferences().getFirst().newEntry(), "newEntry is not null");
        assertEquals(entryTwo, diff.getEntryDifferences().get(1).newEntry(), "there is another value as newEntry");
        assertNull(diff.getEntryDifferences().get(1).originalEntry(), "originalEntry is not null");
    }

    @Test
    void compareOfThreeDifferentEntriesWithDifferentDataReportsDifferences() {
        BibEntry entryOne = new BibEntry(BibEntry.DEFAULT_TYPE).withField(StandardField.TITLE, "test");
        BibEntry entryTwo = new BibEntry(BibEntry.DEFAULT_TYPE).withField(StandardField.TITLE, "another test");
        BibEntry entryThree = new BibEntry(BibEntry.DEFAULT_TYPE).withField(StandardField.TITLE, "again another test");
        BibDatabaseContext databaseOne = new BibDatabaseContext(new BibDatabase(List.of(entryOne)));
        BibDatabaseContext databaseTwo = new BibDatabaseContext(new BibDatabase(Arrays.asList(entryTwo, entryThree)));

        BibDatabaseDiff diff = BibDatabaseDiff.compare(databaseOne, databaseTwo, entryTypesManager);

        // three different entries between the databases
        assertEquals(3, diff.getEntryDifferences().size(), "incorrect amount of different entries");

        assertEquals(entryOne, diff.getEntryDifferences().getFirst().originalEntry(), "there is another value as originalEntry");
        assertNull(diff.getEntryDifferences().getFirst().newEntry(), "newEntry is not null");
        assertEquals(entryTwo, diff.getEntryDifferences().get(1).newEntry(), "there is another value as newEntry");
        assertNull(diff.getEntryDifferences().get(1).originalEntry(), "originalEntry is not null");
        assertEquals(entryThree, diff.getEntryDifferences().get(2).newEntry(), "there is another value as newEntry [2]");
        assertNull(diff.getEntryDifferences().get(2).originalEntry(), "originalEntry is not null [2]");
    }

    @Test
    void compareOfTwoEntriesWithEqualCitationKeysShouldReportsOneDifference() {
        BibEntry entryOne = new BibEntry(BibEntry.DEFAULT_TYPE)
                .withField(StandardField.TITLE, "test")
                .withField(StandardField.AUTHOR, "author")
                .withField(StandardField.YEAR, "2001")
                .withCitationKey("key");
        BibEntry entryTwo = new BibEntry(BibEntry.DEFAULT_TYPE)
                .withField(StandardField.TITLE, "test1")
                .withField(StandardField.AUTHOR, "writer")
                .withField(StandardField.YEAR, "1899")
                .withCitationKey("key");

        BibDatabaseDiff diff = compareEntries(entryOne, entryTwo);

        // two different entries between the databases
        assertEquals(1, diff.getEntryDifferences().size(), "incorrect amount of different entries");

        assertEquals(entryOne, diff.getEntryDifferences().getFirst().originalEntry(), "there is another value as originalEntry");
        assertEquals(entryTwo, diff.getEntryDifferences().getFirst().newEntry(), "there is another value as newEntry");
    }

    @Test
    void compareOfEntryAgainstEmptyDatabaseReportsDeletion() {
        BibEntry entry = new BibEntry().withField(StandardField.TITLE, "test");
        BibDatabaseContext originalDatabase = new BibDatabaseContext(new BibDatabase(List.of(entry)));

        BibDatabaseDiff diff = BibDatabaseDiff.compare(originalDatabase, new BibDatabaseContext(), entryTypesManager);

        assertEquals(List.of(new BibEntryDiff(entry, null)), diff.getEntryDifferences());
    }

    @Test
    void compareOfEntriesOfUnknownTypeWithOnlyOneEqualFieldReportsRemovalAndAddition() {
        BibEntry entryOne = createMeasurement("first reading", "lab A");
        BibEntry entryTwo = createMeasurement("totally other", "lab B");

        BibDatabaseDiff diff = compareEntries(entryOne, entryTwo);

        assertEquals(List.of(new BibEntryDiff(entryOne, null), new BibEntryDiff(null, entryTwo)), diff.getEntryDifferences());
    }

    // [utest->req~ux.external-library-changes.custom-entry-types~1]
    @Test
    void compareOfEntriesOfCustomTypeWithEqualRequiredFieldReportsOneModification() {
        entryTypesManager.addCustomOrModifiedType(
                new BibEntryTypeBuilder().withType(MEASUREMENT)
                                         .withRequiredFields(StandardField.NUMBER)
                                         .build(),
                BibDatabaseMode.BIBLATEX);
        BibEntry entryOne = createMeasurement("first reading", "lab A");
        BibEntry entryTwo = createMeasurement("totally other", "lab B");

        BibDatabaseDiff diff = compareEntries(entryOne, entryTwo);

        assertEquals(List.of(new BibEntryDiff(entryOne, entryTwo)), diff.getEntryDifferences());
    }

    // [utest->req~ux.external-library-changes.updated-entry-types~1]
    @Test
    void compareUsesEntryTypesCustomizedAfterFirstComparison() {
        BibEntry entryOne = createMeasurement("first reading", "lab A");
        BibEntry entryTwo = createMeasurement("totally other", "lab B");
        compareEntries(entryOne, entryTwo);
        BibEntryTypesManager storedEntryTypes = new BibEntryTypesManager();
        storedEntryTypes.addCustomOrModifiedType(
                new BibEntryTypeBuilder().withType(MEASUREMENT)
                                         .withRequiredFields(StandardField.NUMBER)
                                         .build(),
                BibDatabaseMode.BIBLATEX);

        entryTypesManager.replaceCustomOrModifiedTypes(storedEntryTypes);
        BibDatabaseDiff diff = compareEntries(entryOne, entryTwo);

        assertEquals(List.of(new BibEntryDiff(entryOne, entryTwo)), diff.getEntryDifferences());
    }

    // [utest->req~ux.external-library-changes.custom-entry-types~1]
    @ParameterizedTest
    @EnumSource(BibDatabaseMode.class)
    void compareAcrossModesUsesCustomTypeFromEitherSnapshot(BibDatabaseMode configuredMode) {
        registerMeasurementType(configuredMode);
        BibEntry original = createMeasurement("first reading", "lab A");
        BibEntry changed = createMeasurement("totally other", "lab B");
        BibDatabaseContext originalDatabase = new BibDatabaseContext(new BibDatabase(List.of(original)));
        originalDatabase.setMode(BibDatabaseMode.BIBTEX);
        BibDatabaseContext changedDatabase = new BibDatabaseContext(new BibDatabase(List.of(changed)));
        changedDatabase.setMode(BibDatabaseMode.BIBLATEX);

        assertEquals(List.of(new BibEntryDiff(original, changed)),
                BibDatabaseDiff.compare(originalDatabase, changedDatabase, entryTypesManager).getEntryDifferences());
        assertEquals(List.of(new BibEntryDiff(changed, original)),
                BibDatabaseDiff.compare(changedDatabase, originalDatabase, entryTypesManager).getEntryDifferences());
    }

    // [utest->req~ux.external-library-changes.custom-entry-types~1]
    @Test
    void compareFindsCustomRequiredFieldMatchBehindMoreSimilarCandidate() {
        registerMeasurementType(BibDatabaseMode.BIBLATEX);
        BibEntry original = createMeasurement("first reading", "lab A")
                .withField(StandardField.VOLUME, "12")
                .withField(StandardField.PUBLISHER, "Publisher");
        BibEntry changed = createMeasurement("totally other", "lab B");
        BibEntry unrelated = createMeasurement("unrelated title", "lab A")
                .withField(StandardField.NUMBER, "X-99")
                .withField(StandardField.VOLUME, "12")
                .withField(StandardField.PUBLISHER, "Publisher");
        BibDatabaseContext originalDatabase = new BibDatabaseContext(new BibDatabase(List.of(original)));
        BibDatabaseContext changedDatabase = new BibDatabaseContext(new BibDatabase(List.of(unrelated, changed)));

        assertEquals(List.of(new BibEntryDiff(original, changed), new BibEntryDiff(null, unrelated)),
                BibDatabaseDiff.compare(originalDatabase, changedDatabase, entryTypesManager).getEntryDifferences());
    }

    @Test
    void comparePrefersEqualCitationKeyOverMoreSimilarCandidate() {
        BibEntry original = createMeasurement("first reading", "lab A").withCitationKey("original");
        BibEntry changed = createMeasurement("totally other", "lab B").withCitationKey("original");
        BibEntry unrelated = createMeasurement("first reading", "lab A").withCitationKey("unrelated");
        BibDatabaseContext originalDatabase = new BibDatabaseContext(new BibDatabase(List.of(original)));
        BibDatabaseContext changedDatabase = new BibDatabaseContext(new BibDatabase(List.of(unrelated, changed)));

        assertEquals(List.of(new BibEntryDiff(original, changed), new BibEntryDiff(null, unrelated)),
                BibDatabaseDiff.compare(originalDatabase, changedDatabase, entryTypesManager).getEntryDifferences());
    }

    // [utest->req~ux.external-library-changes.custom-entry-types~1]
    @Test
    void compareDoesNotReuseExactlyMatchedEntryForDeletedCustomEntry() {
        registerMeasurementType(BibDatabaseMode.BIBLATEX);
        BibEntry unchanged = createMeasurement("first reading", "lab A");
        BibEntry deleted = createMeasurement("totally other", "lab B");
        BibDatabaseContext originalDatabase = new BibDatabaseContext(new BibDatabase(List.of(unchanged, deleted)));
        BibDatabaseContext changedDatabase = new BibDatabaseContext(new BibDatabase(List.of(unchanged)));

        assertEquals(List.of(new BibEntryDiff(deleted, null)),
                BibDatabaseDiff.compare(originalDatabase, changedDatabase, entryTypesManager).getEntryDifferences());
    }

    @Test
    void compareReportsModificationAndDeletionAmongManyUnchangedEntries() {
        List<BibEntry> originalEntries = IntStream.range(0, 200)
                                                  .mapToObj(index -> new BibEntry()
                                                          .withCitationKey("entry" + index)
                                                          .withField(StandardField.TITLE, "Title " + index))
                                                  .toList();
        BibEntry deleted = originalEntries.get(130);
        BibEntry modified = originalEntries.getLast();
        List<BibEntry> changedEntries = originalEntries.stream()
                                                       .filter(entry -> entry != deleted)
                                                       .map(BibEntry::new)
                                                       .toList();
        BibEntry changed = changedEntries.getLast().withField(StandardField.TITLE, "Changed title");
        BibDatabaseContext originalDatabase = new BibDatabaseContext(new BibDatabase(originalEntries));
        BibDatabaseContext changedDatabase = new BibDatabaseContext(new BibDatabase(changedEntries));

        List<BibEntryDiff> differences = BibDatabaseDiff.compare(originalDatabase, changedDatabase, entryTypesManager).getEntryDifferences();

        assertEquals(2, differences.size());
        assertEquals(Set.of(new BibEntryDiff(deleted, null), new BibEntryDiff(modified, changed)), Set.copyOf(differences));
    }

    @ParameterizedTest
    @CsvSource({"1, 2", "2, 1", "2, 3", "3, 2", "1, 4", "4, 1"})
    void comparePreservesMultiplicityOfIdenticalEntries(int originalCount, int changedCount) {
        List<BibEntry> originalEntries = IntStream.range(0, originalCount)
                                                  .mapToObj(_ -> createMeasurement("Identical reading", "Lab A"))
                                                  .toList();
        List<BibEntry> changedEntries = IntStream.range(0, changedCount)
                                                 .mapToObj(_ -> createMeasurement("Identical reading", "Lab A"))
                                                 .toList();
        BibDatabaseContext originalDatabase = new BibDatabaseContext(new BibDatabase(originalEntries));
        BibDatabaseContext changedDatabase = new BibDatabaseContext(new BibDatabase(changedEntries));

        List<BibEntryDiff> differences = BibDatabaseDiff.compare(originalDatabase, changedDatabase, entryTypesManager).getEntryDifferences();

        List<BibEntryDiff> expected = IntStream.range(0, Math.abs(originalCount - changedCount))
                                               .mapToObj(_ -> originalCount < changedCount
                                                              ? new BibEntryDiff(null, changedEntries.getLast())
                                                              : new BibEntryDiff(originalEntries.getLast(), null))
                                               .toList();
        assertEquals(expected, differences);
    }

    @Test
    void compareNormalizesUserCommentLineEndings() {
        BibEntry original = createMeasurement("Reading", "Lab A").withUserComments("First line\r\nSecond line\rLast line");
        BibEntry changed = createMeasurement("Reading", "Lab A").withUserComments("First line\nSecond line\nLast line");

        assertEquals(List.of(), compareEntries(original, changed).getEntryDifferences());
    }

    @Test
    void compareDistinguishesDifferentContentWithEqualStringHashes() {
        BibEntry original = new BibEntry().withCitationKey("key").withField(StandardField.TITLE, "Aa");
        BibEntry changed = new BibEntry().withCitationKey("key").withField(StandardField.TITLE, "BB");

        assertEquals(List.of(new BibEntryDiff(original, changed)), compareEntries(original, changed).getEntryDifferences());
    }

    @Test
    void compareIgnoresFieldInsertionOrder() {
        BibEntry original = new BibEntry().withField(StandardField.TITLE, "Reading").withField(StandardField.NOTE, "Lab A");
        BibEntry changed = new BibEntry().withField(StandardField.NOTE, "Lab A").withField(StandardField.TITLE, "Reading");

        assertEquals(List.of(), compareEntries(original, changed).getEntryDifferences());
    }

    @Test
    void compareOfEmptyDatabaseAgainstEntriesReportsAllAdditions() {
        BibEntry first = new BibEntry().withField(StandardField.TITLE, "First");
        BibEntry second = new BibEntry().withField(StandardField.TITLE, "Second");
        BibDatabaseContext changedDatabase = new BibDatabaseContext(new BibDatabase(List.of(first, second)));

        assertEquals(List.of(new BibEntryDiff(null, second), new BibEntryDiff(null, first)),
                BibDatabaseDiff.compare(new BibDatabaseContext(), changedDatabase, entryTypesManager).getEntryDifferences());
    }

    @Test
    void compareChecksHighestScoringDuplicateBeforeLowerScoringDuplicate() {
        registerMeasurementType(BibDatabaseMode.BIBLATEX);
        BibEntryTypesManager checkedTypes = spy(entryTypesManager);
        BibEntry original = createMeasurement("Original", "Lab A");
        BibEntry lowerScore = createMeasurement("Z low", "Lab B");
        BibEntry higherScore = createMeasurement("A high", "Lab A");
        BibDatabaseContext originalDatabase = new BibDatabaseContext(new BibDatabase(List.of(original)));
        BibDatabaseContext changedDatabase = new BibDatabaseContext(new BibDatabase(List.of(lowerScore, higherScore)));

        assertEquals(List.of(new BibEntryDiff(original, higherScore), new BibEntryDiff(null, lowerScore)),
                BibDatabaseDiff.compare(originalDatabase, changedDatabase, checkedTypes).getEntryDifferences());
        verify(checkedTypes).enrich(MEASUREMENT, BibDatabaseMode.BIBLATEX);
    }

    @Test
    void compareRetainsCandidateOrderWhenDuplicateScoresTie() {
        registerMeasurementType(BibDatabaseMode.BIBLATEX);
        BibEntry original = createMeasurement("Original", "Lab A");
        BibEntry first = createMeasurement("Z first", "Lab B");
        BibEntry second = createMeasurement("A second", "Lab B");
        BibDatabaseContext originalDatabase = new BibDatabaseContext(new BibDatabase(List.of(original)));
        BibDatabaseContext changedDatabase = new BibDatabaseContext(new BibDatabase(List.of(first, second)));

        assertEquals(List.of(new BibEntryDiff(original, first), new BibEntryDiff(null, second)),
                BibDatabaseDiff.compare(originalDatabase, changedDatabase, entryTypesManager).getEntryDifferences());
    }

    private void registerMeasurementType(BibDatabaseMode mode) {
        entryTypesManager.addCustomOrModifiedType(
                new BibEntryTypeBuilder().withType(MEASUREMENT)
                                         .withRequiredFields(StandardField.NUMBER)
                                         .build(),
                mode);
    }

    private BibEntry createMeasurement(String title, String note) {
        return new BibEntry(MEASUREMENT)
                .withField(StandardField.NUMBER, "M-42")
                .withField(StandardField.TITLE, title)
                .withField(StandardField.NOTE, note);
    }

    private BibDatabaseDiff compareEntries(BibEntry entryOne, BibEntry entryTwo) {
        BibDatabaseContext databaseOne = new BibDatabaseContext(new BibDatabase(List.of(entryOne)));
        BibDatabaseContext databaseTwo = new BibDatabaseContext(new BibDatabase(List.of(entryTwo)));

        return BibDatabaseDiff.compare(databaseOne, databaseTwo, entryTypesManager);
    }
}
