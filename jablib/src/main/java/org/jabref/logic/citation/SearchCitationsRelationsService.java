package org.jabref.logic.citation;

import java.net.URI;
import java.time.DateTimeException;
import java.time.Year;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;

import javafx.beans.property.ObjectProperty;

import org.jabref.logic.ai.chatting.ChatModel;
import org.jabref.logic.ai.preferences.AiPreferences;
import org.jabref.logic.bibtex.FieldPreferences;
import org.jabref.logic.citation.repository.BibEntryCitationsAndReferencesRepository;
import org.jabref.logic.citation.repository.BibEntryCitationsAndReferencesRepositoryShell;
import org.jabref.logic.citationkeypattern.CitationKeyPatternPreferences;
import org.jabref.logic.importer.FetcherException;
import org.jabref.logic.importer.ImportFormatPreferences;
import org.jabref.logic.importer.ImporterPreferences;
import org.jabref.logic.importer.fetcher.citation.CitationCountFetcher;
import org.jabref.logic.importer.fetcher.citation.CitationCountFetcherType;
import org.jabref.logic.importer.fetcher.citation.CitationFetcher;
import org.jabref.logic.importer.fetcher.citation.CitationFetcherType;
import org.jabref.logic.importer.util.GrobidPreferences;
import org.jabref.logic.util.Directories;
import org.jabref.logic.util.NotificationService;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryTypesManager;
import org.jabref.model.entry.Date;
import org.jabref.model.entry.Month;
import org.jabref.model.entry.field.StandardField;

import com.google.common.annotations.VisibleForTesting;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class SearchCitationsRelationsService {

    private static final Logger LOGGER = LoggerFactory.getLogger(SearchCitationsRelationsService.class);

    private volatile CitationFetcher citationFetcher;
    private volatile CitationCountFetcher citationCountFetcher;
    private final BibEntryCitationsAndReferencesRepository relationsRepository;

    public SearchCitationsRelationsService(ImporterPreferences importerPreferences,
                                           ImportFormatPreferences importFormatPreferences,
                                           FieldPreferences fieldPreferences,
                                           ObjectProperty<CitationFetcherType> citationFetcherTypeProperty,
                                           ObjectProperty<CitationCountFetcherType> citationCountFetcherTypeProperty,
                                           CitationKeyPatternPreferences citationKeyPatternPreferences,
                                           GrobidPreferences grobidPreferences,
                                           AiPreferences aiPreferences,
                                           ChatModel chatModel,
                                           BibEntryTypesManager entryTypesManager,
                                           NotificationService notificationService) {
        this.citationFetcher = CitationFetcherType.getCitationFetcher(
                citationFetcherTypeProperty.get(),
                importerPreferences,
                importFormatPreferences,
                citationKeyPatternPreferences,
                grobidPreferences,
                aiPreferences,
                chatModel);

        this.citationCountFetcher = CitationCountFetcherType.getCitationCountFetcher(
                citationCountFetcherTypeProperty.get(),
                importerPreferences);

        citationFetcherTypeProperty.addListener((_, _, newValue) -> {
            this.citationFetcher = CitationFetcherType.getCitationFetcher(
                    newValue,
                    importerPreferences,
                    importFormatPreferences,
                    citationKeyPatternPreferences,
                    grobidPreferences,
                    aiPreferences,
                    chatModel);
        });

        citationCountFetcherTypeProperty.addListener((_, _, newValue) -> {
            this.citationCountFetcher = CitationCountFetcherType.getCitationCountFetcher(
                    newValue,
                    importerPreferences);
        });

        this.relationsRepository = new BibEntryCitationsAndReferencesRepositoryShell(
                Directories.getCitationsRelationsDirectory(),
                importerPreferences.getCitationsRelationsStoreTTL(),
                importFormatPreferences,
                fieldPreferences,
                entryTypesManager,
                citationFetcherTypeProperty,
                notificationService
        );
    }

    @VisibleForTesting
    SearchCitationsRelationsService(CitationFetcher citationFetcher,
                                    BibEntryCitationsAndReferencesRepository repository
    ) {
        this.citationFetcher = citationFetcher;
        this.citationCountFetcher = citationFetcher;
        this.relationsRepository = repository;
    }

    public List<BibEntry> searchCites(BibEntry referencing, boolean bypassCache) throws FetcherException {
        return searchCites(referencing, bypassCache, () -> false);
    }

    public List<BibEntry> searchCites(BibEntry referencing, boolean bypassCache, BooleanSupplier isCancelled) throws FetcherException {
        boolean isFetchingAllowed =
                bypassCache
                        || !relationsRepository.containsReferences(referencing)
                        || relationsRepository.isReferencesUpdatable(referencing);
        if (isFetchingAllowed) {
            List<BibEntry> referencedBy = citationFetcher.getReferences(referencing);
            if (isCancelled.getAsBoolean()) {
                return List.of();
            }
            relationsRepository.addReferences(referencing, referencedBy);
        }
        return sortNewestFirst(relationsRepository.getReferences(referencing));
    }

    /// If the store was empty and nothing was fetch in any case (empty fetch, or error) then yes => empty list
    /// If the store was not empty and nothing was fetched after a successful fetch => the store will be erased and the returned collection will be empty
    /// If the store was not empty and an error occurs while fetching => will return the content of the store
    public List<BibEntry> searchCitedBy(BibEntry cited, boolean bypassCache) throws FetcherException {
        return searchCitedBy(cited, bypassCache, () -> false);
    }

    public List<BibEntry> searchCitedBy(BibEntry cited, boolean bypassCache, BooleanSupplier isCancelled) throws FetcherException {
        boolean isFetchingAllowed =
                bypassCache
                        || !relationsRepository.containsCitations(cited)
                        || relationsRepository.isCitationsUpdatable(cited);
        if (isFetchingAllowed) {
            List<BibEntry> citedBy = citationFetcher.getCitations(cited);
            if (isCancelled.getAsBoolean()) {
                return List.of();
            }
            relationsRepository.addCitations(cited, citedBy);
        }
        return sortNewestFirst(relationsRepository.getCitations(cited));
    }

    public int getCitationCount(BibEntry citationCounted, Optional<String> actualFieldValue) throws FetcherException {
        boolean isFetchingAllowed = actualFieldValue.isEmpty() ||
                relationsRepository.isCitationsUpdatable(citationCounted);
        if (isFetchingAllowed) {
            Optional<Integer> citationCountResult = citationCountFetcher.getCitationCount(citationCounted);
            return citationCountResult.orElse(0);
        }
        assert actualFieldValue.isPresent();
        return Integer.parseInt(actualFieldValue.get());
    }

    public boolean isReferencesUpdatable(BibEntry entry) {
        return relationsRepository.isReferencesUpdatable(entry);
    }

    public boolean isCitationsUpdatable(BibEntry entry) {
        return relationsRepository.isCitationsUpdatable(entry);
    }

    public void close() {
        relationsRepository.close();
    }

    public Optional<URI> getReferencesApiUri(BibEntry entry) {
        return citationFetcher.getReferencesApiUri(entry);
    }

    public Optional<URI> getCitationsApiUri(BibEntry entry) {
        return citationFetcher.getCitationsApiUri(entry);
    }

    /// Returns a new list, newest first. Entries without a usable date go last.
    /// `List.sort` is stable, so equal dates keep their input order.
    /// The input list is never modified (the repository may hand out immutable lists).
    // [impl->req~entry-editor.citations.publication-date-sorting~1]
    private static List<BibEntry> sortNewestFirst(List<BibEntry> entries) {
        List<BibEntry> sorted = new ArrayList<>(entries);
        sorted.sort(Comparator.comparing(
                SearchCitationsRelationsService::chronologicalKey,
                Comparator.nullsLast(Comparator.<Long>reverseOrder())));
        return sorted;
    }

    /// Key = yyyymmdd, missing month/day = 0, so "2020" sorts below "2020-05" and "2020-05-01" when descending.
    /// A day without a month is ignored.
    /// Season identifiers (e.g. "2020-21") are supported by the date parser, but they are not calendar months.
    /// They are currently sorted at year precision only.
    /// A malformed date must not break sorting, so parser failures fall back to the year.
    /// Returns null if no usable year can be determined, so the entry is placed last.
    private static @Nullable Long chronologicalKey(BibEntry entry) {
        try {
            Optional<Date> publicationDate = entry.getPublicationDate();
            if (publicationDate.isPresent()) {
                Date date = publicationDate.get();
                Optional<Integer> year = date.getYear();
                if (year.isPresent()) {
                    long month = date.getMonth().map(Month::getNumber).orElse(0);
                    long day = month == 0 ? 0 : date.getDay().map(Integer::longValue).orElse(0L);
                    return year.get() * 10_000L + month * 100L + day;
                }
            }
        } catch (DateTimeException e) {
            LOGGER.debug("Could not parse publication date of entry {}", entry.getCitationKey().orElse("<no key>"), e);
        }
        return fallbackYear(entry).map(year -> year * 10_000L).orElse(null);
    }

    /// Used when the full date is unusable (e.g. "2023-99-99"): takes the first valid year from `year`, then `date`.
    /// Only the leading segment is validated, so "2023-99-99" yields 2023.
    private static Optional<Long> fallbackYear(BibEntry entry) {
        for (StandardField field : List.of(StandardField.YEAR, StandardField.DATE)) {
            Optional<String> value = entry.getField(field);
            if (value.isPresent()) {
                String leadingSegment = value.get().strip().split("[-/]", 2)[0];
                try {
                    return Optional.of((long) Year.parse(leadingSegment).getValue());
                } catch (DateTimeException _) {
                    // Not a valid year, so try the next field
                }
            }
        }
        return Optional.empty();
    }
}
