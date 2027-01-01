package org.jabref.logic.bibtex.comparator;

import java.util.Comparator;

import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.Month;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/// Sorts entries by their publication date, see [BibEntry#getPublicationDate()].
///
/// Entries without a usable publication date are placed last in both directions.
/// Entries with the same publication date compare as equal, so a stable sort keeps their relative order.
@NullMarked
public class BibEntryByPublicationDateComparator implements Comparator<BibEntry> {

    private final Comparator<BibEntry> comparator;

    private BibEntryByPublicationDateComparator(Comparator<Long> keyOrder) {
        this.comparator = Comparator.comparing(
                BibEntryByPublicationDateComparator::chronologicalKey,
                Comparator.nullsLast(keyOrder));
    }

    public static BibEntryByPublicationDateComparator oldestFirst() {
        return new BibEntryByPublicationDateComparator(Comparator.naturalOrder());
    }

    public static BibEntryByPublicationDateComparator newestFirst() {
        return new BibEntryByPublicationDateComparator(Comparator.reverseOrder());
    }

    @Override
    public int compare(BibEntry first, BibEntry second) {
        return comparator.compare(first, second);
    }

    /// Key = yyyymmdd, missing month/day = 0, so "2020" is older than "2020-05", which is older than "2020-05-01".
    /// A day without a month is ignored.
    /// Season identifiers (e.g. "2020-21") are supported by the date parser, but they are not calendar months.
    /// They are currently sorted at year precision only.
    /// Returns null if the entry has no usable publication date.
    private static @Nullable Long chronologicalKey(BibEntry entry) {
        return entry.getPublicationDate()
                    .flatMap(date -> date.getYear().map(year -> {
                        long month = date.getMonth().map(Month::getNumber).orElse(0);
                        long day = month == 0 ? 0 : date.getDay().orElse(0);
                        return year * 10_000L + month * 100L + day;
                    }))
                    .orElse(null);
    }
}
