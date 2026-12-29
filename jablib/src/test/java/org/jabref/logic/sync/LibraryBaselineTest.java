package org.jabref.logic.sync;

import java.util.List;
import java.util.Optional;

import org.jabref.logic.citationkeypattern.GlobalCitationKeyPatterns;
import org.jabref.logic.sync.LibraryBaseline.Side;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibtexString;
import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.field.FieldFactory;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.types.StandardEntryType;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

@NullMarked
class LibraryBaselineTest {

    private static final GlobalCitationKeyPatterns PATTERNS = GlobalCitationKeyPatterns.fromPattern("[auth][year]");

    private BibEntry local;
    private BibEntry remote;
    private LibraryBaseline baseline;

    @BeforeEach
    void setUp() {
        local = new BibEntry(StandardEntryType.Article).withCitationKey("Key").withField(StandardField.TITLE, "Title").withField(StandardField.YEAR, "2020");
        baseline = LibraryBaseline.of(new BibDatabaseContext(new BibDatabase(List.of(local))), PATTERNS);
        // the file as it would be parsed: same content, different entry object
        remote = new BibEntry(local);
    }

    @Test
    void entryChangedOnDiskOnly() {
        remote.setField(StandardField.TITLE, "Disk title");

        assertEquals(Side.DISK, baseline.sideOfEntry(local, remote));
    }

    @Test
    void entryChangedInMemoryOnly() {
        local.setField(StandardField.TITLE, "Memory title");

        assertEquals(Side.MEMORY, baseline.sideOfEntry(local, remote));
    }

    @Test
    void entryChangedOnBothSides() {
        local.setField(StandardField.TITLE, "Memory title");
        remote.setField(StandardField.TITLE, "Disk title");

        assertEquals(Side.BOTH, baseline.sideOfEntry(local, remote));
    }

    @Test
    void differentFieldsChangedOnBothSidesAreMerged() {
        local.setField(StandardField.TITLE, "Memory title");
        remote.setField(StandardField.YEAR, "2021");

        assertEquals(new LibraryBaseline.EntryMerge(
                        new BibEntry(StandardEntryType.Article).withCitationKey("Key").withField(StandardField.TITLE, "Memory title").withField(StandardField.YEAR, "2021"),
                        remote,
                        false),
                baseline.mergeEntry(local, remote));
    }

    // [utest->req~ux.external-library-changes.underscore-fields~1]
    @Test
    void underscoreFieldsChangedOnDiskAreMergedWithAnUnsavedTitleEdit() {
        Field rating = FieldFactory.parseField("_rating");
        Field obsoleteTag = FieldFactory.parseField("_oldtag");
        Field newTag = FieldFactory.parseField("_newtag");
        local.setField(rating, "3");
        local.setField(obsoleteTag, "Old");
        remote = new BibEntry(local);
        baseline = LibraryBaseline.of(new BibDatabaseContext(new BibDatabase(List.of(local))), PATTERNS);

        local.setField(StandardField.TITLE, "Memory title");
        remote.setField(rating, "5");
        remote.clearField(obsoleteTag);
        remote.setField(newTag, "New");

        BibEntry expected = new BibEntry(remote).withField(StandardField.TITLE, "Memory title");
        assertEquals(new LibraryBaseline.EntryMerge(expected, remote, false), baseline.mergeEntry(local, remote));
    }

    @Test
    void sameFieldChangedDifferentlyIsNotMerged() {
        BibEntry original = new BibEntry(local);
        local.setField(StandardField.TITLE, "Memory title");
        remote.setField(StandardField.TITLE, "Disk title");

        assertEquals(new LibraryBaseline.EntryMerge(local, original, true), baseline.mergeEntry(local, remote));
    }

    @Test
    void fieldChangedOnDiskOnlyIsMergedDespiteAConflictElsewhere() {
        local.setField(StandardField.TITLE, "Memory title");
        remote.setField(StandardField.TITLE, "Disk title");
        remote.setField(StandardField.PUBLISHER, "Disk publisher");

        // The conflicting title keeps its ancestor, the merged publisher has the disk version as its ancestor
        assertEquals(new LibraryBaseline.EntryMerge(
                        new BibEntry(StandardEntryType.Article).withCitationKey("Key").withField(StandardField.TITLE, "Memory title").withField(StandardField.YEAR, "2020").withField(StandardField.PUBLISHER, "Disk publisher"),
                        new BibEntry(StandardEntryType.Article).withCitationKey("Key").withField(StandardField.TITLE, "Title").withField(StandardField.YEAR, "2020").withField(StandardField.PUBLISHER, "Disk publisher"),
                        true),
                baseline.mergeEntry(local, remote));
    }

    @Test
    void entryDeletedOnDiskWhenUntouchedInMemory() {
        assertEquals(Side.DISK, baseline.sideOfDeletedEntry(local));
    }

    @Test
    void entryUnknownToBaselineWasAddedInMemory() {
        BibEntry added = new BibEntry(StandardEntryType.Misc).withCitationKey("New");

        assertEquals(Side.MEMORY, baseline.sideOfDeletedEntry(added));
    }

    @Test
    void addedEntryUnknownToBaselineIsNewOnDisk() {
        BibEntry added = new BibEntry(StandardEntryType.Misc).withCitationKey("New");

        assertEquals(List.of(), baseline.lookup().deletedOriginsOf(added, _ -> true));
    }

    @Test
    void addedEntryEqualToBaselineWasDeletedInMemory() {
        assertEquals(List.of(local.getId()), baseline.lookup().deletedOriginsOf(remote, _ -> false));
        assertEquals(Side.MEMORY, baseline.sideOfEntryDeletedInMemory(local.getId(), remote));
    }

    @Test
    void renamedEntryIsFoundByContent() {
        remote.setCitationKey("Renamed");

        assertEquals(Optional.of(local.getId()), baseline.lookup().baseIdOf(remote));
    }

    @Test
    void duplicateKeysPreferIdenticalContent() {
        BibEntry duplicate = new BibEntry(StandardEntryType.Article).withCitationKey("Key").withField(StandardField.TITLE, "Duplicate");
        baseline = LibraryBaseline.of(new BibDatabaseContext(new BibDatabase(List.of(duplicate, local))), PATTERNS);

        assertEquals(Optional.of(local.getId()), baseline.lookup().baseIdOf(remote));
    }

    @Test
    void stringAddedOnDiskOnly() {
        assertEquals(Side.DISK, baseline.sideOfString("jan", null, "January"));
    }

    @Test
    void keptEntryStaysTheAncestorOfTheNextComparison() {
        local.setField(StandardField.TITLE, "Memory title");
        LibraryBaseline updated = LibraryBaseline.of(new BibDatabaseContext(new BibDatabase(List.of(local))), PATTERNS);
        updated.keepEntry(baseline, local.getId());

        // Against the kept ancestor, the memory edit is still visible as such
        assertEquals(Side.MEMORY, updated.sideOfEntry(local, remote));
    }

    @Test
    void commentChangedOnDiskOnly() {
        remote.setCommentsBeforeEntry("% new comment");

        assertEquals(Side.DISK, baseline.sideOfEntry(local, remote));
    }

    @Test
    void commentChangedOnDiskIsMergedWithFieldChangedInMemory() {
        local.setField(StandardField.TITLE, "Memory title");
        remote.setCommentsBeforeEntry("% new comment");

        BibEntry merged = baseline.mergeEntry(local, remote).merged();

        assertEquals("% new comment", merged.getUserComments());
        assertEquals(Optional.of("Memory title"), merged.getField(StandardField.TITLE));
    }

    @Test
    void ambiguousDuplicatesAreNotAssociated() {
        BibEntry duplicate = new BibEntry(local);
        baseline = LibraryBaseline.of(new BibDatabaseContext(new BibDatabase(List.of(duplicate, local))), PATTERNS);
        remote.setField(StandardField.TITLE, "Changed on disk");

        assertEquals(Optional.empty(), baseline.lookup().baseIdOf(remote));
    }

    @Test
    void stringDeletedInMemoryAndRenamedOnDiskIsAConflict() {
        BibDatabase database = new BibDatabase(List.of(local));
        database.addString(new BibtexString("jan", "January"));
        baseline = LibraryBaseline.of(new BibDatabaseContext(database), PATTERNS);

        // memory has no string anymore, disk has the same content under a new name
        assertEquals(Side.BOTH, baseline.sideOfAddedString("january", "January", _ -> false));
        assertEquals(Side.DISK, baseline.sideOfAddedString("feb", "February", _ -> false));
    }

    @Test
    void commentsChangedDifferentlyOnBothSidesAreAConflict() {
        BibEntry original = new BibEntry(local);
        local.setCommentsBeforeEntry("% memory");
        remote.setCommentsBeforeEntry("% disk");

        assertEquals(new LibraryBaseline.EntryMerge(local, original, true), baseline.mergeEntry(local, remote));
    }

    @Test
    void stringRenamedOnDiskToANameTakenInMemoryIsAConflict() {
        BibDatabase database = new BibDatabase(List.of(local));
        database.addString(new BibtexString("jan", "January"));
        baseline = LibraryBaseline.of(new BibDatabaseContext(database), PATTERNS);

        assertEquals(Side.DISK, baseline.sideOfStringRename("jan", "January", "january", _ -> false));
        assertEquals(Side.BOTH, baseline.sideOfStringRename("jan", "January", "january", "january"::equals));
    }

    @Test
    void stringRenamedOnDiskToANameDeletedInMemoryIsAConflict() {
        BibDatabase database = new BibDatabase(List.of(local));
        database.addString(new BibtexString("jan", "January"));
        database.addString(new BibtexString("january", "Januar"));
        baseline = LibraryBaseline.of(new BibDatabaseContext(database), PATTERNS);

        assertEquals(Side.BOTH, baseline.sideOfStringRename("jan", "January", "january", "jan"::equals));
    }

    @Test
    void ambiguousRenameSourceIsNotAConflict() {
        BibDatabase database = new BibDatabase(List.of(local));
        database.addString(new BibtexString("jan", "January"));
        database.addString(new BibtexString("januar", "January"));
        baseline = LibraryBaseline.of(new BibDatabaseContext(database), PATTERNS);

        // both equal-valued strings are gone from memory: nothing says which one the disk string was renamed from
        assertEquals(Side.DISK, baseline.sideOfAddedString("january", "January", _ -> false));
    }

    @Test
    void closestEntryIsFoundWhenKeyAndOneFieldChanged() {
        BibEntry other = new BibEntry(StandardEntryType.Book).withCitationKey("Other").withField(StandardField.TITLE, "Other");
        baseline = LibraryBaseline.of(new BibDatabaseContext(new BibDatabase(List.of(local, other))), PATTERNS);
        remote.setCitationKey("Renamed");
        remote.setField(StandardField.YEAR, "2021");

        assertEquals(Optional.of(local.getId()), baseline.closestOf(List.of(local.getId(), other.getId()), remote));
    }

    @Test
    void changingBothACommentAndAFieldPreventsAUniqueSimilarityMatch() {
        remote.withCitationKey("NewKey").withField(StandardField.TITLE, "New title");
        remote.setCommentsBeforeEntry("% New comment");

        assertEquals(List.of(), baseline.lookup().deletedOriginsOf(remote, _ -> false));
    }

    @Test
    void closestEntryIsNotGuessedWhenTwoFieldsChanged() {
        remote.setCitationKey("Renamed");
        remote.setField(StandardField.YEAR, "2021");
        remote.setField(StandardField.TITLE, "Another title");

        assertEquals(Optional.empty(), baseline.closestOf(List.of(local.getId()), remote));
    }

    @Test
    void closestEntryIsNotGuessedAmongTwoCandidates() {
        BibEntry similar = new BibEntry(local).withCitationKey("Similar").withField(StandardField.YEAR, "2019");
        baseline = LibraryBaseline.of(new BibDatabaseContext(new BibDatabase(List.of(local, similar))), PATTERNS);
        remote.setCitationKey("Renamed");
        remote.setField(StandardField.YEAR, "2021");

        assertEquals(Optional.empty(), baseline.closestOf(List.of(local.getId(), similar.getId()), remote));
    }

    @Test
    void duplicateAddedOnDiskWhileTheOriginalStaysInMemoryIsAnAddition() {
        assertEquals(List.of(), baseline.lookup().deletedOriginsOf(remote, _ -> true));
    }

    @Test
    void entryWithoutAncestorKeepsTheLocalType() {
        BibEntry newLocal = new BibEntry(StandardEntryType.Article).withCitationKey("New").withField(StandardField.TITLE, "New");
        BibEntry newRemote = new BibEntry(StandardEntryType.Misc).withCitationKey("New").withField(StandardField.TITLE, "New").withField(StandardField.YEAR, "2022");

        BibEntry merged = baseline.mergeEntry(newLocal, newRemote).merged();

        assertEquals(StandardEntryType.Article, merged.getType());
        assertEquals(Optional.of("2022"), merged.getField(StandardField.YEAR));
    }

    @Test
    void typeChangedOnDiskOnlyIsTakenOver() {
        local.setField(StandardField.TITLE, "Memory title");
        remote.setType(StandardEntryType.Book);

        assertEquals(StandardEntryType.Book, baseline.mergeEntry(local, remote).merged().getType());
    }

    @Test
    void typeChangedDifferentlyOnBothSidesIsAConflict() {
        BibEntry original = new BibEntry(local);
        local.setType(StandardEntryType.Misc);
        remote.setType(StandardEntryType.Book);

        assertEquals(new LibraryBaseline.EntryMerge(local, original, true), baseline.mergeEntry(local, remote));
    }

    @Test
    void entryDeletedInMemoryAndRenamedWithAChangeOnDiskIsAConflict() {
        remote.setCitationKey("Renamed");
        remote.setField(StandardField.YEAR, "2021");

        assertEquals(List.of(local.getId()), baseline.lookup().deletedOriginsOf(remote, _ -> false));
        assertEquals(Side.BOTH, baseline.sideOfEntryDeletedInMemory(local.getId(), remote));
        assertEquals(List.of(), baseline.lookup().deletedOriginsOf(remote, _ -> true));
    }

    @Test
    void entryRenamedToAnotherEntryKeyIsFoundByContent() {
        BibEntry other = new BibEntry(StandardEntryType.Book).withCitationKey("Other").withField(StandardField.TITLE, "Other");
        baseline = LibraryBaseline.of(new BibDatabaseContext(new BibDatabase(List.of(local, other))), PATTERNS);
        remote.setCitationKey("Other");

        assertEquals(Optional.of(local.getId()), baseline.lookup().baseIdOf(remote));
    }
}
