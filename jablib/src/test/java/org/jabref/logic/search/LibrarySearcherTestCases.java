package org.jabref.logic.search;

import java.util.EnumSet;
import java.util.List;
import java.util.stream.Stream;

import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.FieldProperty;
import org.jabref.model.entry.field.SpecialField;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.field.UnknownField;
import org.jabref.model.entry.types.StandardEntryType;
import org.jabref.model.search.SearchFlags;
import org.jabref.model.search.query.SearchQuery;

import org.junit.jupiter.params.provider.Arguments;

/// Shared search test cases that every [LibrarySearcher] implementation must satisfy.
///
/// Cases here must be implementation-agnostic: they may not depend on Lucene-indexed
/// fulltext or Postgres-specific behavior. Implementation-specific cases (e.g., FULLTEXT)
/// belong in the per-implementation test class.
public final class LibrarySearcherTestCases {

    public static final BibEntry EMPTY_ENTRY = new BibEntry();

    public static final BibEntry ARTICLE_HARRER = new BibEntry(StandardEntryType.Article)
            .withCitationKey("harrer")
            .withField(StandardField.AUTHOR, "harrer");

    public static final BibEntry INCOLLECTION_TONHO = new BibEntry(StandardEntryType.InCollection)
            .withCitationKey("tonho")
            .withField(StandardField.AUTHOR, "tonho");

    public static final BibEntry TITLE_SENTENCE_CASED = new BibEntry(StandardEntryType.Misc)
            .withCitationKey("title-sentence-cased")
            .withField(StandardField.TITLE, "Title Sentence Cased");

    public static final BibEntry TITLE_MIXED_CASED = new BibEntry(StandardEntryType.Misc)
            .withCitationKey("title-mixed-cased")
            .withField(StandardField.TITLE, "TiTle MiXed CaSed");

    public static final BibEntry TITLE_UPPER_CASED = new BibEntry(StandardEntryType.Misc)
            .withCitationKey("title-upper-cased")
            .withField(StandardField.TITLE, "TITLE UPPER CASED");

    public static final BibEntry MARKED_RELEVANT = new BibEntry(StandardEntryType.Misc)
            .withCitationKey("marked-relevant")
            .withField(SpecialField.RELEVANCE, "relevant");

    /// A value typed by hand that contains the value of a special field
    public static final BibEntry TYPED_IRRELEVANT = new BibEntry(StandardEntryType.Misc)
            .withCitationKey("typed-irrelevant")
            .withField(SpecialField.RELEVANCE, "irrelevant");

    public static final BibEntry ENTRY_WITH_DOI = new BibEntry(StandardEntryType.Article)
            .withCitationKey("doi-entry")
            .withField(StandardField.DOI, "10.1000/182");

    public static final BibEntry LATEX_DUESSELDORF = new BibEntry(StandardEntryType.Misc)
            .withCitationKey("latex-duesseldorf")
            .withField(StandardField.ADDRESS, "D{\\\"{u}}sseldorf");

    public static final BibEntry BRACED_DUESSELDORF = new BibEntry(StandardEntryType.Misc)
            .withCitationKey("braced-duesseldorf")
            .withField(StandardField.ADDRESS, "{D}üsseldorf");

    public static final BibEntry UNICODE_DUESSELDORF = new BibEntry(StandardEntryType.Misc)
            .withCitationKey("unicode-duesseldorf")
            .withField(StandardField.ADDRESS, "Düsseldorf");

    private static final String UNICODE_URL = "https://example.org/Düsseldorf";
    private static final String LATEX_URL = "https://example.org/D{\\\"{u}}sseldorf";
    private static final BibEntry ENTRY_WITH_UNICODE_URL = new BibEntry(StandardEntryType.Misc)
            .withField(StandardField.URL, UNICODE_URL);
    private static final BibEntry ENTRY_WITH_CUSTOM_VERBATIM_FIELD = new BibEntry(StandardEntryType.Misc)
            .withField(new UnknownField("custom-url", FieldProperty.VERBATIM), UNICODE_URL);

    private LibrarySearcherTestCases() {
    }

    /// Cases that any [LibrarySearcher] implementation must pass.
    /// Argument tuple: `(expectedMatches, query, libraryEntries)`.
    public static Stream<Arguments> commonSearchCases() {
        return Stream.of(
                // empty library
                Arguments.of(List.of(), new SearchQuery("whatever"), List.of()),
                Arguments.of(List.of(), new SearchQuery("whatever"), List.of(EMPTY_ENTRY)),
                Arguments.of(List.of(), new SearchQuery("whatever"), List.of(EMPTY_ENTRY, ARTICLE_HARRER, INCOLLECTION_TONHO)),

                // invalid search syntax → no matches
                Arguments.of(List.of(), new SearchQuery("author="), List.of(ARTICLE_HARRER)),

                // [utest->req~search.latex-unicode-equivalence~1]
                // LaTeX-encoded characters and brace-protected letters
                Arguments.of(List.of(UNICODE_DUESSELDORF), new SearchQuery("D{\\\"{u}}sseldorf"), List.of(UNICODE_DUESSELDORF)),
                Arguments.of(List.of(UNICODE_DUESSELDORF), new SearchQuery("address=D{\\\"{u}}sseldorf"), List.of(UNICODE_DUESSELDORF)),
                Arguments.of(List.of(UNICODE_DUESSELDORF), new SearchQuery("address==D{\\\"{u}}sseldorf"), List.of(UNICODE_DUESSELDORF)),
                Arguments.of(List.of(), new SearchQuery("address!=D{\\\"{u}}sseldorf"), List.of(UNICODE_DUESSELDORF)),
                Arguments.of(List.of(LATEX_DUESSELDORF), new SearchQuery("Düsseldorf"), List.of(LATEX_DUESSELDORF)),
                Arguments.of(List.of(LATEX_DUESSELDORF), new SearchQuery("address=Düsseldorf"), List.of(LATEX_DUESSELDORF)),
                Arguments.of(List.of(LATEX_DUESSELDORF), new SearchQuery("sseldorf"), List.of(LATEX_DUESSELDORF)),
                Arguments.of(List.of(BRACED_DUESSELDORF), new SearchQuery("Düsseldorf"), List.of(BRACED_DUESSELDORF)),
                Arguments.of(List.of(LATEX_DUESSELDORF), new SearchQuery("address==\"Düsseldorf\""), List.of(LATEX_DUESSELDORF)),
                Arguments.of(List.of(LATEX_DUESSELDORF), new SearchQuery("Düsseldorf", EnumSet.of(SearchFlags.CASE_SENSITIVE)), List.of(LATEX_DUESSELDORF)),
                Arguments.of(List.of(), new SearchQuery("düsseldorf", EnumSet.of(SearchFlags.CASE_SENSITIVE)), List.of(LATEX_DUESSELDORF)),
                Arguments.of(List.of(LATEX_DUESSELDORF), new SearchQuery("D.sseldorf", EnumSet.of(SearchFlags.REGULAR_EXPRESSION)), List.of(LATEX_DUESSELDORF)),

                Arguments.of(List.of(), new SearchQuery("url=" + LATEX_URL), List.of(ENTRY_WITH_UNICODE_URL)),
                Arguments.of(List.of(), new SearchQuery(LATEX_URL), List.of(ENTRY_WITH_UNICODE_URL)),
                Arguments.of(List.of(), new SearchQuery("anyfield==" + LATEX_URL), List.of(ENTRY_WITH_UNICODE_URL)),
                Arguments.of(List.of(ENTRY_WITH_UNICODE_URL), new SearchQuery("any!==" + LATEX_URL), List.of(ENTRY_WITH_UNICODE_URL)),
                Arguments.of(List.of(ENTRY_WITH_UNICODE_URL), new SearchQuery("any!=" + LATEX_URL), List.of(ENTRY_WITH_UNICODE_URL)),
                Arguments.of(List.of(ENTRY_WITH_UNICODE_URL), new SearchQuery("url=" + UNICODE_URL), List.of(ENTRY_WITH_UNICODE_URL)),
                Arguments.of(List.of(ENTRY_WITH_UNICODE_URL), new SearchQuery(UNICODE_URL), List.of(ENTRY_WITH_UNICODE_URL)),
                Arguments.of(List.of(), new SearchQuery("custom-url=" + LATEX_URL), List.of(ENTRY_WITH_CUSTOM_VERBATIM_FIELD)),
                Arguments.of(List.of(), new SearchQuery(LATEX_URL), List.of(ENTRY_WITH_CUSTOM_VERBATIM_FIELD)),

                // unfielded bareword (case-insensitive substring on any field)
                Arguments.of(List.of(ARTICLE_HARRER), new SearchQuery("harrer"), List.of(ARTICLE_HARRER)),
                Arguments.of(List.of(INCOLLECTION_TONHO), new SearchQuery("tonho"), List.of(INCOLLECTION_TONHO)),
                Arguments.of(List.of(INCOLLECTION_TONHO), new SearchQuery("tonho"), List.of(ARTICLE_HARRER, INCOLLECTION_TONHO)),

                // fielded queries
                Arguments.of(List.of(), new SearchQuery("title= harrer"), List.of(ARTICLE_HARRER)),
                Arguments.of(List.of(ARTICLE_HARRER), new SearchQuery("author= harrer"), List.of(ARTICLE_HARRER)),

                // case-insensitive vs case-sensitive contains (=, =!)
                Arguments.of(List.of(TITLE_SENTENCE_CASED, TITLE_MIXED_CASED, TITLE_UPPER_CASED),
                        new SearchQuery("title = Title"),
                        List.of(TITLE_SENTENCE_CASED, TITLE_MIXED_CASED, TITLE_UPPER_CASED)),
                Arguments.of(List.of(TITLE_SENTENCE_CASED),
                        new SearchQuery("title =! Title"),
                        List.of(TITLE_SENTENCE_CASED, TITLE_MIXED_CASED, TITLE_UPPER_CASED)),
                Arguments.of(List.of(),
                        new SearchQuery("title =! TiTLE"),
                        List.of(TITLE_SENTENCE_CASED, TITLE_MIXED_CASED, TITLE_UPPER_CASED)),

                // any-field with case-sensitive contains (any =!)
                Arguments.of(List.of(TITLE_MIXED_CASED),
                        new SearchQuery("any =! TiTle"),
                        List.of(TITLE_SENTENCE_CASED, TITLE_MIXED_CASED, TITLE_UPPER_CASED)),
                Arguments.of(List.of(),
                        new SearchQuery("any =! TiTLE"),
                        List.of(TITLE_SENTENCE_CASED, TITLE_MIXED_CASED, TITLE_UPPER_CASED)),

                // regex on any field
                Arguments.of(List.of(),
                        new SearchQuery("any =~ [Y]"),
                        List.of(TITLE_SENTENCE_CASED, TITLE_MIXED_CASED, TITLE_UPPER_CASED)),

                // special fields, as used by the suggested groups: contains (=) vs. exact (==), negated exact (!==), presence (=~.*)
                Arguments.of(List.of(MARKED_RELEVANT, TYPED_IRRELEVANT),
                        new SearchQuery("relevance = relevant"),
                        List.of(MARKED_RELEVANT, TYPED_IRRELEVANT, ARTICLE_HARRER)),
                Arguments.of(List.of(MARKED_RELEVANT),
                        new SearchQuery("relevance == relevant"),
                        List.of(MARKED_RELEVANT, TYPED_IRRELEVANT, ARTICLE_HARRER)),
                Arguments.of(List.of(TYPED_IRRELEVANT, ARTICLE_HARRER),
                        new SearchQuery("relevance !== relevant"),
                        List.of(MARKED_RELEVANT, TYPED_IRRELEVANT, ARTICLE_HARRER)),
                Arguments.of(List.of(MARKED_RELEVANT, TYPED_IRRELEVANT),
                        new SearchQuery("relevance =~.*"),
                        List.of(MARKED_RELEVANT, TYPED_IRRELEVANT, ARTICLE_HARRER)),
                Arguments.of(List.of(MARKED_RELEVANT, TYPED_IRRELEVANT),
                        new SearchQuery("ranking =~.* OR relevance =~.*"),
                        List.of(MARKED_RELEVANT, TYPED_IRRELEVANT, ARTICLE_HARRER)),
                regexWithLiteralBackslash(),

                // DOI matching (full URLs should find entry by DOI)
                Arguments.of(List.of(ENTRY_WITH_DOI),
                        new SearchQuery("https://doi.org/10.1000/182"),
                        List.of(ENTRY_WITH_DOI, TITLE_SENTENCE_CASED)),
                doiSearchCase("https://doi.org/10.1016/j.jss.2006.05.024", "10.1016/j.jss.2006.05.024"),
                doiSearchCase("https://doi.org/bfrhmx", "https://doi.org/bfrhmx"),
                doiSearchCase("https://doi.org/bfrhmx", "10/bfrhmx"),
                doiSearchCase("https://doi.org/bfr%68mx", "10/bfrhmx"),
                doiSearchCase("https://doi.org/bfr%68mx", "https://doi.org/bfr%68mx"),
                doiSearchCase("https://doi.org/10.1000/foo%5C", "10.1000/foo\\"),
                doiSearchCase("https://doi.org/10.1000/foo%5C", "https://doi.org/10.1000/foo%5C"),
                doiSearchCase("https://doi.org/10.1000/foo(bar)=baz", "10.1000/foo(bar)=baz"),
                doiSearchCase("https://doi.org/10.1000/foo+bar", "10.1000/foo+bar"),
                doiSearchCase("https://doi.org/10.1000/foo%2Bbar", "10.1000/foo+bar"),
                doiSearchCase("https://doi.org/10.1000/foo%2Bbar", "http://dx.doi.org/10.1000/foo%2Bbar"),
                doiSearchCase("https://doi.org/10.1000%2F182", "http://doi.org/10.1000%2F182"),
                doiSearchCase("https://example.org/article/10.1000/182", "https://example.org/article/10.1000/182"),
                Arguments.of(List.of(), new SearchQuery("https://example.org/article/10.1000/182"), List.of(ENTRY_WITH_DOI))
        );
    }

    private static Arguments regexWithLiteralBackslash() {
        BibEntry entry = new BibEntry(StandardEntryType.Article).withField(StandardField.TITLE, "foo\\bar");
        return Arguments.of(List.of(entry), new SearchQuery("\"foo\\\\bar\"", EnumSet.of(SearchFlags.REGULAR_EXPRESSION)), List.of(entry));
    }

    private static Arguments doiSearchCase(String query, String value) {
        BibEntry entry = new BibEntry(StandardEntryType.Article).withField(StandardField.DOI, value);
        return Arguments.of(List.of(entry), new SearchQuery(query), List.of(TITLE_SENTENCE_CASED, entry));
    }
}
