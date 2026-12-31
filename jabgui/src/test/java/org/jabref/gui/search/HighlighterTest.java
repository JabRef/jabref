package org.jabref.gui.search;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.search.SearchFlags;
import org.jabref.model.search.query.SearchQuery;

import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class HighlighterTest {

    // [utest->req~search.unaccented-highlighting~1]
    @Test
    void previewHighlightsTheOriginalAccentedText() {
        var pattern = Highlighter.groupInMemoryPatternsByField(new SearchQuery("Kepes")).get(Optional.empty());
        String html = "<p>📚 Képes &amp; Ke\u0301pes</p>";

        assertEquals(List.of("Képes", "Ke\u0301pes"), Jsoup.parse(Highlighter.highlightInMemoryHtml(html, pattern))
                                                           .select("mark").eachText());
    }

    @Test
    void previewHighlightsTextBeforeAndInsideSiblingElement() {
        var pattern = Highlighter.groupInMemoryPatternsByField(new SearchQuery("Kepes")).get(Optional.empty());
        String html = "<p>Képes <em>and Kepes</em> again: Képes</p>";
        var highlighted = Jsoup.parse(Highlighter.highlightInMemoryHtml(html, pattern));

        assertEquals(List.of("Képes", "Kepes", "Képes"), highlighted.select("mark").eachText());
        assertEquals(List.of("Kepes"), highlighted.select("p > mark + em > mark").eachText());
    }

    @Test
    void previewHighlightsUnicodeCaseInsensitiveMatch() {
        var pattern = Highlighter.groupInMemoryPatternsByField(new SearchQuery("αθηνα")).get(Optional.empty());

        assertEquals(List.of("ΑΘΗΝΑ"), Jsoup.parse(Highlighter.highlightInMemoryHtml("<p>ΑΘΗΝΑ</p>", pattern))
                                            .select("mark").eachText());
    }

    @Test
    void previewDoesNotFoldRegexOrExactTerms() {
        for (String expression : List.of("title=~Kepes", "title==Kepes", "title=!kepes")) {
            var pattern = Highlighter.groupInMemoryPatternsByField(new SearchQuery(expression)).get(Optional.of(StandardField.TITLE));

            assertEquals(List.of(), Highlighter.findMatchPositions("Képes", pattern), expression);
        }
    }

    @Test
    void buildSearchPatternEscapesLiteralSpecialCharacters() {
        SearchQuery searchQuery = new SearchQuery("title = *");

        Map<Optional<Field>, List<String>> groupedTerms = Highlighter.groupTermsByField(searchQuery);

        assertEquals(
                Optional.of("\\*"),
                Highlighter.buildSearchPattern(groupedTerms.get(Optional.of(StandardField.TITLE)))
        );
    }

    @Test
    void invalidRegularExpressionQueryDoesNotProduceHighlightTerms() {
        SearchQuery searchQuery = new SearchQuery("*", EnumSet.of(SearchFlags.REGULAR_EXPRESSION));

        assertEquals(Map.of(), Highlighter.groupTermsByField(searchQuery));
    }

    @Test
    void buildSearchPatternKeepsRegularExpressionTerms() {
        SearchQuery searchQuery = new SearchQuery("title =~ term.*");

        Map<Optional<Field>, List<String>> groupedTerms = Highlighter.groupTermsByField(searchQuery);

        assertEquals(
                Optional.of("term.*"),
                Highlighter.buildSearchPattern(groupedTerms.get(Optional.of(StandardField.TITLE)))
        );
    }
}
