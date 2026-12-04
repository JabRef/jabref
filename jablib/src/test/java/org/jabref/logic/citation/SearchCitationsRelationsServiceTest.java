package org.jabref.logic.citation;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.jabref.logic.citation.repository.BibEntryCitationsAndReferencesRepository;
import org.jabref.logic.citation.repository.BibEntryRelationsRepositoryTestHelpers;
import org.jabref.logic.importer.FetcherException;
import org.jabref.logic.importer.fetcher.citation.CitationFetcher;
import org.jabref.logic.importer.fetcher.citation.CitationFetcherHelpersForTest;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.StandardField;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SearchCitationsRelationsServiceTest {

    /// Creates a mock CitationFetcher that returns specific results for citations and references
    private CitationFetcher createMockFetcher(BibEntry targetEntry, List<BibEntry> citationsToReturn, List<BibEntry> referencesToReturn, Integer citationCount) {
        return CitationFetcherHelpersForTest.Mocks.from(
                entry -> {
                    if (entry == targetEntry) {
                        return citationsToReturn != null ? citationsToReturn : List.of();
                    }
                    return List.of();
                },
                entry -> {
                    if (entry == targetEntry) {
                        return referencesToReturn != null ? referencesToReturn : List.of();
                    }
                    return List.of();
                },
                entry -> {
                    if (entry == targetEntry) {
                        return Optional.of(citationCount);
                    }
                    return Optional.empty();
                }
        );
    }

    /// Creates a mock CitationFetcher that returns empty lists for all entries
    private CitationFetcher createEmptyMockFetcher() {
        return CitationFetcherHelpersForTest.Mocks.from(
                _ -> List.of(),
                _ -> List.of(),
                _ -> Optional.empty()
        );
    }

    private static BibEntry entryWithYear(String key, String year) {
        return new BibEntry().withCitationKey(key).withField(StandardField.YEAR, year);
    }

    private static BibEntry entryWithDate(String key, String date) {
        return new BibEntry().withCitationKey(key).withField(StandardField.DATE, date);
    }

    private static List<String> keys(List<BibEntry> entries) {
        return entries.stream().map(entry -> entry.getCitationKey().orElseThrow()).toList();
    }

    @Nested
    class CitationsTests {
        @Test
        void serviceShouldSearchForCitations() throws FetcherException {
            // GIVEN
            BibEntry cited = new BibEntry();
            List<BibEntry> citationsToReturn = List.of(new BibEntry());
            BibEntryCitationsAndReferencesRepository repository = BibEntryRelationsRepositoryTestHelpers.Mocks.from(
                    _ -> citationsToReturn, null, null, null, _ -> false, _ -> false
            );
            SearchCitationsRelationsService searchService = new SearchCitationsRelationsService(null, repository);

            // WHEN
            List<BibEntry> citations = searchService.searchCitedBy(cited, false);

            // THEN
            assertEquals(citationsToReturn, citations);
        }

        @Test
        void serviceShouldCallTheFetcherForCitationsWhenRepositoryIsUpdatable() throws FetcherException {
            // GiVEN
            BibEntry cited = new BibEntry();
            BibEntry newCitations = new BibEntry();
            List<BibEntry> citationsToReturn = List.of(newCitations);
            Map<BibEntry, List<BibEntry>> citationsDatabase = HashMap.newHashMap(300);
            CitationFetcher fetcher = createMockFetcher(cited, citationsToReturn, null, null);
            BibEntryCitationsAndReferencesRepository repository = BibEntryRelationsRepositoryTestHelpers.Mocks.from(
                    _ -> citationsToReturn,
                    citationsDatabase::put,
                    List::of,
                    (_, _) -> {
                    },
                    _ -> true,
                    _ -> false
            );
            SearchCitationsRelationsService searchService = new SearchCitationsRelationsService(fetcher, repository);

            // WHEN
            List<BibEntry> citations = searchService.searchCitedBy(cited, false);

            // THEN
            assertTrue(citationsDatabase.containsKey(cited));
            assertEquals(citationsToReturn, citationsDatabase.get(cited));
            assertEquals(citationsToReturn, citations);
        }

        @Test
        void serviceShouldFetchCitationsIfRepositoryIsEmpty() throws FetcherException {
            BibEntry cited = new BibEntry();
            BibEntry newCitations = new BibEntry();
            List<BibEntry> citationsToReturn = List.of(newCitations);
            Map<BibEntry, List<BibEntry>> citationsDatabase = HashMap.newHashMap(300);
            CitationFetcher fetcher = createMockFetcher(cited, citationsToReturn, null, null);
            BibEntryCitationsAndReferencesRepository repository = BibEntryRelationsRepositoryTestHelpers.Mocks.from(citationsDatabase, null, true);
            SearchCitationsRelationsService searchService = new SearchCitationsRelationsService(fetcher, repository);

            // WHEN
            List<BibEntry> citations = searchService.searchCitedBy(cited, false);

            // THEN
            assertTrue(citationsDatabase.containsKey(cited));
            assertEquals(citationsToReturn, citationsDatabase.get(cited));
            assertEquals(citationsToReturn, citations);
        }

        @Test
        void insertingAnEmptyCitationsShouldBePossible() throws FetcherException {
            BibEntry cited = new BibEntry();
            Map<BibEntry, List<BibEntry>> citationsDatabase = new HashMap<>();
            CitationFetcher fetcher = createEmptyMockFetcher();
            BibEntryCitationsAndReferencesRepository repository = BibEntryRelationsRepositoryTestHelpers.Mocks.from(citationsDatabase, null, true);
            SearchCitationsRelationsService searchService = new SearchCitationsRelationsService(fetcher, repository);

            // WHEN
            List<BibEntry> citations = searchService.searchCitedBy(cited, false);

            // THEN
            assertTrue(citations.isEmpty());
            assertTrue(citationsDatabase.containsKey(cited));
            assertTrue(citationsDatabase.get(cited).isEmpty());
        }
    }

    @Nested
    class ReferencesTests {
        @Test
        void serviceShouldSearchForReferences() throws FetcherException {
            // GIVEN
            BibEntry referencer = new BibEntry();
            List<BibEntry> referencesToReturn = List.of(new BibEntry());
            BibEntryCitationsAndReferencesRepository repository = BibEntryRelationsRepositoryTestHelpers.Mocks.from(
                    null, null, _ -> referencesToReturn, null, _ -> false, _ -> false
            );
            SearchCitationsRelationsService searchService = new SearchCitationsRelationsService(null, repository);

            // WHEN
            List<BibEntry> references = searchService.searchCites(referencer, false);

            // THEN
            assertEquals(referencesToReturn, references);
        }

        @Test
        void serviceShouldCallTheFetcherForReferencesWhenRepositoryIsUpdatable() throws FetcherException {
            // GIVEN
            BibEntry referencer = new BibEntry();
            BibEntry newReference = new BibEntry();
            List<BibEntry> referencesToReturn = List.of(newReference);
            Map<BibEntry, List<BibEntry>> referencesDatabase = new HashMap<>();
            CitationFetcher fetcher = createMockFetcher(referencer, null, referencesToReturn, null);
            BibEntryCitationsAndReferencesRepository repository = BibEntryRelationsRepositoryTestHelpers.Mocks.from(
                    List::of,
                    (_, _) -> {
                    },
                    _ -> referencesToReturn,
                    referencesDatabase::put,
                    _ -> false,
                    _ -> true
            );
            SearchCitationsRelationsService searchService = new SearchCitationsRelationsService(fetcher, repository);

            // WHEN
            List<BibEntry> references = searchService.searchCites(referencer, false);

            // THEN
            assertTrue(referencesDatabase.containsKey(referencer));
            assertEquals(referencesToReturn, referencesDatabase.get(referencer));
            assertEquals(referencesToReturn, references);
        }

        @Test
        void serviceShouldFetchReferencesIfRepositoryIsEmpty() throws FetcherException {
            BibEntry reference = new BibEntry();
            BibEntry newCitations = new BibEntry();
            List<BibEntry> referencesToReturn = List.of(newCitations);
            Map<BibEntry, List<BibEntry>> referencesDatabase = new HashMap<>();
            CitationFetcher fetcher = createMockFetcher(reference, null, referencesToReturn, null);
            BibEntryCitationsAndReferencesRepository repository = BibEntryRelationsRepositoryTestHelpers.Mocks.from(
                    null, referencesDatabase, true
            );
            SearchCitationsRelationsService searchService = new SearchCitationsRelationsService(fetcher, repository);

            // WHEN
            List<BibEntry> references = searchService.searchCites(reference, false);

            // THEN
            assertTrue(referencesDatabase.containsKey(reference));
            assertEquals(referencesToReturn, referencesDatabase.get(reference));
            assertEquals(referencesToReturn, references);
        }

        @Test
        void insertingAnEmptyReferencesShouldBePossible() throws FetcherException {
            BibEntry referencer = new BibEntry();
            Map<BibEntry, List<BibEntry>> referenceDatabase = new HashMap<>();
            CitationFetcher fetcher = createEmptyMockFetcher();
            BibEntryCitationsAndReferencesRepository repository = BibEntryRelationsRepositoryTestHelpers.Mocks.from(
                    null, referenceDatabase, true
            );
            SearchCitationsRelationsService searchService = new SearchCitationsRelationsService(fetcher, repository);

            // WHEN
            List<BibEntry> citations = searchService.searchCites(referencer, false);

            // THEN
            assertTrue(citations.isEmpty());
            assertTrue(referenceDatabase.containsKey(referencer));
            assertTrue(referenceDatabase.get(referencer).isEmpty());
        }

        @Test
        void serviceShouldUpdateCitationCountWithEmptyPaperDetailsResponse() throws FetcherException {
            int expectedResult = 0;
            BibEntry referencer = new BibEntry();
            Map<BibEntry, List<BibEntry>> referenceDatabase = new HashMap<>();
            CitationFetcher fetcher = createEmptyMockFetcher();
            BibEntryCitationsAndReferencesRepository repository = BibEntryRelationsRepositoryTestHelpers.Mocks.from(
                    null, referenceDatabase, true
            );
            SearchCitationsRelationsService searchService = new SearchCitationsRelationsService(fetcher, repository);
            Optional<String> field = Optional.empty();
            int citationsCount = searchService.getCitationCount(referencer, field);
            assertEquals(citationsCount, expectedResult);
        }

        @Test
        void serviceShouldCorrectlyFetchCitationCountField() throws FetcherException {
            int expectedResult = 3;
            BibEntry reference = new BibEntry();
            Integer citationCount = 3;
            Map<BibEntry, List<BibEntry>> referencesDatabase = new HashMap<>();
            CitationFetcher fetcher = createMockFetcher(reference, null, null, citationCount);

            BibEntryCitationsAndReferencesRepository repository = BibEntryRelationsRepositoryTestHelpers.Mocks.from(
                    null, referencesDatabase, true
            );
            SearchCitationsRelationsService searchService = new SearchCitationsRelationsService(fetcher, repository);
            Optional<String> field = Optional.empty();
            int citationsCount = searchService.getCitationCount(reference, field);
            assertEquals(citationsCount, expectedResult);
        }

        @Test
        void serviceShouldUpdateBecauseIsisCitationsUpdatableTrue() throws FetcherException {
            int expectedResult = 3;
            BibEntry reference = new BibEntry();
            Integer citationCount = 3;
            Map<BibEntry, List<BibEntry>> referencesDatabase = new HashMap<>();
            referencesDatabase.put(reference, List.of());

            CitationFetcher fetcher = createMockFetcher(reference, null, null, citationCount);
            BibEntryCitationsAndReferencesRepository repository = BibEntryRelationsRepositoryTestHelpers.Mocks.from(
                    null, referencesDatabase, true
            );

            SearchCitationsRelationsService searchService = new SearchCitationsRelationsService(fetcher, repository);
            Optional<String> field = Optional.empty();
            int citationsCount = searchService.getCitationCount(reference, field);
            assertEquals(citationsCount, expectedResult);
        }
    }

    // [utest->req~entry-editor.citations.publication-date-sorting~1]
    @Nested
    class ChronologicalOrderTests {
        // Input order A, B, C, D -> expected B, D, A, C (newest first, missing year last)
        private final List<BibEntry> unsorted = List.of(
                entryWithYear("A", "2020"),
                entryWithYear("B", "2025"),
                new BibEntry().withCitationKey("C"),
                entryWithYear("D", "2023"));

        private SearchCitationsRelationsService serviceReturningCitations(List<BibEntry> citations) {
            return new SearchCitationsRelationsService(createEmptyMockFetcher(),
                    BibEntryRelationsRepositoryTestHelpers.Mocks.from(
                            _ -> citations,
                            (_, _) -> {
                            },
                            _ -> List.of(),
                            (_, _) -> {
                            },
                            _ -> false,
                            _ -> false));
        }

        private SearchCitationsRelationsService serviceReturningReferences(List<BibEntry> references) {
            return new SearchCitationsRelationsService(createEmptyMockFetcher(),
                    BibEntryRelationsRepositoryTestHelpers.Mocks.from(
                            _ -> List.of(),
                            (_, _) -> {
                            },
                            _ -> references,
                            (_, _) -> {
                            },
                            _ -> false,
                            _ -> false));
        }

        private List<String> sortedKeys(List<BibEntry> input) throws FetcherException {
            return keys(serviceReturningCitations(input).searchCitedBy(new BibEntry(), false));
        }

        @Test
        void cachedCitationsAreSortedNewestFirstWithMissingYearLast() throws FetcherException {
            List<BibEntry> result = serviceReturningCitations(unsorted).searchCitedBy(new BibEntry(), false);

            assertEquals(List.of("B", "D", "A", "C"), keys(result));
        }

        @Test
        void cachedReferencesAreSortedNewestFirstWithMissingYearLast() throws FetcherException {
            List<BibEntry> result = serviceReturningReferences(unsorted).searchCites(new BibEntry(), false);

            assertEquals(List.of("B", "D", "A", "C"), keys(result));
        }

        @Test
        void freshlyFetchedCitationsAreSortedToo() throws FetcherException {
            BibEntry cited = new BibEntry();
            CitationFetcher fetcher = CitationFetcherHelpersForTest.Mocks.from(
                    _ -> unsorted,
                    _ -> List.of(),
                    _ -> Optional.empty());
            Map<BibEntry, List<BibEntry>> database = new HashMap<>();
            BibEntryCitationsAndReferencesRepository repository = BibEntryRelationsRepositoryTestHelpers.Mocks.from(
                    entry -> database.getOrDefault(entry, List.of()),
                    database::put,
                    _ -> List.of(),
                    (_, _) -> {
                    },
                    _ -> true,
                    _ -> false
            );
            SearchCitationsRelationsService searchService = new SearchCitationsRelationsService(fetcher, repository);

            List<BibEntry> result = searchService.searchCitedBy(cited, false);

            assertEquals(unsorted, database.get(cited));
            assertEquals(List.of("B", "D", "A", "C"), keys(result));
        }

        @Test
        void freshlyFetchedReferencesAreSortedToo() throws FetcherException {
            BibEntry referencer = new BibEntry();
            CitationFetcher fetcher = CitationFetcherHelpersForTest.Mocks.from(
                    _ -> List.of(),
                    _ -> unsorted,
                    _ -> Optional.empty());
            Map<BibEntry, List<BibEntry>> database = new HashMap<>();
            BibEntryCitationsAndReferencesRepository repository = BibEntryRelationsRepositoryTestHelpers.Mocks.from(
                    _ -> List.of(),
                    (_, _) -> {
                    },
                    entry -> database.getOrDefault(entry, List.of()),
                    database::put,
                    _ -> false,
                    _ -> true
            );
            SearchCitationsRelationsService searchService = new SearchCitationsRelationsService(fetcher, repository);

            List<BibEntry> result = searchService.searchCites(referencer, false);

            assertEquals(unsorted, database.get(referencer));
            assertEquals(List.of("B", "D", "A", "C"), keys(result));
        }

        @Test
        void repositoryListIsNotModified() throws FetcherException {
            // List.of(...) is immutable, so an in-place sort would also throw
            serviceReturningCitations(unsorted).searchCitedBy(new BibEntry(), false);

            assertEquals(List.of("A", "B", "C", "D"), keys(unsorted));
        }

        @Test
        void sortsByFullDateWhenSeparateYearIsMissing() throws FetcherException {
            List<BibEntry> input = List.of(
                    entryWithDate("MAR02", "2020-03-02"),
                    entryWithDate("NOV", "2020-11"),
                    entryWithDate("MAR15", "2020-03-15"));

            assertEquals(List.of("NOV", "MAR15", "MAR02"), sortedKeys(input));
        }

        @Test
        void invalidDateFallsBackToValidYear() throws FetcherException {
            List<BibEntry> input = List.of(
                    entryWithDate("BAD_DATE_2023", "2023-99-99"),
                    entryWithYear("Y2024", "2024"),
                    entryWithDate("GARBAGE", "garbage"));

            assertEquals(List.of("Y2024", "BAD_DATE_2023", "GARBAGE"), sortedKeys(input));
        }

        @Test
        void garbageDateFallsBackToSeparateYear() throws FetcherException {
            List<BibEntry> input = List.of(
                    entryWithYear("Y2024", "2024"),
                    entryWithDate("GARBAGE_2025", "garbage").withField(StandardField.YEAR, "2025"),
                    entryWithYear("Y2026", "2026"));

            assertEquals(List.of("Y2026", "GARBAGE_2025", "Y2024"), sortedKeys(input));
        }

        @Test
        void impossibleSeparateDayFallsBackToYear() throws FetcherException {
            BibEntry february30 = entryWithYear("FEB30", "2025")
                    .withField(StandardField.MONTH, "#feb#")
                    .withField(StandardField.DAY, "30");
            List<BibEntry> input = List.of(
                    entryWithYear("Y2024", "2024"),
                    february30,
                    entryWithDate("JAN", "2025-01-15"),
                    entryWithYear("Y2026", "2026"));

            // FEB30 has year-only precision, so a real January 2025 date comes first
            assertEquals(List.of("Y2026", "JAN", "FEB30", "Y2024"), sortedKeys(input));
        }

        @Test
        void garbageDateWithoutSeparateYearIsPlacedLast() throws FetcherException {
            List<BibEntry> input = List.of(
                    entryWithDate("GARBAGE", "garbage"),
                    entryWithYear("Y1900", "1900"),
                    entryWithYear("Y2025", "2025"));

            assertEquals(List.of("Y2025", "Y1900", "GARBAGE"), sortedKeys(input));
        }

        @Test
        void equalDatesKeepRelativeOrder() throws FetcherException {
            List<BibEntry> input = List.of(
                    entryWithYear("FIRST", "2020"),
                    entryWithYear("NEWER", "2021"),
                    entryWithYear("SECOND", "2020"));

            assertEquals(List.of("NEWER", "FIRST", "SECOND"), sortedKeys(input));
        }

        @Test
        void seasonIsTreatedAsYearOnlyNotAsMonth() throws FetcherException {
            List<BibEntry> input = List.of(
                    entryWithYear("YEAR_ONLY", "2025"),
                    entryWithDate("SPRING", "2025-21"),
                    entryWithDate("JAN", "2025-01-15"),
                    entryWithYear("Y2024", "2024"));

            // a real month beats year-only; season and year-only tie, so input order is kept
            assertEquals(List.of("JAN", "YEAR_ONLY", "SPRING", "Y2024"), sortedKeys(input));
        }
    }
}
