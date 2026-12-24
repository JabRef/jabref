package org.jabref.model.database;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import javafx.collections.ListChangeListener;
import javafx.collections.MapChangeListener;

import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibtexString;
import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.field.InternalField;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.field.UnknownField;
import org.jabref.model.entry.types.StandardEntryType;
import org.jabref.model.event.EventListenerTest;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BibDatabaseTest {

    private BibDatabase database;
    private final BibtexString bibtexString = new BibtexString("DSP", "Digital Signal Processing");

    @BeforeEach
    void setUp() {
        database = new BibDatabase();
    }

    @Test
    void insertEntryAddsEntryToEntriesList() {
        BibEntry entry = new BibEntry();
        database.insertEntry(entry);
        assertEquals(1, database.getEntries().size());
        assertEquals(1, database.getEntryCount());
        assertEquals(entry, database.getEntries().getFirst());
    }

    @Test
    void citationKeyLookupReflectsChangesDuringObservableMapNotification() {
        BibEntry entry = new BibEntry().withCitationKey("old");
        List<Optional<BibEntry>> observed = new ArrayList<>();
        entry.getFieldsObservable().addListener((MapChangeListener<Field, String>) change -> {
            if (change.getKey() == InternalField.KEY_FIELD) {
                observed.add(database.getEntryByCitationKey("new"));
                observed.add(database.getEntryByCitationKey("old"));
            }
        });
        database.insertEntry(entry);

        entry.setCitationKey("new");

        assertEquals(List.of(Optional.of(entry), Optional.empty()), observed);
    }

    @Test
    void citationKeyLookupObservesConcurrentRenameBeforeFieldEvent() throws Exception {
        BibEntry entry = new BibEntry().withCitationKey("old");
        CountDownLatch changed = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        entry.getFieldsObservable().addListener((MapChangeListener<Field, String>) change -> {
            if (change.getKey() == InternalField.KEY_FIELD) {
                changed.countDown();
                assertTrue(assertDoesNotThrow(() -> release.await(5, TimeUnit.SECONDS)));
            }
        });
        database.insertEntry(entry);

        try (var executor = Executors.newSingleThreadExecutor()) {
            var rename = executor.submit(() -> entry.setCitationKey("new"));
            try {
                assertTrue(changed.await(5, TimeUnit.SECONDS));
                assertEquals(Optional.of(entry), database.getEntryByCitationKey("new"));
                assertEquals(Optional.empty(), database.getEntryByCitationKey("old"));
            } finally {
                release.countDown();
            }
            rename.get(5, TimeUnit.SECONDS);
        }
    }

    @Test
    void citationKeyLookupKeepsDatabaseOrderWhenDuplicateKeysChange() {
        BibEntry first = new BibEntry().withCitationKey("first");
        BibEntry second = new BibEntry().withCitationKey("shared");
        database.insertEntries(List.of(second, first));
        first.setCitationKey("shared");
        assertSame(first, database.getEntryByCitationKey("shared").orElseThrow());

        database.removeEntry(first);
        assertSame(second, database.getEntryByCitationKey("shared").orElseThrow());
        second.clearCitationKey();
        assertEquals(Optional.empty(), database.getEntryByCitationKey("shared"));
    }

    @Test
    void cachedCitationKeyLookupUsesLiveOrderAfterAnEntryChanges() {
        BibEntry first = new BibEntry().withCitationKey("first");
        BibEntry second = new BibEntry().withCitationKey("shared");
        database.insertEntries(List.of(second, first));

        database.withCachedCitationKeyLookups(() -> {
            assertSame(second, database.getInheritanceSource("shared").orElseThrow());
            first.setCitationKey("shared");
            assertSame(first, database.getInheritanceSource("shared").orElseThrow());
        });
    }

    @Test
    void containsEntryIdFindsEntry() {
        BibEntry entry = new BibEntry();
        assertFalse(database.containsEntryWithId(entry.getId()));
        database.insertEntry(entry);
        assertTrue(database.containsEntryWithId(entry.getId()));
    }

    @Test
    void insertEntryWithSameIdDoesNotThrowException() {
        BibEntry entry0 = new BibEntry();
        database.insertEntry(entry0);

        BibEntry entry1 = new BibEntry();
        entry1.setId(entry0.getId());
        database.insertEntry(entry1);
    }

    @Test
    void removeEntryRemovesEntryFromEntriesList() {
        BibEntry entry = new BibEntry();
        database.insertEntry(entry);

        database.removeEntry(entry);
        assertEquals(List.of(), database.getEntries());
        assertFalse(database.containsEntryWithId(entry.getId()));
    }

    @Test
    void removeSomeEntriesRemovesThoseEntriesFromEntriesList() {
        BibEntry entry1 = new BibEntry();
        BibEntry entry2 = new BibEntry();
        BibEntry entry3 = new BibEntry();
        List<BibEntry> allEntries = Arrays.asList(entry1, entry2, entry3);
        database.insertEntries(allEntries);
        List<BibEntry> entriesToDelete = Arrays.asList(entry1, entry3);
        database.removeEntries(entriesToDelete);
        assertEquals(List.of(entry2), database.getEntries());
        assertFalse(database.containsEntryWithId(entry1.getId()));
        assertTrue(database.containsEntryWithId(entry2.getId()));
        assertFalse(database.containsEntryWithId(entry3.getId()));
    }

    @Test
    void removeEntryNotifiesOnlyAboutTheRemovedEntry() {
        BibEntry entry1 = new BibEntry();
        BibEntry entry2 = new BibEntry();
        BibEntry entry3 = new BibEntry();
        database.insertEntries(entry1, entry2, entry3);

        List<List<BibEntry>> addedEntries = new ArrayList<>();
        List<List<BibEntry>> removedEntries = new ArrayList<>();
        database.getEntries().addListener((ListChangeListener<BibEntry>) change -> {
            while (change.next()) {
                addedEntries.add(List.copyOf(change.getAddedSubList()));
                removedEntries.add(List.copyOf(change.getRemoved()));
            }
        });

        database.removeEntry(entry2);

        assertEquals(List.of(List.of()), addedEntries);
        assertEquals(List.of(List.of(entry2)), removedEntries);
    }

    @Test
    void removeAllEntriesRemovesAllEntriesFromEntriesList() {
        List<BibEntry> allEntries = new ArrayList<>();
        BibEntry entry1 = new BibEntry();
        BibEntry entry2 = new BibEntry();
        BibEntry entry3 = new BibEntry();
        allEntries.add(entry1);
        allEntries.add(entry2);
        allEntries.add(entry3);

        database.removeEntries(allEntries);
        assertEquals(List.of(), database.getEntries());
        assertFalse(database.containsEntryWithId(entry1.getId()));
        assertFalse(database.containsEntryWithId(entry2.getId()));
        assertFalse(database.containsEntryWithId(entry3.getId()));
    }

    @Test
    void removeManyEntriesReplacesEntriesList() {
        List<BibEntry> entriesToDelete = IntStream.range(0, 11)
                                                  .mapToObj(_ -> new BibEntry())
                                                  .toList();
        BibEntry remainingEntry = new BibEntry();
        database.insertEntries(entriesToDelete);
        database.insertEntry(remainingEntry);

        List<Boolean> replacementChanges = new ArrayList<>();
        database.getEntries().addListener((ListChangeListener<BibEntry>) change -> {
            while (change.next()) {
                replacementChanges.add(change.wasReplaced());
            }
        });

        database.removeEntries(entriesToDelete);

        assertEquals(List.of(true), replacementChanges);
        assertEquals(List.of(remainingEntry), database.getEntries());
    }

    @Test
    void getEntriesSnapshotRemainsStableAfterEntriesAreRemoved() {
        BibEntry entryToDelete = new BibEntry();
        BibEntry remainingEntry = new BibEntry();
        database.insertEntries(entryToDelete, remainingEntry);

        List<BibEntry> entriesSnapshot = database.getEntriesSnapshot();
        database.removeEntry(entryToDelete);

        assertEquals(List.of(entryToDelete, remainingEntry), entriesSnapshot);
        assertEquals(List.of(remainingEntry), database.getEntries());
    }

    @Test
    void insertNullEntryThrowsException() {
        assertThrows(NullPointerException.class, () -> database.insertEntry(null));
    }

    @Test
    void removeNullEntryThrowsException() {
        assertThrows(NullPointerException.class, () -> database.removeEntry(null));
    }

    @Test
    void emptyDatabaseHasNoStrings() {
        assertEquals(Set.of(), database.getStringKeySet());
        assertTrue(database.hasNoStrings());
    }

    @Test
    void databaseHasStringAfterInsertion() {
        database.addString(bibtexString);
        assertFalse(database.hasNoStrings());
    }

    @Test
    void databaseStringKeySetIncreasesAfterStringInsertion() {
        assertEquals(0, database.getStringKeySet().size());

        database.addString(bibtexString);

        assertEquals(1, database.getStringKeySet().size());
    }

    @Test
    void databaseStringCountIncreasesAfterStringInsertion() {
        assertEquals(0, database.getStringCount());

        database.addString(bibtexString);

        assertEquals(1, database.getStringCount());
    }

    @Test
    void databaseContainsNewStringInStringValues() {
        database.addString(bibtexString);

        assertTrue(database.getStringValues().contains(bibtexString));
    }

    @Test
    void retrieveInsertedStringById() {
        database.addString(bibtexString);

        assertTrue(database.getStringKeySet().contains(bibtexString.getId()));
    }

    @Test
    void stringIsNotModifiedAfterInsertion() {
        database.addString(bibtexString);

        assertEquals(Optional.of(bibtexString), database.getString(bibtexString.getId()));
    }

    @Test
    void databaseHasNoStringsAfterRemoval() {
        database.addString(bibtexString);
        assertFalse(database.hasNoStrings());

        database.removeString(bibtexString.getId());
        assertTrue(database.hasNoStrings());
    }

    @Test
    void stringKeySizeIsEmptyAfterRemoval() {
        database.addString(bibtexString);

        database.removeString(bibtexString.getId());
        assertEquals(0, database.getStringKeySet().size());
    }

    @Test
    void stringCountIsZeroAfterRemoval() {
        database.addString(bibtexString);
        assertEquals(1, database.getStringCount());

        database.removeString(bibtexString.getId());
        assertEquals(0, database.getStringCount());
    }

    @Test
    void stringValuesDoesNotContainStringAfterRemoval() {
        database.addString(bibtexString);
        assertTrue(database.getStringValues().contains(bibtexString));

        database.removeString(bibtexString.getId());
        assertFalse(database.getStringValues().contains(bibtexString));
    }

    @Test
    void stringKeySetDoesNotContainStringIdAfterRemoval() {
        database.addString(bibtexString);
        assertTrue(database.getStringKeySet().contains(bibtexString.getId()));

        database.removeString(bibtexString.getId());
        assertFalse(database.getStringKeySet().contains(bibtexString.getId()));
    }

    @Test
    void databaseReturnsNullForRemovedString() {
        database.addString(bibtexString);
        assertEquals(Optional.of(bibtexString), database.getString(bibtexString.getId()));

        database.removeString(bibtexString.getId());
        assertTrue(database.getString(bibtexString.getId()).isEmpty());
    }

    @Test
    void hasStringLabelFindsString() {
        database.addString(bibtexString);
        assertTrue(database.hasStringByName("DSP"));
        assertFalse(database.hasStringByName("VLSI"));
    }

    @Test
    void setSingleStringAsCollection() {
        List<BibtexString> strings = List.of(bibtexString);
        database.setStrings(strings);
        assertEquals(Optional.of(bibtexString), database.getStringByName("DSP"));
    }

    @Test
    void setStringAsCollectionWithUpdatedContentThrowsKeyCollisionException() {
        BibtexString newContent = new BibtexString("DSP", "ABCD");
        List<BibtexString> strings = Arrays.asList(bibtexString, newContent);
        assertThrows(KeyCollisionException.class, () -> database.setStrings(strings));
    }

    @Test
    void setStringAsCollectionWithNewContent() {
        BibtexString vlsi = new BibtexString("VLSI", "Very Large Scale Integration");
        List<BibtexString> strings = Arrays.asList(bibtexString, vlsi);
        database.setStrings(strings);
        assertEquals(Optional.of(bibtexString), database.getStringByName("DSP"));
        assertEquals(Optional.of(vlsi), database.getStringByName("VLSI"));
    }

    @Test
    void addSameStringLabelTwiceThrowsKeyCollisionException() {
        database.addString(bibtexString);
        final BibtexString finalString = new BibtexString("DSP", "Digital Signal Processor");

        assertThrows(KeyCollisionException.class, () -> database.addString(finalString));
    }

    @Test
    void addSameStringIdTwiceThrowsKeyCollisionException() {
        BibtexString string = new BibtexString("DSP", "Digital Signal Processing");
        string.setId("duplicateid");
        database.addString(string);
        final BibtexString finalString = new BibtexString("VLSI", "Very Large Scale Integration");
        finalString.setId("duplicateid");

        assertThrows(KeyCollisionException.class, () -> database.addString(finalString));
    }

    @Test
    void insertEntryPostsAddedEntryEvent() {
        BibEntry expectedEntry = new BibEntry();
        EventListenerTest tel = new EventListenerTest();
        database.registerListener(tel);
        database.insertEntry(expectedEntry);
        assertEquals(List.of(expectedEntry), tel.getAddedEntries());
        assertEquals(expectedEntry, tel.getFirstInsertedEntry());
    }

    @Test
    void insertMultipleEntriesPostsAddedEntryEvent() {
        BibEntry firstEntry = new BibEntry();
        BibEntry secondEntry = new BibEntry();
        EventListenerTest tel = new EventListenerTest();
        database.registerListener(tel);
        database.insertEntries(firstEntry, secondEntry);
        assertEquals(firstEntry, tel.getFirstInsertedEntry());
        assertEquals(Arrays.asList(firstEntry, secondEntry), tel.getAddedEntries());
    }

    @Test
    void removeEntriesPostsRemovedEntriesEvent() {
        BibEntry entry1 = new BibEntry();
        BibEntry entry2 = new BibEntry();
        List<BibEntry> expectedEntries = Arrays.asList(entry1, entry2);
        EventListenerTest tel = new EventListenerTest();
        database.insertEntries(expectedEntries);
        database.registerListener(tel);
        database.removeEntries(expectedEntries);
        List<BibEntry> actualEntry = tel.getRemovedEntries();
        assertEquals(expectedEntries, actualEntry);
    }

    @Test
    void changingEntryPostsChangeEntryEvent() {
        BibEntry entry = new BibEntry();
        EventListenerTest tel = new EventListenerTest();
        database.insertEntry(entry);
        database.registerListener(tel);

        entry.setField(new UnknownField("test"), "some value");

        assertEquals(entry, tel.getChangedEntry());
    }

    @Test
    void correctKeyCountOne() {
        BibEntry entry = new BibEntry();
        entry.setCitationKey("AAA");
        database.insertEntry(entry);
        assertEquals(1, database.getNumberOfCitationKeyOccurrences("AAA"));
    }

    @Test
    void correctKeyCountTwo() {
        BibEntry entry = new BibEntry();
        entry.setCitationKey("AAA");
        database.insertEntry(entry);
        entry = new BibEntry();
        entry.setCitationKey("AAA");
        database.insertEntry(entry);
        assertEquals(2, database.getNumberOfCitationKeyOccurrences("AAA"));
    }

    @Test
    void correctKeyCountAfterRemoving() {
        BibEntry entry = new BibEntry();
        entry.setCitationKey("AAA");
        database.insertEntry(entry);
        entry = new BibEntry();
        entry.setCitationKey("AAA");
        database.insertEntry(entry);
        database.removeEntry(entry);
        assertEquals(1, database.getNumberOfCitationKeyOccurrences("AAA"));
    }

    @Test
    void circularStringResolving() {
        BibtexString string = new BibtexString("AAA", "#BBB#");
        database.addString(string);
        string = new BibtexString("BBB", "#AAA#");
        database.addString(string);
        assertEquals("AAA", database.resolveForStrings("#AAA#"));
        assertEquals("BBB", database.resolveForStrings("#BBB#"));
    }

    @Test
    void circularStringResolvingLongerCycle() {
        BibtexString string = new BibtexString("AAA", "#BBB#");
        database.addString(string);
        string = new BibtexString("BBB", "#CCC#");
        database.addString(string);
        string = new BibtexString("CCC", "#DDD#");
        database.addString(string);
        string = new BibtexString("DDD", "#AAA#");
        database.addString(string);
        assertEquals("AAA", database.resolveForStrings("#AAA#"));
        assertEquals("BBB", database.resolveForStrings("#BBB#"));
        assertEquals("CCC", database.resolveForStrings("#CCC#"));
        assertEquals("DDD", database.resolveForStrings("#DDD#"));
    }

    @Test
    void resolveForStringsMonth() {
        assertEquals("January", database.resolveForStrings("#jan#"));
    }

    @Test
    void resolveForStringsSurroundingContent() {
        BibtexString string = new BibtexString("AAA", "aaa");
        database.addString(string);
        assertEquals("aaaaaAAA", database.resolveForStrings("aa#AAA#AAA"));
    }

    @Test
    void resolveForStringsPreservesLiteralHashesAndNewlines() {
        database.addString(new BibtexString("example", "50%"));

        assertEquals("Issue #3\n50% and \\#example\\#\n", database.resolveForStrings("Issue #3\n#example# and \\#example\\#\n"));
    }

    @Test
    void resolveForStringsDoesNotReuseUndefinedReferenceDelimiter() {
        assertEquals("#missing#jan#", database.resolveForStrings("#missing#jan#"));
    }

    @Test
    void resolveForStringsFindsMonthAfterUndefinedNumericReference() {
        assertEquals("#3#fooJanuary", database.resolveForStrings("#3#foo#jan#"));
    }

    @Test
    void resolveForStringsPreservesLiteralHashesAroundDigitLeadingNames() {
        database.addString(new BibtexString("2024edition", "Invalid name"));

        assertEquals("Issue #2024edition#", database.resolveForStrings("Issue #2024edition#"));
    }

    @Test
    void resolveForStringsOddHashMarkAtTheEnd() {
        BibtexString string = new BibtexString("AAA", "aaa");
        database.addString(string);
        assertEquals("AAAaaaAAA#", database.resolveForStrings("AAA#AAA#AAA#"));
    }

    @Test
    void getUsedStrings() {
        BibEntry entry = new BibEntry()
                .withField(StandardField.AUTHOR, "#AAA#");
        BibtexString tripleA = new BibtexString("AAA", "Some other #BBB#");
        BibtexString tripleB = new BibtexString("BBB", "Some more text");
        BibtexString tripleC = new BibtexString("CCC", "Even more text");
        Set<BibtexString> stringSet = new HashSet<>();
        stringSet.add(tripleA);
        stringSet.add(tripleB);

        database.addString(tripleA);
        database.addString(tripleB);
        database.addString(tripleC);
        database.insertEntry(entry);

        Set<BibtexString> usedStrings = new HashSet<>(database.getUsedStrings(List.of(entry)));
        assertEquals(stringSet, usedStrings);
    }

    @Test
    void getUsedStringsSingleString() {
        BibEntry entry = new BibEntry()
                .withField(StandardField.AUTHOR, "#AAA#");
        BibtexString tripleA = new BibtexString("AAA", "Some other text");
        BibtexString tripleB = new BibtexString("BBB", "Some more text");
        List<BibtexString> strings = new ArrayList<>(1);
        strings.add(tripleA);

        database.addString(tripleA);
        database.addString(tripleB);
        database.insertEntry(entry);

        List<BibtexString> usedStrings = database.getUsedStrings(List.of(entry));
        assertEquals(strings, usedStrings);
    }

    @Test
    void getUsedStringsNoString() {
        BibEntry entry = new BibEntry()
                .withField(StandardField.AUTHOR, "Oscar Gustafsson");
        BibtexString string = new BibtexString("AAA", "Some other text");
        database.addString(string);
        database.insertEntry(entry);
        Collection<BibtexString> usedStrings = database.getUsedStrings(List.of(entry));
        assertEquals(List.of(), usedStrings);
    }

    @Test
    void getEntriesSortedWithTwoEntries() {
        BibEntry entryB = new BibEntry(StandardEntryType.Article);
        entryB.setId("2");
        BibEntry entryA = new BibEntry(StandardEntryType.Article);
        entryB.setId("1");
        database.insertEntries(entryB, entryA);
        assertEquals(Arrays.asList(entryA, entryB), database.getEntriesSorted(Comparator.comparing(BibEntry::getId)));
    }

    @Test
    void preambleIsEmptyIfNotSet() {
        assertEquals(Optional.empty(), database.getPreamble());
    }

    @Test
    void setPreambleWorks() {
        database.setPreamble("Oh yeah!");
        assertEquals(Optional.of("Oh yeah!"), database.getPreamble());
    }

    @Test
    void getIndex() {
        BibEntry entryA = new BibEntry(StandardEntryType.Article);
        BibEntry entryB = new BibEntry(StandardEntryType.Article);
        BibEntry entryC = new BibEntry(StandardEntryType.Article);

        database.insertEntries(entryA, entryB, entryC);
        assertEquals(0, database.indexOf(entryA));
        assertEquals(1, database.indexOf(entryB));
        assertEquals(2, database.indexOf(entryC));
        assertEquals(-1, database.indexOf(new BibEntry()));

        database.removeEntry(entryB);
        assertEquals(-1, database.indexOf(entryB));
        assertEquals(0, database.indexOf(entryA));
        assertEquals(1, database.indexOf(entryC));

        database.removeEntry(entryA);
        assertEquals(-1, database.indexOf(entryA));
        assertEquals(0, database.indexOf(entryC));

        BibEntry entryD = new BibEntry(StandardEntryType.Article);
        database.insertEntry(entryD);

        assertEquals(0, database.indexOf(entryC));
        assertEquals(1, database.indexOf(entryD));
        assertEquals(-1, database.indexOf(entryA));
    }

    // [utest->req~import.entries.sorted-by-id~1]
    @Test
    void entriesInsertedOutOfCreationOrderAreFoundByIndexOf() {
        BibEntry entryA = new BibEntry(StandardEntryType.Article);
        BibEntry entryB = new BibEntry(StandardEntryType.Article);
        BibEntry entryC = new BibEntry(StandardEntryType.Article);
        BibEntry entryD = new BibEntry(StandardEntryType.Article);

        database.insertEntries(entryB, entryD);
        database.insertEntries(entryC, entryA);

        assertEquals(List.of(entryA, entryB, entryC, entryD), database.getEntries());
        assertEquals(0, database.indexOf(entryA));
        assertEquals(1, database.indexOf(entryB));
        assertEquals(2, database.indexOf(entryC));
        assertEquals(3, database.indexOf(entryD));
    }

    // [utest->req~import.entries.sorted-by-id~1]
    @Test
    void smallOutOfOrderBatchDoesNotReplaceEntriesList() {
        BibEntry firstEntry = new BibEntry(StandardEntryType.Article);
        BibEntry secondEntry = new BibEntry(StandardEntryType.Article);
        database.insertEntry(secondEntry);

        List<Boolean> replacementChanges = new ArrayList<>();
        database.getEntries().addListener((ListChangeListener<BibEntry>) change -> {
            while (change.next()) {
                replacementChanges.add(change.wasReplaced());
            }
        });

        database.insertEntry(firstEntry);

        assertEquals(List.of(false), replacementChanges);
        assertEquals(List.of(firstEntry, secondEntry), database.getEntries());
    }

    // [utest->req~import.entries.sorted-by-id~1]
    @Test
    void largeBatchInsertedInReverseOrderIsSortedById() {
        List<BibEntry> created = new ArrayList<>();
        for (int i = 0; i < 2000; i++) {
            created.add(new BibEntry(StandardEntryType.Article));
        }
        database.insertEntries(created.subList(1000, 2000));
        database.insertEntries(created.subList(0, 1000).reversed());

        assertEquals(created, database.getEntries());
        assertEquals(1500, database.indexOf(created.get(1500)));
        assertEquals(7, database.indexOf(created.get(7)));
    }

    @Test
    void crossrefChangeUpdatesCitationIndex() {
        BibDatabase database = new BibDatabase();
        BibEntry parent = new BibEntry(StandardEntryType.Proceedings)
                .withCitationKey("TestParent");
        BibEntry child = new BibEntry(StandardEntryType.InProceedings);

        database.insertEntry(parent);
        database.insertEntry(child);

        // setting the crossref field after insertion triggers the FieldChangedEvent
        child.setField(StandardField.CROSSREF, "TestParent");

        // verify the child was actually added to the citationIndex
        List<BibEntry> indexedChildren = database.getEntriesForCitationKey("TestParent");
        assertTrue(indexedChildren.contains(child), "The citationIndex should contain the child entry under the parent's key");
    }

    @Test
    void childCrossrefFollowsParentDoubleRename() {
        BibDatabase database = new BibDatabase();
        BibEntry parent = new BibEntry(StandardEntryType.Article).withCitationKey("ParentA");
        BibEntry child = new BibEntry(StandardEntryType.Article);

        // insert entry
        database.insertEntry(parent);
        database.insertEntry(child);

        // setting crossref in child
        child.setField(StandardField.CROSSREF, "ParentA");

        // ensure it is in the first parent set
        assertTrue(database.getEntriesForCitationKey("ParentA").contains(child), "Child should be indexed under ParentA");

        // first rename of parent
        parent.setCitationKey("ParentB");
        assertTrue(database.getEntriesForCitationKey("ParentB").contains(child), "Child should have moved to the ParentB index set");

        // second rename of parent
        parent.setCitationKey("ParentC");
        assertTrue(database.getEntriesForCitationKey("ParentC").contains(child), "Child should have moved to the ParentC index set");
    }

    @Test
    void childIsIndexedUnderEachKeyInCommaSeparatedField() {
        BibDatabase database = new BibDatabase();
        BibEntry child = new BibEntry(StandardEntryType.Article);
        database.insertEntry(child);

        // set multiple links in related field
        child.setField(StandardField.RELATED, " ParentA ,   ParentB ");

        // verify all keys have child
        assertTrue(database.getEntriesForCitationKey("ParentA").contains(child), "Child should be indexed under ParentA");
        assertTrue(database.getEntriesForCitationKey("ParentB").contains(child), "Child should be indexed under ParentB");
    }

    @Test
    void renamingXdataSourcePreservesWhitespaceAndUpdatesEveryMatchingKey() {
        BibEntry source = new BibEntry().withCitationKey("old").withField(StandardField.YEAR, "2024");
        BibEntry child = new BibEntry().withField(StandardField.XDATA, "other, old , old");
        BibDatabase database = new BibDatabase(List.of(source, child));

        source.setCitationKey("renamed");

        assertEquals(Optional.of("other, renamed , renamed"), child.getField(StandardField.XDATA));
        assertEquals(List.of(child), database.getEntriesForCitationKey("renamed"));
        assertEquals(Optional.of("2024"), child.getResolvedFieldOrAlias(StandardField.YEAR, database));

        source.setCitationKey("renamedAgain");

        assertEquals(Optional.of("other, renamedAgain , renamedAgain"), child.getField(StandardField.XDATA));
    }

    @Test
    void changingOneKeyInCommaSeparatedFieldUpdatesIndex() {
        BibDatabase database = new BibDatabase();
        BibEntry child = new BibEntry(StandardEntryType.Article);
        database.insertEntry(child);

        // set multiple links in related field
        child.setField(StandardField.RELATED, "ParentA, ParentB");

        // change a key in multiple key entries field
        child.setField(StandardField.RELATED, "ParentC, ParentB");

        // verify if the change is done in  the child related multiple entry field
        assertTrue(database.getEntriesForCitationKey("ParentC").contains(child), "Child should be in the new ParentC set");
        assertTrue(database.getEntriesForCitationKey("ParentB").contains(child), "Child should still be in the ParentB set");
        assertFalse(database.getEntriesForCitationKey("ParentA").contains(child), "Child should be removed from the old ParentA set");
    }

    // [utest->req~ux.entry-links.follow-linked-entry~1]
    @Test
    void renamingParentUpdatesLinksOfIdenticalChildren() {
        BibEntry parent = createParent();
        BibEntry child = createChild();
        BibEntry identicalChild = createChild();
        database.insertEntries(parent, child, identicalChild);

        parent.setCitationKey("Renamed");

        assertEquals(Optional.of("Renamed"), child.getField(StandardField.CROSSREF));
        assertEquals(Optional.of("Renamed"), identicalChild.getField(StandardField.CROSSREF));
    }

    // [utest->req~ux.entry-links.follow-linked-entry~1]
    @Test
    void deletingParentClearsLinksOfIdenticalChildren() {
        BibEntry parent = createParent();
        BibEntry child = createChild();
        BibEntry identicalChild = createChild();
        database.insertEntries(parent, child, identicalChild);

        database.removeEntry(parent);

        assertEquals(Optional.empty(), child.getField(StandardField.CROSSREF));
        assertEquals(Optional.empty(), identicalChild.getField(StandardField.CROSSREF));
    }

    // [utest->req~ux.entry-links.follow-linked-entry~1]
    @Test
    void renamingParentUpdatesLinkOfChildWhoseIdenticalCopyWasDeleted() {
        BibEntry parent = createParent();
        BibEntry child = createChild();
        BibEntry identicalChild = createChild();
        database.insertEntries(parent, child, identicalChild);

        database.removeEntry(identicalChild);
        parent.setCitationKey("Renamed");

        assertEquals(Optional.of("Renamed"), child.getField(StandardField.CROSSREF));
        assertEquals(Optional.of("Parent"), identicalChild.getField(StandardField.CROSSREF));
    }

    @Test
    void deletedChildIsNotIndexedAfterItsContentChanged() {
        BibEntry child = createChild();
        database.insertEntry(child);

        child.setField(StandardField.TITLE, "Changed title");
        database.removeEntry(child);

        assertEquals(List.of(), database.getEntriesForCitationKey("Parent"));
    }

    private static BibEntry createParent() {
        return new BibEntry(StandardEntryType.Proceedings)
                .withCitationKey("Parent")
                .withField(StandardField.TITLE, "Proceedings title");
    }

    private static BibEntry createChild() {
        return new BibEntry(StandardEntryType.InProceedings)
                .withCitationKey("Child")
                .withField(StandardField.CROSSREF, "Parent");
    }
}
