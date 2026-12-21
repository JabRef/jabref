package org.jabref.logic.bibtex.comparator;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import org.jabref.logic.database.DuplicateCheck;
import org.jabref.logic.os.OS;
import org.jabref.logic.util.strings.StringUtil;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.database.BibDatabaseMode;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryTypesManager;
import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.types.EntryType;

import org.jspecify.annotations.NullMarked;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class BibDatabaseDiff {

    private static final Logger LOGGER = LoggerFactory.getLogger(BibDatabaseDiff.class);

    private static final double MATCH_THRESHOLD = 0.8;
    private final Optional<MetaDataDiff> metaDataDiff;
    private final Optional<PreambleDiff> preambleDiff;
    private final List<BibStringDiff> bibStringDiffs;
    private final List<BibEntryDiff> entryDiffs;

    private BibDatabaseDiff(BibDatabaseContext originalDatabase, BibDatabaseContext newDatabase, BibEntryTypesManager entryTypesManager) {
        metaDataDiff = MetaDataDiff.compare(originalDatabase.getMetaData(), newDatabase.getMetaData());
        preambleDiff = PreambleDiff.compare(originalDatabase, newDatabase);
        bibStringDiffs = BibStringDiff.compare(originalDatabase.getDatabase(), newDatabase.getDatabase());
        entryDiffs = getBibEntryDiffs(originalDatabase, newDatabase, new DuplicateCheck(entryTypesManager));
        if (LOGGER.isDebugEnabled() && !isEmpty()) {
            LOGGER.debug("Differences detected");
            metaDataDiff.ifPresent(diff -> LOGGER.debug("Metadata differences: {}", diff));
            preambleDiff.ifPresent(diff -> LOGGER.debug("Premble differences: {}", diff));
            LOGGER.debug("BibString differences: {}", bibStringDiffs);
            LOGGER.debug("Entry differences: {}", entryDiffs);
        }
    }

    private boolean isEmpty() {
        return metaDataDiff.isEmpty() && preambleDiff.isEmpty() && bibStringDiffs.isEmpty() && entryDiffs.isEmpty();
    }

    private List<BibEntryDiff> getBibEntryDiffs(BibDatabaseContext originalDatabase, BibDatabaseContext newDatabase, DuplicateCheck duplicateCheck) {
        final List<BibEntryDiff> entryDiffs;
        // Sort both databases according to a common sort key.
        EntryComparator comparator = getEntryComparator();
        List<BibEntry> originalEntriesSorted = originalDatabase.getDatabase().getEntriesSorted(comparator);
        List<BibEntry> newEntriesSorted = newDatabase.getDatabase().getEntriesSorted(comparator);

        // Ignore empty entries
        originalEntriesSorted.removeIf(BibEntry::isEmpty);
        newEntriesSorted.removeIf(BibEntry::isEmpty);

        entryDiffs = compareEntries(originalEntriesSorted, newEntriesSorted, originalDatabase.getMode(), newDatabase.getMode(), duplicateCheck);
        return entryDiffs;
    }

    private static EntryComparator getEntryComparator() {
        EntryComparator comparator = new EntryComparator(false, true, StandardField.TITLE);
        comparator = new EntryComparator(false, true, StandardField.AUTHOR, comparator);
        comparator = new EntryComparator(false, true, StandardField.YEAR, comparator);
        return comparator;
    }

    private static List<BibEntryDiff> compareEntries(List<BibEntry> originalEntries, List<BibEntry> newEntries, BibDatabaseMode originalMode, BibDatabaseMode newMode, DuplicateCheck duplicateCheck) {
        List<BibEntryDiff> differences = new ArrayList<>();

        // Without new entries, every original entry was deleted
        // Returning immediately also prevent IndexOutOfBoundException
        if (newEntries.isEmpty()) {
            originalEntries.forEach(originalEntry -> differences.add(new BibEntryDiff(originalEntry, null)));
            return differences;
        }

        if (originalEntries.isEmpty()) {
            newEntries.forEach(newEntry -> differences.add(new BibEntryDiff(null, newEntry)));
            return differences;
        }

        BitSet matchedEntries = new BitSet(newEntries.size());
        List<BibEntry> notMatched = new ArrayList<>(originalEntries.size());

        Map<ExactEntry, Deque<Integer>> exactMatches = new HashMap<>();
        for (int i = 0; i < newEntries.size(); i++) {
            exactMatches.computeIfAbsent(ExactEntry.of(newEntries.get(i)), _ -> new ArrayDeque<>()).addLast(i);
        }

        // Reserve exact matches before fuzzy matching can consume them. Buckets preserve repeated identical entries.
        for (BibEntry originalEntry : originalEntries) {
            Optional.ofNullable(exactMatches.get(ExactEntry.of(originalEntry)))
                    .filter(matches -> !matches.isEmpty())
                    .ifPresentOrElse(matches -> matchedEntries.set(matches.removeFirst()), () -> notMatched.add(originalEntry));
        }

        // We've found all exact matches - and stored the non-matched entries in notMatched.
        // Look through the remaining entries, looking for close matches.
        for (BibEntry originalEntry : notMatched) {
            findMatch(originalEntry, newEntries, matchedEntries, originalMode, newMode, duplicateCheck)
                    .ifPresentOrElse(index -> {
                        matchedEntries.set(index);
                        differences.add(new BibEntryDiff(originalEntry, newEntries.get(index)));
                    }, () -> differences.add(new BibEntryDiff(originalEntry, null)));
        }

        // Finally, look if there are still untouched entries in the new database. These may have been added.
        for (int i = 0; i < newEntries.size(); i++) {
            if (!matchedEntries.get(i)) {
                differences.add(new BibEntryDiff(null, newEntries.get(i)));
            }
        }

        return differences;
    }

    private static Optional<Integer> findMatch(BibEntry originalEntry, List<BibEntry> newEntries, BitSet matchedEntries,
                                               BibDatabaseMode originalMode, BibDatabaseMode newMode, DuplicateCheck duplicateCheck) {
        List<Candidate> candidates = new ArrayList<>();
        for (int i = matchedEntries.nextClearBit(0); i < newEntries.size(); i = matchedEntries.nextClearBit(i + 1)) {
            BibEntry candidate = newEntries.get(i);
            if (hasEqualCitationKey(originalEntry, candidate)) {
                return Optional.of(i);
            }
            candidates.add(new Candidate(i, DuplicateCheck.compareEntriesStrictly(originalEntry, candidate)));
        }
        // Stable sorting retains the original candidate order when strict scores tie.
        candidates.sort(Comparator.comparingDouble(Candidate::score).reversed());
        for (Candidate candidate : candidates) {
            BibEntry entry = newEntries.get(candidate.index());
            if (duplicateCheck.isDuplicate(originalEntry, entry, originalMode)
                    || (originalMode != newMode && duplicateCheck.isDuplicate(originalEntry, entry, newMode))) {
                return Optional.of(candidate.index());
            }
        }
        return candidates.stream().findFirst()
                         .filter(candidate -> candidate.score() > MATCH_THRESHOLD)
                         .map(Candidate::index);
    }

    @NullMarked
    private record Candidate(int index, double score) {
    }

    @NullMarked
    private record ExactEntry(EntryType type, Map<Field, String> fields, String comments) {
        private static ExactEntry of(BibEntry entry) {
            Map<Field, String> fields = entry.getFieldMap().entrySet().stream()
                                             .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey,
                                                     field -> StringUtil.unifyLineBreaks(field.getValue(), OS.NEWLINE)));
            return new ExactEntry(entry.getType(), fields, StringUtil.unifyLineBreaks(entry.getUserComments(), OS.NEWLINE));
        }
    }

    private static boolean hasEqualCitationKey(BibEntry oneEntry, BibEntry twoEntry) {
        return oneEntry.hasCitationKey() && twoEntry.hasCitationKey() && oneEntry.getCitationKey().equals(twoEntry.getCitationKey());
    }

    // [impl->req~ux.external-library-changes.custom-entry-types~1]
    public static BibDatabaseDiff compare(BibDatabaseContext base, BibDatabaseContext changed, BibEntryTypesManager entryTypesManager) {
        return new BibDatabaseDiff(base, changed, entryTypesManager);
    }

    public Optional<MetaDataDiff> getMetaDataDifferences() {
        return metaDataDiff;
    }

    public Optional<PreambleDiff> getPreambleDifferences() {
        return preambleDiff;
    }

    public List<BibStringDiff> getBibStringDifferences() {
        return bibStringDiffs;
    }

    public List<BibEntryDiff> getEntryDifferences() {
        return entryDiffs;
    }
}
