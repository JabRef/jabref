package org.jabref.gui.collab;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.jabref.gui.collab.entryadd.EntryAdd;
import org.jabref.gui.collab.entrychange.EntryChange;
import org.jabref.gui.collab.entrydelete.EntryDelete;
import org.jabref.gui.collab.groupchange.GroupChange;
import org.jabref.gui.collab.metedatachange.MetadataChange;
import org.jabref.gui.collab.stringadd.BibTexStringAdd;
import org.jabref.logic.citationkeypattern.GlobalCitationKeyPatterns;
import org.jabref.logic.groups.GroupsFactory;
import org.jabref.logic.sync.LibraryBaseline;
import org.jabref.logic.undo.JabRefUndoManager;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibtexString;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.types.StandardEntryType;
import org.jabref.model.groups.ExplicitGroup;
import org.jabref.model.groups.GroupHierarchyType;
import org.jabref.model.groups.GroupTreeNode;
import org.jabref.model.undo.CompoundEdit;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

@NullMarked
class ChangeTriageTest {

    private static final GlobalCitationKeyPatterns PATTERNS = GlobalCitationKeyPatterns.fromPattern("[auth][year]");

    private BibEntry local;
    private BibEntry other;
    private BibDatabaseContext localContext;
    private BibEntry disk;
    private BibEntry otherOnDisk;
    private BibDatabaseContext diskContext;
    private LibraryBaseline baseline;

    @BeforeEach
    void setUp() {
        local = new BibEntry(StandardEntryType.Article).withCitationKey("Key")
                                                       .withField(StandardField.TITLE, "Title")
                                                       .withField(StandardField.YEAR, "2020");
        // A second, mostly untouched entry keeps the file from becoming empty, which the two-way diff cannot handle
        other = new BibEntry(StandardEntryType.Book).withCitationKey("Other").withField(StandardField.TITLE, "Other");
        localContext = new BibDatabaseContext(new BibDatabase(List.of(local, other)));
        baseline = LibraryBaseline.of(localContext, PATTERNS);
        // the file as it would be parsed: same content, different entry objects
        disk = new BibEntry(local);
        otherOnDisk = new BibEntry(other);
        diskContext = new BibDatabaseContext(new BibDatabase(List.of(disk, otherOnDisk)));
    }

    private ChangeTriage.Triage triage() {
        return ChangeTriage.triage(baseline, DatabaseChangeList.compareAndGetChanges(localContext, diskContext, new org.jabref.model.entry.BibEntryTypesManager(), null), localContext, null);
    }

    @Test
    void changeOnDiskOnlyIsAccepted() {
        disk.setField(StandardField.TITLE, "Disk title");

        ChangeTriage.Triage triage = triage();

        assertEquals(1, triage.diskOnly().size());
        assertTrue(triage.diskOnly().getFirst().isAccepted());
        assertEquals(List.of(), triage.bothSides());
        assertEquals(List.of(), triage.memoryOnly());
    }

    @Test
    void unsavedChangeInMemoryIsNotAnExternalChange() {
        local.setField(StandardField.TITLE, "Memory title");

        ChangeTriage.Triage triage = triage();

        assertEquals(1, triage.memoryOnly().size());
        assertEquals(List.of(), triage.diskOnly());
        assertEquals(List.of(), triage.bothSides());
    }

    // [utest->req~ux.external-library-changes.automatic-merge~1]
    @Test
    void independentlyAddedEntryWithDifferentTypeStillNeedsReviewAfterPartialMerge() {
        BibEntry inMemory = new BibEntry(StandardEntryType.Article).withCitationKey("New");
        BibEntry onDisk = new BibEntry(StandardEntryType.Book).withCitationKey("New").withField(StandardField.YEAR, "2025");
        localContext.getDatabase().insertEntry(inMemory);
        diskContext.getDatabase().insertEntry(onDisk);

        synchronize(triage());

        assertEquals(StandardEntryType.Article, inMemory.getType());
        assertEquals(Optional.of("2025"), inMemory.getField(StandardField.YEAR));
        ChangeTriage.Triage next = triage();
        assertEquals(List.of(), next.diskOnly());
        assertInstanceOf(EntryChange.class, next.bothSides().getFirst());
    }

    @Test
    void acceptedDiskEditKeepsItsParsedSerialization() {
        String serialization = "@article{Key, year = 2020, title = {Disk title}}";
        disk.setField(StandardField.TITLE, "Disk title");
        disk.setParsedSerialization(serialization);
        JabRefUndoManager undoManager = new JabRefUndoManager();
        undoManager.addEdit("External changes", edit -> triage().diskOnly().getFirst().applyChange(edit));

        assertEquals(serialization, local.getParsedSerialization());
        assertFalse(local.hasChanged());

        undoManager.undo();
        assertEquals(Optional.of("Title"), local.getField(StandardField.TITLE));
        assertTrue(local.hasChanged());
    }

    @Test
    void mixedEntryMergeDoesNotReuseStaleParsedSerialization() {
        local.setField(StandardField.TITLE, "Local title");
        local.setParsedSerialization("@article{Key, year = 2020, title = {Local title}}");
        disk.setCommentsBeforeEntry("% New disk comment");

        synchronize(triage());

        assertEquals(Optional.of("Local title"), local.getField(StandardField.TITLE));
        assertEquals("% New disk comment", local.getUserComments());
        assertTrue(local.hasChanged());
    }

    @Test
    void similarityMatchDoesNotBecomeUniqueAfterAnotherAdditionClaimsAnOrigin() {
        BibEntry second = new BibEntry(local).withCitationKey("Second").withField(StandardField.YEAR, "2021");
        localContext.getDatabase().insertEntry(second);
        baseline = LibraryBaseline.of(localContext, PATTERNS);
        BibEntry firstRename = new BibEntry(local).withCitationKey("FirstRename").withField(StandardField.TITLE, "New title");
        BibEntry ambiguousRename = new BibEntry(local).withCitationKey("AmbiguousRename").withField(StandardField.YEAR, "2022");
        List<DatabaseChange> changes = List.of(
                new EntryDelete(local, localContext, null),
                new EntryDelete(second, localContext, null),
                new EntryAdd(firstRename, localContext, null),
                new EntryAdd(ambiguousRename, localContext, null));

        ChangeTriage.Triage result = ChangeTriage.triage(baseline, changes, localContext, null);

        assertEquals(1, result.bothSides().size());
        EntryChange matched = assertInstanceOf(EntryChange.class, result.bothSides().getFirst());
        assertEquals(firstRename, matched.getNewEntry());
        assertEquals(List.of(changes.get(1), changes.getLast()), result.diskOnly());
    }

    @Test
    void ambiguousDiskRenameOfLocallyDeletedEntriesStaysInReview() {
        BibEntry second = new BibEntry(local).withCitationKey("Second").withField(StandardField.YEAR, "2021");
        localContext.getDatabase().insertEntry(second);
        baseline = LibraryBaseline.of(localContext, PATTERNS);
        localContext.getDatabase().removeEntries(List.of(local, second));
        disk.withCitationKey("Renamed").withField(StandardField.YEAR, "2022");

        synchronize(triage());

        ChangeTriage.Triage next = triage();
        assertEquals(List.of(), next.diskOnly());
        assertInstanceOf(EntryAdd.class, next.bothSides().getFirst());
    }

    @Test
    void acceptedDiskRenameOfLocallyDeletedEntryRetiresItsOldKey() {
        localContext.getDatabase().removeEntry(local);
        disk.withCitationKey("Renamed").withField(StandardField.TITLE, "Renamed title");
        ChangeTriage.Triage first = triage();
        EntryAdd addition = assertInstanceOf(EntryAdd.class, first.bothSides().getFirst());
        addition.accept();
        addition.applyChange(new CompoundEdit("test"));
        ChangeTriage.advance(baseline, first.bothSides(), first.bothSides(), first.deletedOrigins());

        diskContext.getDatabase().insertEntry(new BibEntry(local));

        assertInstanceOf(EntryAdd.class, triage().diskOnly().getFirst());
    }

    @Test
    void differentFieldsChangedOnBothSidesAreMerged() {
        local.setField(StandardField.TITLE, "Memory title");
        disk.setField(StandardField.YEAR, "2021");
        disk.setField(StandardField.AUTHOR, "Disk author");

        ChangeTriage.Triage triage = triage();

        assertEquals(List.of(), triage.bothSides());
        EntryChange merged = assertInstanceOf(EntryChange.class, triage.diskOnly().getFirst());
        assertTrue(merged.isAccepted());
        assertEquals(new BibEntry(StandardEntryType.Article).withCitationKey("Key")
                                                            .withField(StandardField.TITLE, "Memory title")
                                                            .withField(StandardField.YEAR, "2021")
                                                            .withField(StandardField.AUTHOR, "Disk author"),
                merged.getNewEntry());
    }

    @Test
    void sameFieldChangedDifferentlyNeedsReview() {
        local.setField(StandardField.TITLE, "Memory title");
        disk.setField(StandardField.TITLE, "Disk title");

        ChangeTriage.Triage triage = triage();

        assertEquals(1, triage.bothSides().size());
        assertEquals(List.of(), triage.diskOnly());
    }

    @Test
    void citationKeyChangedInMemoryStillMergesDiskChange() {
        local.setCitationKey("NewKey");
        disk.setField(StandardField.TITLE, "Disk title");

        ChangeTriage.Triage triage = triage();

        EntryChange merged = assertInstanceOf(EntryChange.class, triage.diskOnly().getFirst());
        assertEquals("NewKey", merged.getNewEntry().getCitationKey().orElseThrow());
        assertEquals("Disk title", merged.getNewEntry().getField(StandardField.TITLE).orElseThrow());
    }

    @Test
    void citationKeyChangedOnDiskIsMergedIntoTheSameEntry() {
        disk.setCitationKey("Renamed");
        disk.setField(StandardField.YEAR, "2021");

        ChangeTriage.Triage triage = triage();

        EntryChange merged = assertInstanceOf(EntryChange.class, triage.diskOnly().getFirst());
        assertEquals(local, merged.getOldEntry());
        assertEquals("Renamed", merged.getNewEntry().getCitationKey().orElseThrow());
        assertEquals(1, triage.diskOnly().size());
    }

    @Test
    void encodingChangedOnDiskIsAccepted() {
        localContext.getMetaData().setEncoding(StandardCharsets.UTF_8);
        baseline = LibraryBaseline.of(localContext, PATTERNS);
        diskContext.getMetaData().setEncoding(StandardCharsets.ISO_8859_1);

        ChangeTriage.Triage triage = triage();

        assertInstanceOf(MetadataChange.class, triage.diskOnly().getFirst());
        assertEquals(List.of(), triage.memoryOnly());
    }

    @Test
    void duplicateCitationKeysAreMatchedByContent() {
        BibEntry duplicate = new BibEntry(StandardEntryType.Article).withCitationKey("Key").withField(StandardField.TITLE, "Duplicate");
        localContext.getDatabase().insertEntry(duplicate);
        diskContext.getDatabase().insertEntry(new BibEntry(duplicate));
        baseline = LibraryBaseline.of(localContext, PATTERNS);
        localContext.getDatabase().removeEntry(local);

        ChangeTriage.Triage triage = triage();

        // The entry deleted in memory is still unchanged on disk, so nothing is reported; the duplicate must not be mistaken for it
        assertInstanceOf(EntryAdd.class, triage.memoryOnly().getFirst());
        assertEquals(List.of(), triage.bothSides());
    }

    @Test
    void commentChangedOnDiskIsAcceptedAndApplied() {
        disk.setCommentsBeforeEntry("% from disk");

        ChangeTriage.Triage triage = triage();

        EntryChange change = assertInstanceOf(EntryChange.class, triage.diskOnly().getFirst());
        local.setChanged(false);
        change.applyChange(new CompoundEdit("test"));
        assertEquals("% from disk", local.getUserComments());
        // otherwise a save would write the parsed serialization with the old comment
        assertTrue(local.hasChanged());
    }

    @Test
    void pairEstablishedBySimilarityOnlyGoesToReview() {
        // memory edits the entry, disk replaces it by a similar one under another key
        local.setField(StandardField.YEAR, "2021");
        diskContext.getDatabase().removeEntry(disk);
        diskContext.getDatabase().insertEntry(new BibEntry(StandardEntryType.Article).withCitationKey("Renamed").withField(StandardField.TITLE, "Alpha title").withField(StandardField.YEAR, "2020"));

        ChangeTriage.Triage triage = triage();

        assertInstanceOf(EntryChange.class, triage.bothSides().getFirst());
        assertEquals(List.of(), triage.diskOnly());
    }

    @Test
    void metadataChangeKeepsTheLocalSynchronizationSetting() {
        localContext.getMetaData().setSynchronizeWithFile(true);
        baseline = LibraryBaseline.of(localContext, PATTERNS);
        diskContext.getMetaData().setSynchronizeWithFile(false);
        diskContext.getMetaData().setEncoding(StandardCharsets.ISO_8859_1);

        ChangeTriage.Triage triage = triage();
        MetadataChange change = assertInstanceOf(MetadataChange.class, triage.diskOnly().getFirst());
        change.applyChange(new CompoundEdit("test"));

        assertEquals(Optional.of(true), localContext.getMetaData().getSynchronizeWithFile());
        assertEquals(Optional.of(StandardCharsets.ISO_8859_1), localContext.getMetaData().getEncoding());
    }

    @Test
    void entryAddedOnDiskIsAccepted() {
        diskContext.getDatabase().insertEntry(new BibEntry().withCitationKey("New").withField(StandardField.TITLE, "New on disk"));

        ChangeTriage.Triage triage = triage();

        assertInstanceOf(EntryAdd.class, triage.diskOnly().getFirst());
        assertEquals(List.of(), triage.bothSides());
    }

    @Test
    void entryDeletedInMemoryStaysDeletedWhenUnchangedOnDisk() {
        localContext.getDatabase().removeEntry(local);

        ChangeTriage.Triage triage = triage();

        assertInstanceOf(EntryAdd.class, triage.memoryOnly().getFirst());
        assertEquals(List.of(), triage.diskOnly());
    }

    @Test
    void entryDeletedInMemoryButChangedOnDiskNeedsReview() {
        localContext.getDatabase().removeEntry(local);
        disk.setField(StandardField.TITLE, "Disk title");

        ChangeTriage.Triage triage = triage();

        assertInstanceOf(EntryAdd.class, triage.bothSides().getFirst());
    }

    @Test
    void entryDeletedOnDiskIsAcceptedWhenUnchangedInMemory() {
        diskContext.getDatabase().removeEntry(disk);

        ChangeTriage.Triage triage = triage();

        assertInstanceOf(EntryDelete.class, triage.diskOnly().getFirst());
    }

    @Test
    void entryDeletedOnDiskButChangedInMemoryNeedsReview() {
        diskContext.getDatabase().removeEntry(disk);
        local.setField(StandardField.TITLE, "Memory title");

        ChangeTriage.Triage triage = triage();

        assertInstanceOf(EntryDelete.class, triage.bothSides().getFirst());
    }

    @Test
    void entryAddedInMemoryIsNotAnExternalChange() {
        localContext.getDatabase().insertEntry(new BibEntry().withCitationKey("New").withField(StandardField.TITLE, "New in memory"));

        ChangeTriage.Triage triage = triage();

        assertInstanceOf(EntryDelete.class, triage.memoryOnly().getFirst());
        assertEquals(List.of(), triage.diskOnly());
    }

    @Test
    void stringAddedOnDiskIsAccepted() {
        diskContext.getDatabase().addString(new BibtexString("jan", "January"));

        ChangeTriage.Triage triage = triage();

        assertInstanceOf(BibTexStringAdd.class, triage.diskOnly().getFirst());
    }

    @Test
    void keepUnresolvedPreservesBaselineOfUnsavedMemoryChange() {
        local.setField(StandardField.TITLE, "Memory title");
        ChangeTriage.Triage first = triage();
        LibraryBaseline updated = LibraryBaseline.of(localContext, PATTERNS);
        ChangeTriage.keepUnresolved(updated, baseline, first.memoryOnly(), first.deletedOrigins());
        baseline = updated;

        // The file now changes the same field: this must be reported as a conflict, not taken over silently
        disk.setField(StandardField.TITLE, "Disk title");
        ChangeTriage.Triage second = triage();

        assertEquals(1, second.bothSides().size());
        assertEquals(List.of(), second.diskOnly());
    }

    @Test
    void mergedEntryHasTheDiskVersionAsAncestor() {
        local.setField(StandardField.TITLE, "Memory title");
        disk.setField(StandardField.YEAR, "2021");
        ChangeTriage.Triage first = triage();
        assertInstanceOf(EntryChange.class, first.diskOnly().getFirst()).applyChange(new CompoundEdit("test"));
        LibraryBaseline updated = LibraryBaseline.of(localContext, PATTERNS);
        first.ancestors().forEach((change, ancestor) -> updated.recordEntry(change.getEntryAfterApplying().getId(), ancestor));
        baseline = updated;

        // The file changes elsewhere while the merged entry stays as it is on disk: the title kept from memory is
        // still an unsaved edit, not a disk change to take over
        otherOnDisk.setField(StandardField.TITLE, "Other on disk");
        ChangeTriage.Triage second = triage();

        assertEquals(1, second.diskOnly().size());
        assertEquals(1, second.memoryOnly().size());
        assertEquals(List.of(), second.bothSides());
    }

    @Test
    void reviewKeepsTheAncestorOfAnUnsavedMemoryChange() {
        // "Other" is changed differently on both sides and reviewed; the unsaved edit of "Key" is not part of the review
        local.setField(StandardField.TITLE, "Memory title");
        other.setField(StandardField.TITLE, "Other in memory");
        otherOnDisk.setField(StandardField.TITLE, "Other on disk");
        ChangeTriage.Triage first = triage();
        assertEquals(1, first.bothSides().size());
        first.bothSides().getFirst().accept();
        first.bothSides().getFirst().applyChange(new CompoundEdit("test"));
        LibraryBaseline updated = baseline.copy();
        ChangeTriage.advance(updated, first.bothSides(), first.bothSides(), first.deletedOrigins());
        baseline = updated;

        // The file now changes the field edited in memory: a conflict, not a change to take over silently
        disk.setField(StandardField.TITLE, "Disk title");
        ChangeTriage.Triage second = triage();

        assertEquals(1, second.bothSides().size());
        assertEquals(List.of(), second.diskOnly());
    }

    @Test
    void metadataAcceptedAndGroupsDeclinedAreNotReportedAgain() {
        localContext.getMetaData().setEncoding(StandardCharsets.ISO_8859_1);
        localContext.getMetaData().setGroups(groupTree("Memory group"));
        diskContext.getMetaData().setEncoding(StandardCharsets.UTF_16);
        diskContext.getMetaData().setGroups(groupTree("Disk group"));
        ChangeTriage.Triage first = triage();
        MetadataChange metadataChange = assertInstanceOf(MetadataChange.class, first.bothSides().getFirst());
        assertInstanceOf(GroupChange.class, first.bothSides().get(1));
        metadataChange.accept();
        metadataChange.applyChange(new CompoundEdit("test"));
        // Applying installed the disk metadata object with the groups in memory; the file itself still has its own
        diskContext.getMetaData().setGroups(groupTree("Disk group"));
        LibraryBaseline updated = baseline.copy();
        ChangeTriage.advance(updated, first.bothSides(), first.bothSides(), first.deletedOrigins());
        baseline = updated;

        ChangeTriage.Triage second = triage();

        assertEquals(List.of(), second.bothSides());
        assertEquals(List.of(), second.diskOnly());
        assertEquals(2, second.memoryOnly().size());
    }

    @Test
    void groupsChangedOnDiskAreAcceptedDespiteAnUnsavedSetting() {
        localContext.getMetaData().setEncoding(StandardCharsets.ISO_8859_1);
        diskContext.getMetaData().setGroups(groupTree("Disk group"));

        ChangeTriage.Triage triage = triage();

        assertInstanceOf(GroupChange.class, triage.diskOnly().getFirst());
        assertInstanceOf(MetadataChange.class, triage.memoryOnly().getFirst());
        assertEquals(List.of(), triage.bothSides());
    }

    @Test
    void groupsChangedOnDiskOnlyLeaveNothingUnresolved() {
        diskContext.getMetaData().setGroups(groupTree("Disk group"));

        ChangeTriage.Triage triage = triage();

        assertEquals(2, triage.diskOnly().size());
        assertEquals(List.of(), triage.memoryOnly());
        assertEquals(List.of(), triage.bothSides());
    }

    @Test
    void settingAcceptedAfterTheGroupsKeepsTheNewGroups() {
        localContext.getMetaData().setEncoding(StandardCharsets.ISO_8859_1);
        diskContext.getMetaData().setEncoding(StandardCharsets.UTF_16);
        diskContext.getMetaData().setGroups(groupTree("Disk group"));
        ChangeTriage.Triage triage = triage();

        triage.diskOnly().getFirst().applyChange(new CompoundEdit("test"));
        triage.bothSides().getFirst().applyChange(new CompoundEdit("test"));

        assertEquals(Optional.of(groupTree("Disk group")), localContext.getMetaData().getGroups());
        assertEquals(Optional.of(StandardCharsets.UTF_16), localContext.getMetaData().getEncoding());
    }

    private static GroupTreeNode groupTree(String subgroupName) {
        GroupTreeNode root = new GroupTreeNode(GroupsFactory.createAllEntriesGroup());
        root.addSubgroup(new ExplicitGroup(subgroupName, GroupHierarchyType.INDEPENDENT, ','));
        return root;
    }

    /// Applies what changed on disk only and advances the baseline, as the monitor does
    private void synchronize(ChangeTriage.Triage triage) {
        triage.diskOnly().forEach(change -> change.applyChange(new CompoundEdit("test")));
        List<DatabaseChange> unresolved = new ArrayList<>(ChangeTriage.changesToReview(triage, localContext, null));
        unresolved.addAll(triage.memoryOnly());
        LibraryBaseline updated = LibraryBaseline.of(localContext, PATTERNS);
        ChangeTriage.keepUnresolved(updated, baseline, unresolved, triage.deletedOrigins());
        triage.ancestors().forEach((change, ancestor) -> updated.recordEntry(change.getEntryAfterApplying().getId(), ancestor));
        baseline = updated;
    }

    @Test
    void fieldChangedOnDiskOnlyIsAppliedDespiteAConflictElsewhere() {
        local.setField(StandardField.TITLE, "Memory title");
        disk.setField(StandardField.TITLE, "Disk title");
        disk.setField(StandardField.PUBLISHER, "Disk publisher");

        ChangeTriage.Triage first = triage();
        synchronize(first);

        assertEquals(Optional.of("Memory title"), local.getField(StandardField.TITLE));
        assertEquals(Optional.of("Disk publisher"), local.getField(StandardField.PUBLISHER));
        // The review compares with the merged entry, so that accepting it is not refused as outdated
        DatabaseChange review = ChangeTriage.changesToReview(first, localContext, null).getFirst();
        review.accept();
        assertTrue(DatabaseChange.applyAcceptedChanges(List.of(review), new JabRefUndoManager()));
        assertEquals(disk, local);
    }

    @Test
    void conflictStaysAConflictAfterTheOtherFieldsWereMerged() {
        local.setField(StandardField.TITLE, "Memory title");
        disk.setField(StandardField.TITLE, "Disk title");
        disk.setField(StandardField.PUBLISHER, "Disk publisher");
        synchronize(triage());

        // The merged field changes on disk once more, while the conflict is still open
        disk.setField(StandardField.PUBLISHER, "Another publisher");
        ChangeTriage.Triage second = triage();
        synchronize(second);

        assertEquals(1, second.bothSides().size());
        assertEquals(Optional.of("Another publisher"), local.getField(StandardField.PUBLISHER));
        assertEquals(Optional.of("Memory title"), local.getField(StandardField.TITLE));
    }

    @Test
    void unsavedFieldSurvivesAKeyChangeOnDiskFollowedByAnotherChange() {
        local.setField(StandardField.NOTE, "Unsaved note");
        disk.setCitationKey("Renamed");
        synchronize(triage());

        disk.setField(StandardField.YEAR, "2021");
        synchronize(triage());

        BibEntry merged = localContext.getDatabase().getEntryByCitationKey("Renamed").orElseThrow();
        assertEquals(Optional.of("Unsaved note"), merged.getField(StandardField.NOTE));
        assertEquals(Optional.of("2021"), merged.getField(StandardField.YEAR));
    }

    @Test
    void unsavedFieldSurvivesAReviewedKeyChangeOnDisk() {
        local.setField(StandardField.TITLE, "Memory title");
        disk.setField(StandardField.TITLE, "Disk title");
        disk.setCitationKey("Renamed");
        ChangeTriage.Triage first = triage();
        synchronize(first);
        List<DatabaseChange> review = ChangeTriage.changesToReview(first, localContext, null);
        // Merged by hand: the entry keeps the title from memory and takes over the key from disk
        EntryChange mergedByHand = new EntryChange(local, new BibEntry(local).withCitationKey("Renamed").withField(StandardField.NOTE, "Added by hand"), localContext);
        mergedByHand.accept();
        mergedByHand.applyChange(new CompoundEdit("test"));
        ChangeTriage.advance(baseline, review, List.of(mergedByHand), Map.of());

        disk.setField(StandardField.YEAR, "2021");
        synchronize(triage());

        assertEquals(new BibEntry(StandardEntryType.Article).withCitationKey("Renamed")
                                                            .withField(StandardField.TITLE, "Memory title")
                                                            .withField(StandardField.NOTE, "Added by hand")
                                                            .withField(StandardField.YEAR, "2021"),
                localContext.getDatabase().getEntryByCitationKey("Renamed").orElseThrow());
    }

    @Test
    void entryDeletedInMemoryAndRenamedWithAChangeOnDiskStaysAConflict() {
        localContext.getDatabase().removeEntry(local);
        disk.setCitationKey("Renamed");
        disk.setField(StandardField.YEAR, "2021");
        ChangeTriage.Triage first = triage();
        assertInstanceOf(EntryAdd.class, first.bothSides().getFirst());
        synchronize(first);

        otherOnDisk.setField(StandardField.TITLE, "Other on disk");
        ChangeTriage.Triage second = triage();

        assertInstanceOf(EntryAdd.class, second.bothSides().getFirst());
        assertInstanceOf(EntryChange.class, second.diskOnly().getFirst());
        assertEquals(1, second.diskOnly().size());
    }

    @Test
    void onlyTheSynchronizationSettingDifferingCountsAsMatchingTheFile() {
        localContext.getMetaData().setSynchronizeWithFile(true);
        assertTrue(ChangeTriage.matchesFile(DatabaseChangeList.compareAndGetChanges(localContext, diskContext, new org.jabref.model.entry.BibEntryTypesManager(), null), PATTERNS));

        disk.setField(StandardField.TITLE, "Disk title");
        assertFalse(ChangeTriage.matchesFile(DatabaseChangeList.compareAndGetChanges(localContext, diskContext, new org.jabref.model.entry.BibEntryTypesManager(), null), PATTERNS));
    }
}
