package org.jabref.logic.search;

import java.util.EnumSet;
import java.util.List;
import java.util.Optional;

import org.jabref.logic.search.SearchMatchExplanation.Condition;
import org.jabref.logic.search.inmemory.InMemorySearchBackend;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryPreferences;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.search.SearchFlags;
import org.jabref.model.search.query.SearchQuery;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

@NullMarked
class SearchMatchExplanationTest {
    private final SearchBackend backend = new InMemorySearchBackend(new BibDatabaseContext(), BibEntryPreferences.getDefault());

    // [utest->feat~groups.explain-search-match~1]
    @Test
    void explainsEveryConditionEvenAfterTheFirstFailure() {
        BibEntry entry = new BibEntry().withField(StandardField.GROUPS, "one")
                                       .withField(StandardField.FILE, ":paper.pdf:PDF");
        String expression = "groups!=one AND file!=.pdf AND NOT groups=two";

        assertEquals(Optional.of(new SearchMatchExplanation(expression, false, List.of(
                        new Condition("groups!=one", false),
                        new Condition("file!=.pdf", false),
                        new Condition("NOT groups=two", true)))),
                SearchMatchExplanation.explain(backend, entry, new SearchQuery(expression)));
    }

    @Test
    void preservesQuotedOperatorsAndChecksBothSidesOfAnOr() {
        BibEntry entry = new BibEntry().withField(StandardField.TITLE, "Maps AND Models");
        String expression = "title CONTAINS \"Maps AND Models\" OR NOT (year=2021 OR author=Kim)";

        assertEquals(Optional.of(new SearchMatchExplanation(expression, true, List.of(
                        new Condition("title CONTAINS \"Maps AND Models\"", true),
                        new Condition("NOT (year=2021 OR author=Kim)", true),
                        new Condition("year=2021", false),
                        new Condition("author=Kim", false)))),
                SearchMatchExplanation.explain(backend, entry, new SearchQuery(expression)));
    }

    @Test
    void preservesFlagsAndImplicitConjunctions() {
        BibEntry entry = new BibEntry().withField(StandardField.TITLE, "Data");
        SearchQuery query = new SearchQuery("data D.ta", EnumSet.of(SearchFlags.CASE_SENSITIVE, SearchFlags.REGULAR_EXPRESSION));

        assertEquals(List.of(new Condition("data", false), new Condition("D.ta", true)),
                SearchMatchExplanation.explain(backend, entry, query).orElseThrow().conditions());
    }

    @Test
    void trailingBackslashDoesNotEscapeTheEndOfACondition() {
        BibEntry entry = new BibEntry().withField(StandardField.TITLE, "foo\\");
        SearchQuery query = new SearchQuery("title=foo\\ AND year=2024");

        assertEquals(List.of(new Condition("title=foo\\", true), new Condition("year=2024", false)),
                SearchMatchExplanation.explain(backend, entry, query).orElseThrow().conditions());
    }

    @Test
    void normalizedDoiIsExplainedAsOneUserSuppliedCondition() {
        String link = "https://doi.org/10.1000/abc%2Fdef";
        BibEntry entry = new BibEntry().withField(StandardField.DOI, "10.1000/abc/def");

        assertEquals(Optional.of(new SearchMatchExplanation(link, true, List.of())),
                SearchMatchExplanation.explain(backend, entry, new SearchQuery(link)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"author=Kim", "(author=Kim)", "NOT (author=Lee)"})
    void singleConditionDoesNotRepeatTheOverallResult(String expression) {
        BibEntry entry = new BibEntry().withField(StandardField.AUTHOR, "Kim");
        assertEquals(Optional.of(new SearchMatchExplanation(expression, true, List.of())),
                SearchMatchExplanation.explain(backend, entry, new SearchQuery(expression)));
    }

    @Test
    void parenthesizedComparisonKeepsItsNegation() {
        BibEntry entry = new BibEntry().withField(StandardField.AUTHOR, "Kim").withField(StandardField.YEAR, "2024");
        SearchQuery query = new SearchQuery("NOT (author=Kim) AND year=2024");

        assertEquals(List.of(new Condition("NOT (author=Kim)", false), new Condition("year=2024", true)),
                SearchMatchExplanation.explain(backend, entry, query).orElseThrow().conditions());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "  ", "author=", "year=~\"[\""})
    void invalidOrEmptyExpressionHasNoExplanation(String expression) {
        assertEquals(Optional.empty(), SearchMatchExplanation.explain(backend, new BibEntry(), new SearchQuery(expression)));
    }
}
