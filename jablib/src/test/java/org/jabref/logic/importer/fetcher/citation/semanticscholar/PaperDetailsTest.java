package org.jabref.logic.importer.fetcher.citation.semanticscholar;

import java.util.List;
import java.util.stream.Stream;

import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.types.StandardEntryType;

import com.google.gson.Gson;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PaperDetailsTest {

    private static final Gson GSON = new Gson();

    static Stream<Arguments> toBibEntry() {
        return Stream.of(
                Arguments.of(
                        new BibEntry(StandardEntryType.Misc),
                        "{}"
                ),
                Arguments.of(
                        new BibEntry(StandardEntryType.Misc),
                        """
                                {"paperId": null, "title": null, "year": null, "abstract": null, "url": null,
                                 "authors": null, "publicationTypes": null, "externalIds": null}"""
                ),
                Arguments.of(
                        new BibEntry(StandardEntryType.Article)
                                .withField(StandardField.TITLE, "Chocolate")
                                .withField(StandardField.YEAR, "2007")
                                .withField(StandardField.AUTHOR, "Michael Macht and Jochen Mueller")
                                .withField(StandardField.DOI, "10.1016/j.appet.2007.05.004")
                                .withField(StandardField.URL, "https://example.org/chocolate")
                                .withField(StandardField.ABSTRACT, "Mood"),
                        """
                                {"title": "Chocolate", "year": 2007, "abstract": "Mood", "url": "https://example.org/chocolate",
                                 "authors": [{"name": "Michael Macht"}, {"name": null}, {"name": "Jochen Mueller"}],
                                 "publicationTypes": ["JournalArticle"],
                                 "externalIds": {"ArXiv": "1234.5678", "DOI": "10.1016/j.appet.2007.05.004"}}"""
                ),
                Arguments.of(
                        new BibEntry(StandardEntryType.Misc)
                                .withField(StandardField.DOI, "10.48550/arXiv.1234.5678"),
                        """
                                {"externalIds": {"DOI": null, "ArXiv": "1234.5678"}}"""
                )
        );
    }

    @ParameterizedTest
    @MethodSource
    void toBibEntry(BibEntry expected, String json) {
        assertEquals(expected, GSON.fromJson(json, PaperDetails.class).toBibEntry());
    }

    @Test
    void citationsAreEmptyIfTheApiSendsNoList() {
        assertEquals(List.of(), GSON.fromJson("{\"data\": null}", CitationsResponse.class).getData());
    }
}
