package org.jabref.logic.search.inmemory;

import java.util.List;
import java.util.Set;

import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryPreferences;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.search.query.SearchQuery;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class InMemoryLibrarySearcherTest {

    private final BibEntryPreferences bibEntryPreferences = mock(BibEntryPreferences.class);
    private BibDatabaseContext databaseContext;

    @BeforeEach
    void setUp() {
        when(bibEntryPreferences.getKeywordSeparator()).thenReturn(',');
        databaseContext = new BibDatabaseContext();
    }

    @ParameterizedTest
    @MethodSource("org.jabref.logic.search.LibrarySearcherTestCases#commonSearchCases")
    void commonSearchCases(List<BibEntry> expectedMatches, SearchQuery query, List<BibEntry> entries) {
        for (BibEntry entry : entries) {
            databaseContext.getDatabase().insertEntry(entry);
        }
        List<BibEntry> matches = new InMemoryLibrarySearcher(databaseContext, bibEntryPreferences).getMatches(query);
        assertEquals(Set.copyOf(expectedMatches), Set.copyOf(matches));
    }

    @Test
    void searchesUseEditedFieldAfterCachingDecodedValue() {
        BibEntry entry = new BibEntry().withField(StandardField.TITLE, "{D}üsseldorf");
        databaseContext.getDatabase().insertEntry(entry);
        InMemoryLibrarySearcher searcher = new InMemoryLibrarySearcher(databaseContext, bibEntryPreferences);
        SearchQuery namedQuery = new SearchQuery("title=Düsseldorf");
        SearchQuery anyFieldQuery = new SearchQuery("Düsseldorf");

        assertEquals(List.of(entry), searcher.getMatches(namedQuery));
        assertEquals(List.of(entry), searcher.getMatches(anyFieldQuery));

        entry.setField(StandardField.TITLE, "{K}öln");

        assertEquals(List.of(), searcher.getMatches(namedQuery));
        assertEquals(List.of(), searcher.getMatches(anyFieldQuery));
        assertEquals(List.of(entry), searcher.getMatches(new SearchQuery("title=Köln")));
    }

    @Test
    void keywordSearchDecodesIndividualTokens() {
        BibEntry entry = new BibEntry().withField(StandardField.KEYWORDS, "{D}üsseldorf, {K}öln");
        databaseContext.getDatabase().insertEntry(entry);
        InMemoryLibrarySearcher searcher = new InMemoryLibrarySearcher(databaseContext, bibEntryPreferences);

        assertEquals(List.of(entry), searcher.getMatches(new SearchQuery("anykeyword==Düsseldorf")));
        assertEquals(List.of(entry), searcher.getMatches(new SearchQuery("anykeyword==Köln")));
        assertEquals(List.of(), searcher.getMatches(new SearchQuery("anykeyword==\"Düsseldorf, Köln\"")));
    }

    @Test
    void keywordSearchDecodesQueryWhenKeywordIsAlreadyUnicode() {
        BibEntry entry = new BibEntry().withField(StandardField.KEYWORDS, "Düsseldorf, Köln");
        databaseContext.getDatabase().insertEntry(entry);
        InMemoryLibrarySearcher searcher = new InMemoryLibrarySearcher(databaseContext, bibEntryPreferences);

        assertEquals(List.of(entry), searcher.getMatches(new SearchQuery("anykeyword==D{\\\"{u}}sseldorf")));
    }

    @Test
    void regexSearchFoldsDecodedUnicodeAccordingToCaseMode() {
        BibEntry entry = new BibEntry().withField(StandardField.TITLE, "{\\\"{O}}ln");
        databaseContext.getDatabase().insertEntry(entry);
        InMemoryLibrarySearcher searcher = new InMemoryLibrarySearcher(databaseContext, bibEntryPreferences);

        assertEquals(List.of(entry), searcher.getMatches(new SearchQuery("title=~öln")));
        assertEquals(List.of(), searcher.getMatches(new SearchQuery("title=~!öln")));
        assertEquals(List.of(entry), searcher.getMatches(new SearchQuery("title=~!Öln")));
    }

    @Test
    void nonLatexFieldDoesNotMatchLatexConvertedValue() {
        BibEntry entry = new BibEntry().withField(StandardField.URL, "https://example.com/a\\_b");
        databaseContext.getDatabase().insertEntry(entry);

        List<BibEntry> matches = new InMemoryLibrarySearcher(databaseContext, bibEntryPreferences)
                .getMatches(new SearchQuery("url=a_b"));
        assertEquals(List.of(), matches);
    }

    @Test
    void citationKeyDoesNotMatchLatexConvertedValue() {
        BibEntry entry = new BibEntry().withCitationKey("Smith\\_2020");
        databaseContext.getDatabase().insertEntry(entry);

        List<BibEntry> matches = new InMemoryLibrarySearcher(databaseContext, bibEntryPreferences)
                .getMatches(new SearchQuery("key=Smith_2020"));
        assertEquals(List.of(), matches);
    }

    // [utest->req~search.unaccented-contains~1]
    @Test
    void literalSearchStillMatchesPartOfADecomposedHangulSyllable() {
        BibEntry entry = new BibEntry().withField(StandardField.TITLE, "가");
        databaseContext.getDatabase().insertEntry(entry);

        assertEquals(List.of(entry), new InMemoryLibrarySearcher(databaseContext, bibEntryPreferences)
                .getMatches(new SearchQuery("title=ᄀ")));
    }

    // [utest->req~search.unaccented-contains~1]
    @Test
    void searchWithoutHamzaMatchesArabicTextWithHamza() {
        BibEntry entry = new BibEntry().withField(StandardField.AUTHOR, "أحمد");
        databaseContext.getDatabase().insertEntry(entry);

        assertEquals(List.of(entry), new InMemoryLibrarySearcher(databaseContext, bibEntryPreferences)
                .getMatches(new SearchQuery("author=احمد")));
    }

    // [utest->req~search.unaccented-contains~1]
    @ParameterizedTest
    @CsvSource(textBlock = """
            か, が
            は, ぱ
            かき, かぎ
            かき, か\u3099き
            บน, บิน
            कल, कुल
            """)
    void searchPreservesKanaVoicingAndVowelSigns(String term, String title) {
        BibEntry entry = new BibEntry().withField(StandardField.TITLE, title);
        databaseContext.getDatabase().insertEntry(entry);
        InMemoryLibrarySearcher searcher = new InMemoryLibrarySearcher(databaseContext, bibEntryPreferences);

        assertEquals(List.of(), searcher.getMatches(new SearchQuery("title=" + term)));
    }

    @Test
    void voicedKanaInQueryStillAllowsAccentFolding() {
        BibEntry entry = new BibEntry().withField(StandardField.TITLE, "がé");
        databaseContext.getDatabase().insertEntry(entry);
        InMemoryLibrarySearcher searcher = new InMemoryLibrarySearcher(databaseContext, bibEntryPreferences);

        assertEquals(List.of(entry), searcher.getMatches(new SearchQuery("title=がe")));
    }

    @Test
    void termWithoutAccentsMatchesAccentedText() {
        BibEntry entry = new BibEntry().withField(StandardField.AUTHOR, "Képes");
        databaseContext.getDatabase().insertEntry(entry);
        InMemoryLibrarySearcher searcher = new InMemoryLibrarySearcher(databaseContext, bibEntryPreferences);

        assertEquals(List.of(entry), searcher.getMatches(new SearchQuery("Kepes")));
        assertEquals(List.of(entry), searcher.getMatches(new SearchQuery("author=kepes")));
        assertEquals(List.of(entry), searcher.getMatches(new SearchQuery("Képes")));
        assertEquals(List.of(entry), searcher.getMatches(new SearchQuery("author=!Kepes")));
        assertEquals(List.of(), searcher.getMatches(new SearchQuery("author=!kepes")));
        assertEquals(List.of(), searcher.getMatches(new SearchQuery("author==Kepes")));
        assertEquals(List.of(), searcher.getMatches(new SearchQuery("author=~Kepes")));
    }

    @Test
    void accentedTermDoesNotMatchPlainText() {
        BibEntry entry = new BibEntry().withField(StandardField.AUTHOR, "Kepes");
        databaseContext.getDatabase().insertEntry(entry);
        InMemoryLibrarySearcher searcher = new InMemoryLibrarySearcher(databaseContext, bibEntryPreferences);

        assertEquals(List.of(), searcher.getMatches(new SearchQuery("Képes")));
    }
}
