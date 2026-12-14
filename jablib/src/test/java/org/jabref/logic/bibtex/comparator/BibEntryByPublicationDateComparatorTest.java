package org.jabref.logic.bibtex.comparator;

import java.util.List;

import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.StandardField;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

// [utest->req~entry-editor.citations.publication-date-sorting~1]
class BibEntryByPublicationDateComparatorTest {

    private static BibEntry entryWithYear(String key, String year) {
        return new BibEntry().withCitationKey(key).withField(StandardField.YEAR, year);
    }

    private static BibEntry entryWithDate(String key, String date) {
        return new BibEntry().withCitationKey(key).withField(StandardField.DATE, date);
    }

    private static List<String> sortedKeys(List<BibEntry> input) {
        return input.stream()
                    .sorted(BibEntryByPublicationDateComparator.newestFirst())
                    .map(entry -> entry.getCitationKey().orElseThrow())
                    .toList();
    }

    @Test
    void oldestFirstKeepsEntriesWithoutDateLast() {
        List<BibEntry> input = List.of(
                new BibEntry().withCitationKey("NO_DATE"),
                entryWithYear("Y2025", "2025"),
                entryWithDate("MAY2020", "2020-05"));

        List<String> sorted = input.stream()
                                   .sorted(BibEntryByPublicationDateComparator.oldestFirst())
                                   .map(entry -> entry.getCitationKey().orElseThrow())
                                   .toList();

        assertEquals(List.of("MAY2020", "Y2025", "NO_DATE"), sorted);
    }

    @Test
    void sortsByFullDateWhenSeparateYearIsMissing() {
        List<BibEntry> input = List.of(
                entryWithDate("MAR02", "2020-03-02"),
                entryWithDate("NOV", "2020-11"),
                entryWithDate("MAR15", "2020-03-15"));

        assertEquals(List.of("NOV", "MAR15", "MAR02"), sortedKeys(input));
    }

    @Test
    void invalidDateFallsBackToValidYear() {
        List<BibEntry> input = List.of(
                entryWithDate("BAD_DATE_2023", "2023-99-99"),
                entryWithYear("Y2024", "2024"),
                entryWithDate("GARBAGE", "garbage"));

        assertEquals(List.of("Y2024", "BAD_DATE_2023", "GARBAGE"), sortedKeys(input));
    }

    @Test
    void garbageDateFallsBackToSeparateYear() {
        List<BibEntry> input = List.of(
                entryWithYear("Y2024", "2024"),
                entryWithDate("GARBAGE_2025", "garbage").withField(StandardField.YEAR, "2025"),
                entryWithYear("Y2026", "2026"));

        assertEquals(List.of("Y2026", "GARBAGE_2025", "Y2024"), sortedKeys(input));
    }

    @Test
    void impossibleSeparateDayFallsBackToMonth() {
        BibEntry february30 = entryWithYear("FEB30", "2025")
                .withField(StandardField.MONTH, "#feb#")
                .withField(StandardField.DAY, "30");
        List<BibEntry> input = List.of(
                entryWithYear("Y2024", "2024"),
                february30,
                entryWithDate("JAN", "2025-01-15"),
                entryWithYear("Y2026", "2026"));

        // FEB30 keeps its month, so it comes before a real January 2025 date
        assertEquals(List.of("Y2026", "FEB30", "JAN", "Y2024"), sortedKeys(input));
    }

    @Test
    void garbageDateWithoutSeparateYearIsPlacedLast() {
        List<BibEntry> input = List.of(
                entryWithDate("GARBAGE", "garbage"),
                entryWithYear("Y1900", "1900"),
                entryWithYear("Y2025", "2025"));

        assertEquals(List.of("Y2025", "Y1900", "GARBAGE"), sortedKeys(input));
    }

    @Test
    void seasonIsTreatedAsYearOnlyNotAsMonth() {
        List<BibEntry> input = List.of(
                entryWithYear("YEAR_ONLY", "2025"),
                entryWithDate("SPRING", "2025-21"),
                entryWithDate("JAN", "2025-01-15"),
                entryWithYear("Y2024", "2024"));

        // a real month beats year-only; season and year-only tie, so input order is kept
        assertEquals(List.of("JAN", "YEAR_ONLY", "SPRING", "Y2024"), sortedKeys(input));
    }
}
