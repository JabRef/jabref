package org.jabref.gui.collab;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.jabref.gui.collab.entryadd.EntryAdd;
import org.jabref.gui.collab.entrychange.EntryChange;
import org.jabref.gui.collab.entrydelete.EntryDelete;
import org.jabref.gui.collab.groupchange.GroupChange;
import org.jabref.gui.collab.metedatachange.MetadataChange;
import org.jabref.gui.collab.preamblechange.PreambleChange;
import org.jabref.gui.collab.stringadd.BibTexStringAdd;
import org.jabref.gui.collab.stringchange.BibTexStringChange;
import org.jabref.gui.collab.stringdelete.BibTexStringDelete;
import org.jabref.gui.collab.stringrename.BibTexStringRename;
import org.jabref.logic.citationkeypattern.GlobalCitationKeyPatterns;
import org.jabref.logic.sync.LibraryBaseline;
import org.jabref.logic.sync.LibraryBaseline.Side;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.metadata.MetaData;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/// Sorts the external changes of a library, as computed by [DatabaseChangeList#compareAndGetChanges], by the side
/// that changed according to a [LibraryBaseline]. The policy lives in the baseline; this class only maps the GUI's
/// [DatabaseChange] objects onto it.
///
/// Shared SQL libraries never come through here. [org.jabref.logic.shared.DBMSSynchronizer] pulls every newer
/// database version of an entry straight into the library, because the database rather than a file is the source of
/// truth; a local edit that a newer version overtook is refused on write
/// ([org.jabref.logic.shared.event.UpdateRefusedEvent]) and offered for a merge as a whole entry. This triage instead
/// merges a disk change into a locally edited entry field by field and only asks when the same field differs on both
/// sides.
@NullMarked
public final class ChangeTriage {

    /// Outcome of comparing external changes against the baseline.
    ///
    /// @param diskOnly       changes to items untouched in memory; already accepted, to be applied without asking
    /// @param bothSides      changes that require review, including existing items changed in a conflicted copy
    /// @param memoryOnly     not external changes at all: differences caused by unsaved in-memory edits; to be dropped
    /// @param ancestors      the ancestor of every entry changed in `diskOnly` once that change is applied, which for a merged entry is not what memory holds then
    /// @param partialMerges  for changes in `bothSides` of which a part could be merged, the change in `diskOnly` that applies this part
    /// @param deletedOrigins for entries that are only on disk because they were deleted in memory, the possible ids of the deleted entry
    public record Triage(List<DatabaseChange> diskOnly,
                         List<DatabaseChange> bothSides,
                         List<DatabaseChange> memoryOnly,
                         Map<EntryChange, BibEntry> ancestors,
                         Map<EntryChange, EntryChange> partialMerges,
                         Map<EntryAdd, List<String>> deletedOrigins) {
    }

    private ChangeTriage() {
    }

    /// Entries modified on both sides are merged field by field into a new, accepted [EntryChange]. If some fields
    /// conflict, the others are merged nevertheless, and the original change is left for review as well.
    public static Triage triage(LibraryBaseline baseline, List<DatabaseChange> changes, BibDatabaseContext local, @Nullable DatabaseChangeResolverFactory resolverFactory) {
        return triage(baseline, changes, local, resolverFactory, false);
    }

    /// The current library baseline is not the common ancestor of changes made by another sync client.
    /// [impl->adr~sync-conflicted-copy-merge~1]
    static Triage triageCopy(LibraryBaseline baseline, List<DatabaseChange> changes, BibDatabaseContext local, @Nullable DatabaseChangeResolverFactory resolverFactory) {
        return triage(baseline, changes, local, resolverFactory, true);
    }

    private static Triage triage(LibraryBaseline baseline, List<DatabaseChange> changes, BibDatabaseContext local,
                                 @Nullable DatabaseChangeResolverFactory resolverFactory, boolean fromConflictedCopy) {
        Triage triage = new Triage(new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), new HashMap<>(), new HashMap<>(), new HashMap<>());
        // A group change is always accompanied by the metadata change it is part of, which precedes it in the list
        Side groupsSide = Side.BOTH;
        Set<String> deletedCopyItems = fromConflictedCopy ? Set.copyOf(local.getMetaData().getDeletedCopyItems()) : Set.of();
        LibraryBaseline.Lookup lookup = baseline.lookup();
        Set<DatabaseChange> pairedBySimilarity = Collections.newSetFromMap(new IdentityHashMap<>());
        for (DatabaseChange change : pairSplitEntries(baseline, lookup, changes, local, resolverFactory, pairedBySimilarity)) {
            Side side = switch (change) {
                // A pair that only similarity established is not certain enough to merge fields into: the user decides
                case EntryChange entryChange when pairedBySimilarity.contains(entryChange) ->
                        Side.BOTH;
                case EntryChange entryChange -> {
                    Side entrySide = baseline.sideOfEntry(entryChange.getOldEntry(), entryChange.getNewEntry());
                    if (entrySide == Side.DISK) {
                        triage.ancestors().put(entryChange, entryChange.getNewEntry());
                    }
                    if (entrySide != Side.BOTH || fromConflictedCopy) {
                        yield entrySide;
                    }
                    LibraryBaseline.EntryMerge merge = baseline.mergeEntry(entryChange.getOldEntry(), entryChange.getNewEntry());
                    if (merge.conflicting() && merge.merged().equals(entryChange.getOldEntry())) {
                        yield Side.BOTH;
                    }
                    EntryChange mergedChange = merge.merged().equals(entryChange.getNewEntry())
                                               ? entryChange
                                               : new EntryChange(entryChange.getOldEntry(), merge.merged(), local, resolverFactory);
                    if (!merge.conflicting() || baseline.hasEntry(entryChange.getOldEntry().getId())) {
                        triage.ancestors().put(mergedChange, merge.ancestor());
                    }
                    if (merge.conflicting()) {
                        mergedChange.accept();
                        triage.diskOnly().add(mergedChange);
                        triage.partialMerges().put(entryChange, mergedChange);
                        yield Side.BOTH;
                    }
                    change = mergedChange;
                    yield Side.DISK;
                }
                case EntryAdd entryAdd -> {
                    List<String> origins = lookup.deletedOriginsOf(entryAdd.getAddedEntry(), id -> local.getDatabase().getEntryById(id).isPresent());
                    if (origins.isEmpty()) {
                        yield Side.DISK;
                    }
                    triage.deletedOrigins().put(entryAdd, origins);
                    yield origins.size() == 1
                          ? baseline.sideOfEntryDeletedInMemory(origins.getFirst(), entryAdd.getAddedEntry())
                          : Side.BOTH;
                }
                case EntryDelete entryDelete ->
                        baseline.sideOfDeletedEntry(entryDelete.getDeletedEntry());
                case MetadataChange metadataChange -> {
                    MetaData onDisk = metadataChange.getMetaDataDiff().getNewMetaData();
                    keepSynchronizationSetting(local.getMetaData(), onDisk);
                    groupsSide = baseline.sideOfGroups(local.getMetaData(), onDisk);
                    // With nothing but the groups differing, the metadata change only accompanies the group change
                    yield baseline.hasDifferentSettings(local.getMetaData(), onDisk)
                          ? baseline.sideOfSettings(local.getMetaData(), onDisk)
                          : groupsSide;
                }
                case GroupChange _ ->
                        groupsSide;
                case PreambleChange preambleChange ->
                        baseline.sideOfPreamble(local.getDatabase().getPreamble().orElse(null), preambleChange.getPreambleDiff().getNewPreamble());
                case BibTexStringAdd stringAdd ->
                        baseline.sideOfAddedString(stringAdd.getAddedString().getName(), stringAdd.getAddedString().getContent(),
                                name -> local.getDatabase().getStringByName(name).isPresent());
                case BibTexStringDelete stringDelete ->
                        baseline.sideOfString(stringDelete.getDeletedString().getName(), stringDelete.getDeletedString().getContent(), null);
                case BibTexStringChange stringChange ->
                        baseline.sideOfString(stringChange.getOldString().getName(), stringChange.getOldString().getContent(), stringChange.getNewString().getContent());
                case BibTexStringRename stringRename ->
                        baseline.sideOfStringRename(stringRename.getOldString().getName(), stringRename.getOldString().getContent(), stringRename.getNewString().getName(),
                                name -> local.getDatabase().getStringByName(name).isPresent());
            };
            switch (side) {
                case DISK -> {
                    if (fromConflictedCopy && requiresCopyReview(change, deletedCopyItems)) {
                        triage.bothSides().add(change);
                    } else {
                        change.accept();
                        triage.diskOnly().add(change);
                    }
                }
                case BOTH ->
                        triage.bothSides().add(change);
                case MEMORY ->
                        triage.memoryOnly().add(change);
            }
        }
        return triage;
    }

    private static boolean requiresCopyReview(DatabaseChange change, Set<String> deletedCopyItems) {
        return switch (change) {
            case EntryAdd addition ->
                    addition.getAddedEntry().getCitationKey().filter(key -> deletedCopyItems.contains("entry:" + key)).isPresent();
            case BibTexStringAdd addition ->
                    deletedCopyItems.contains("string:" + addition.getAddedString().getName());
            default ->
                    true;
        };
    }

    /// What is left to be reviewed once [Triage#diskOnly] has been applied. A partly merged entry is compared with
    /// the file again, because the library now holds a version of it the original change does not know.
    public static List<DatabaseChange> changesToReview(Triage triage, BibDatabaseContext local, @Nullable DatabaseChangeResolverFactory resolverFactory) {
        List<DatabaseChange> toReview = new ArrayList<>();
        for (DatabaseChange change : triage.bothSides()) {
            if (change instanceof EntryChange entryChange && triage.partialMerges().containsKey(entryChange)) {
                BibEntry merged = triage.partialMerges().get(entryChange).getEntryAfterApplying();
                toReview.add(new EntryChange(merged, entryChange.getNewEntry(), local, resolverFactory));
            } else {
                toReview.add(change);
            }
        }
        return toReview;
    }

    /// Carries over the baseline of every item whose external change was not applied, so that the next scan sees
    /// the same divergence again instead of mistaking the current in-memory version for the common ancestor.
    ///
    /// @param deletedOrigins see [Triage#deletedOrigins]
    public static void keepUnresolved(LibraryBaseline updated, LibraryBaseline previous, List<DatabaseChange> unresolved, Map<EntryAdd, List<String>> deletedOrigins) {
        for (DatabaseChange change : unresolved) {
            switch (change) {
                case EntryChange entryChange ->
                        updated.keepEntry(previous, entryChange.getOldEntry().getId());
                case EntryDelete entryDelete ->
                        updated.keepEntry(previous, entryDelete.getDeletedEntry().getId());
                case EntryAdd entryAdd ->
                        deletedOrigins.getOrDefault(entryAdd, List.of()).forEach(id -> updated.keepEntry(previous, id));
                case MetadataChange _ ->
                        updated.keepSettings(previous);
                case GroupChange _ ->
                        updated.keepGroups(previous);
                case PreambleChange _ ->
                        updated.keepPreamble(previous);
                case BibTexStringAdd stringAdd ->
                        updated.keepString(previous, stringAdd.getAddedString().getName());
                case BibTexStringDelete stringDelete ->
                        updated.keepString(previous, stringDelete.getDeletedString().getName());
                case BibTexStringChange stringChange ->
                        updated.keepString(previous, stringChange.getOldString().getName());
                case BibTexStringRename stringRename -> {
                    updated.keepString(previous, stringRename.getOldString().getName());
                    updated.keepString(previous, stringRename.getNewString().getName());
                }
            }
        }
    }

    /// After a review, every judged item has the disk version as its ancestor, accepted or declined: accepted, memory
    /// holds it too (or, merged by hand, holds more, which is an unsaved edit from then on); declined, memory keeps its
    /// own version, an unsaved edit as well, which is not reported again. Items the review did not cover keep the
    /// ancestor they had.
    ///
    /// Once the user decides on a rename with a single known origin, discard the previous baseline entry.
    /// If that key reappears on disk, it should be treated as a new addition.
    ///
    /// @param scanned        the changes as scanned, whose entry changes hold the disk version; a merge by hand replaces such a change by one holding the result
    /// @param resolved       the changes as judged
    /// @param deletedOrigins the candidate baseline IDs found when triaging disk additions
    public static void advance(LibraryBaseline baseline, List<DatabaseChange> scanned, List<DatabaseChange> resolved, Map<EntryAdd, List<String>> deletedOrigins) {
        Map<String, BibEntry> diskEntries = new HashMap<>();
        for (DatabaseChange change : scanned) {
            if (change instanceof EntryChange entryChange) {
                diskEntries.put(entryChange.getOldEntry().getId(), entryChange.getNewEntry());
            }
        }
        for (DatabaseChange change : resolved) {
            switch (change) {
                case EntryChange entryChange -> {
                    String id = entryChange.getOldEntry().getId();
                    BibEntry diskEntry = diskEntries.getOrDefault(id, entryChange.getNewEntry());
                    if (entryChange.isAccepted()) {
                        // The entry may have been replaced by one with another id
                        baseline.forgetEntry(id);
                        id = entryChange.getEntryAfterApplying().getId();
                    }
                    baseline.recordEntry(id, diskEntry);
                }
                case EntryAdd entryAdd -> {
                    List<String> origins = deletedOrigins.getOrDefault(entryAdd, List.of());
                    if (origins.size() == 1) {
                        baseline.forgetEntry(origins.getFirst());
                    }
                    baseline.recordEntry(entryAdd.getAddedEntry().getId(), entryAdd.getAddedEntry());
                }
                case EntryDelete entryDelete ->
                        baseline.forgetEntry(entryDelete.getDeletedEntry().getId());
                case MetadataChange metadataChange ->
                        baseline.recordMetaData(metadataChange.getMetaDataDiff().getNewMetaData());
                case GroupChange groupChange ->
                        groupChange.getGroupDiff().newGroupRoot().ifPresentOrElse(baseline::recordGroups, baseline::forgetGroups);
                case PreambleChange preambleChange ->
                        baseline.recordPreamble(preambleChange.getPreambleDiff().getNewPreamble());
                case BibTexStringAdd stringAdd ->
                        baseline.recordString(stringAdd.getAddedString().getName(), stringAdd.getAddedString().getContent());
                case BibTexStringDelete stringDelete ->
                        baseline.recordString(stringDelete.getDeletedString().getName(), null);
                case BibTexStringChange stringChange ->
                        baseline.recordString(stringChange.getOldString().getName(), stringChange.getNewString().getContent());
                case BibTexStringRename stringRename -> {
                    baseline.recordString(stringRename.getOldString().getName(), null);
                    baseline.recordString(stringRename.getNewString().getName(), stringRename.getNewString().getContent());
                }
            }
        }
    }

    /// Whether scanned changes show the library and its file to be the same apart from the synchronization setting,
    /// which is never synchronized and turns up as a metadata change without a visible difference.
    public static boolean matchesFile(List<DatabaseChange> changes, GlobalCitationKeyPatterns citationKeyPatterns) {
        return changes.stream().allMatch(change -> change instanceof MetadataChange metadataChange
                && metadataChange.getMetaDataDiff().getDifferences(citationKeyPatterns).isEmpty()
                && metadataChange.getMetaDataDiff().getGroupDifferences().isEmpty());
    }

    /// Applying a metadata change installs the parsed metadata as a whole, so the synchronization setting, which is
    /// never taken from the file, is carried over from memory first.
    static void keepSynchronizationSetting(List<DatabaseChange> changes, MetaData local) {
        for (DatabaseChange change : changes) {
            if (change instanceof MetadataChange metadataChange) {
                keepSynchronizationSetting(local, metadataChange.getMetaDataDiff().getNewMetaData());
            }
        }
    }

    private static void keepSynchronizationSetting(MetaData local, MetaData fromDisk) {
        local.getSynchronizeWithFile().ifPresentOrElse(fromDisk::setSynchronizeWithFile, fromDisk::clearSynchronizeWithFile);
        local.getMergeConflictedCopies().ifPresentOrElse(fromDisk::setMergeConflictedCopies, fromDisk::clearMergeConflictedCopies);
    }

    /// A rename can show up as a deletion and an addition in the two-way diff. Use the baseline to identify pairs.
    /// Consider the full set of deletions for each addition, since consuming a match early can make a later
    /// ambiguous match appear unique. Prefer a match by identity when more than one addition points to a deletion.
    ///
    /// @param pairedBySimilarity receives the pairs that were established by closeness rather than by identity
    private static List<DatabaseChange> pairSplitEntries(LibraryBaseline baseline, LibraryBaseline.Lookup lookup, List<DatabaseChange> changes, BibDatabaseContext local, @Nullable DatabaseChangeResolverFactory resolverFactory, Set<DatabaseChange> pairedBySimilarity) {
        Map<String, EntryDelete> deletesByBaseId = new HashMap<>();
        for (DatabaseChange change : changes) {
            if (change instanceof EntryDelete entryDelete && baseline.hasEntry(entryDelete.getDeletedEntry().getId())) {
                deletesByBaseId.put(entryDelete.getDeletedEntry().getId(), entryDelete);
            }
        }
        if (deletesByBaseId.isEmpty()) {
            return changes;
        }
        Map<String, List<EntryAdd>> additionsByOrigin = new HashMap<>();
        Set<EntryAdd> identified = new HashSet<>();
        for (DatabaseChange change : changes) {
            if (change instanceof EntryAdd entryAdd) {
                Optional<String> byIdentity = lookup.baseIdOf(entryAdd.getAddedEntry());
                byIdentity.ifPresent(_ -> identified.add(entryAdd));
                byIdentity.or(() -> baseline.closestOf(deletesByBaseId.keySet(), entryAdd.getAddedEntry()))
                          .filter(deletesByBaseId::containsKey)
                          .ifPresent(id -> additionsByOrigin.computeIfAbsent(id, _ -> new ArrayList<>()).add(entryAdd));
            }
        }
        Map<EntryAdd, DatabaseChange> replacements = new HashMap<>();
        Set<EntryDelete> pairedDeletes = new HashSet<>();
        additionsByOrigin.forEach((id, additions) -> {
            List<EntryAdd> identityMatches = additions.stream().filter(identified::contains).toList();
            List<EntryAdd> candidates = identityMatches.isEmpty() ? additions : identityMatches;
            if (candidates.size() == 1) {
                EntryAdd addition = candidates.getFirst();
                EntryDelete deletion = deletesByBaseId.get(id);
                EntryChange pair = new EntryChange(deletion.getDeletedEntry(), addition.getAddedEntry(), local, resolverFactory);
                pairedDeletes.add(deletion);
                replacements.put(addition, pair);
                if (identityMatches.isEmpty()) {
                    pairedBySimilarity.add(pair);
                }
            }
        });
        List<DatabaseChange> paired = new ArrayList<>(changes.size());
        for (DatabaseChange change : changes) {
            if (change instanceof EntryDelete entryDelete && pairedDeletes.contains(entryDelete)) {
                continue;
            }
            paired.add(change instanceof EntryAdd entryAdd ? replacements.getOrDefault(entryAdd, entryAdd) : change);
        }
        return paired;
    }
}
