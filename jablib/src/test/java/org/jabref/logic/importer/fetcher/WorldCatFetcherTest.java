package org.jabref.logic.importer.fetcher;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.jabref.logic.importer.ImporterPreferences;
import org.jabref.logic.importer.ParseException;
import org.jabref.logic.search.query.SearchQueryVisitor;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.types.StandardEntryType;
import org.jabref.model.search.query.BaseQueryNode;
import org.jabref.model.search.query.SearchQuery;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

/// OCLC hands out keys to member libraries only. Thus, there are no tests against the live API.
class WorldCatFetcherTest {

    private final WorldCatFetcher fetcher = new WorldCatFetcher(mock(ImporterPreferences.class));

    @Test
    void parsesSampleResponseOfApiDocumentation() throws Exception {
        BibEntry expected = new BibEntry(StandardEntryType.Book)
                .withField(StandardField.AUTHOR, "Grahame-Smith, Seth and Austen, Jane")
                .withField(StandardField.TITLE, "Pride and prejudice and zombies: the classic regency romance--now with ultraviolent zombie mayhem")
                .withField(StandardField.PUBLISHER, "Quirk Books ; Distributed in North America by Chronicle Books")
                .withField(StandardField.ADDRESS, "Philadelphia, San Francisco")
                .withField(StandardField.YEAR, "2009")
                .withField(StandardField.ISBN, "9781594743344")
                .withField(StandardField.URL, "https://search.worldcat.org/title/311684437");

        try (InputStream stream = WorldCatFetcherTest.class.getResourceAsStream("worldcat-bibs.json")) {
            assertEquals(List.of(expected), fetcher.getParser().parseEntries(stream));
        }
    }

    @Test
    void emptyResponseYieldsNoEntries() throws Exception {
        try (InputStream stream = new ByteArrayInputStream("{\"numberOfRecords\": 0}".getBytes(StandardCharsets.UTF_8))) {
            assertEquals(List.of(), fetcher.getParser().parseEntries(stream));
        }
    }

    @Test
    void chapterIsParsedAsInCollection() throws Exception {
        String response = """
                {"bibRecords": [{"format": {"generalFormat": "ArtChapter", "specificFormat": "Chptr"}}]}
                """;
        try (InputStream stream = new ByteArrayInputStream(response.getBytes(StandardCharsets.UTF_8))) {
            assertEquals(List.of(new BibEntry(StandardEntryType.InCollection)), fetcher.getParser().parseEntries(stream));
        }
    }

    @Test
    void malformedRecordThrowsParseException() {
        ByteArrayInputStream stream = new ByteArrayInputStream("{\"bibRecords\": [42]}".getBytes(StandardCharsets.UTF_8));
        assertThrows(ParseException.class, () -> fetcher.getParser().parseEntries(stream));
    }

    @Test
    void urlContainsFieldedQueryPagingAndYearRange() throws Exception {
        SearchQuery query = new SearchQuery("author=Austen AND title=\"Pride and prejudice\" AND year-range=2000-2010");
        BaseQueryNode queryNode = new SearchQueryVisitor(query.getSearchFlags()).visitStart(query.getContext());
        assertEquals(
                "q=(au:Austen AND ti:\"Pride and prejudice\")&limit=20&offset=40&datePublished=2000-2010",
                URLDecoder.decode(fetcher.getURLForQuery(queryNode, 2).getQuery(), StandardCharsets.UTF_8));
    }
}
