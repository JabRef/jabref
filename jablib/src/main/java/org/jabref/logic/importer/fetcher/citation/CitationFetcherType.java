package org.jabref.logic.importer.fetcher.citation;

import java.util.function.Supplier;

import org.jabref.logic.ai.chatting.ChatModel;
import org.jabref.logic.ai.preferences.AiPreferences;
import org.jabref.logic.citationkeypattern.CitationKeyPatternPreferences;
import org.jabref.logic.importer.ImportFormatPreferences;
import org.jabref.logic.importer.ImporterPreferences;
import org.jabref.logic.importer.fetcher.OpenAlex;
import org.jabref.logic.importer.fetcher.citation.crossref.CrossRefCitationFetcher;
import org.jabref.logic.importer.fetcher.citation.opencitations.OpenCitationsFetcher;
import org.jabref.logic.importer.fetcher.citation.semanticscholar.SemanticScholarCitationFetcher;
import org.jabref.logic.importer.util.GrobidPreferences;

import org.jspecify.annotations.Nullable;

public enum CitationFetcherType {
    ALL(AllCitationFetcher.FETCHER_NAME),
    CROSSREF(CrossRefCitationFetcher.FETCHER_NAME),
    OPEN_ALEX(OpenAlex.FETCHER_NAME),
    OPEN_CITATIONS(OpenCitationsFetcher.FETCHER_NAME),
    SEMANTIC_SCHOLAR(SemanticScholarCitationFetcher.FETCHER_NAME);

    private final String name;

    CitationFetcherType(String name) {
        this.name = name;
    }

    public String getName() {
        return name;
    }

    @Override
    public String toString() {
        return name;
    }

    /// Parses a constant by name, falling back to [#SEMANTIC_SCHOLAR] for unknown/corrupted values.
    public static CitationFetcherType safeValueOf(String name) {
        try {
            return CitationFetcherType.valueOf(name);
        } catch (IllegalArgumentException _) {
            return SEMANTIC_SCHOLAR;
        }
    }

    /// @param aiService required for [org.jabref.logic.importer.plaincitation.PlainCitationParser]
    public static CitationFetcher getCitationFetcher(
            CitationFetcherType citationFetcherName,
            ImporterPreferences importerPreferences,
            ImportFormatPreferences importFormatPreferences,
            CitationKeyPatternPreferences citationKeyPatternPreferences,
            GrobidPreferences grobidPreferences,
            AiPreferences aiPreferences,
            ChatModel chatModel) {
        return getCitationFetcher(
                citationFetcherName,
                importerPreferences,
                importFormatPreferences,
                citationKeyPatternPreferences,
                grobidPreferences,
                aiPreferences,
                () -> chatModel
        );
    }

    public static CitationFetcher getCitationFetcher(
            CitationFetcherType citationFetcherName,
            ImporterPreferences importerPreferences,
            ImportFormatPreferences importFormatPreferences,
            CitationKeyPatternPreferences citationKeyPatternPreferences,
            GrobidPreferences grobidPreferences,
            AiPreferences aiPreferences,
            Supplier<@Nullable ChatModel> chatModelSupplier) {

        return switch (citationFetcherName) {
            case ALL ->
                    new AllCitationFetcher(
                            importerPreferences,
                            importFormatPreferences,
                            citationKeyPatternPreferences,
                            grobidPreferences,
                            aiPreferences,
                            chatModelSupplier);
            case CROSSREF ->
                    new CrossRefCitationFetcher(
                            importerPreferences,
                            importFormatPreferences,
                            citationKeyPatternPreferences,
                            grobidPreferences,
                            aiPreferences,
                            chatModelSupplier);
            case OPEN_ALEX ->
                    new OpenAlex(importerPreferences);
            case OPEN_CITATIONS ->
                    new OpenCitationsFetcher(importerPreferences);
            case SEMANTIC_SCHOLAR ->
                    new SemanticScholarCitationFetcher(importerPreferences);
        };
    }
}
