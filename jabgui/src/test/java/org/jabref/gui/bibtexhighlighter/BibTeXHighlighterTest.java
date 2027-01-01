package org.jabref.gui.bibtexhighlighter;

import java.io.IOException;
import java.io.StringWriter;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import org.jabref.gui.StateManager;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.search.Highlighter;
import org.jabref.gui.search.SearchType;
import org.jabref.logic.bibtex.BibEntryWriter;
import org.jabref.logic.bibtex.FieldPreferences;
import org.jabref.logic.bibtex.FieldWriter;
import org.jabref.logic.exporter.BibWriter;
import org.jabref.logic.search.SearchPreferences;
import org.jabref.logic.util.OptionalObjectProperty;
import org.jabref.model.database.BibDatabaseMode;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryTypesManager;
import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.search.query.SearchQuery;
import org.jabref.model.util.Range;

import com.airhacks.afterburner.injection.Injector;
import io.github.kusoroadeolu.veneer.BibTeXSyntaxHighlighter;
import jfx.incubator.scene.control.richtext.TextPos;
import jfx.incubator.scene.control.richtext.model.CodeTextModel;
import jfx.incubator.scene.control.richtext.model.RichParagraph;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BibTeXHighlighterTest {

    private StateManager stateManager;
    private BibTeXSyntaxHighlighter syntaxHighlighter;
    private BibTeXHighlighter highlighter;
    private CodeTextModel model;

    @BeforeEach
    void setUp() {
        SearchPreferences searchPreferences = mock(SearchPreferences.class);
        when(searchPreferences.shouldUsePostgresSearch()).thenReturn(false);

        GuiPreferences preferences = mock(GuiPreferences.class);
        when(preferences.getSearchPreferences()).thenReturn(searchPreferences);

        Injector.setModelOrService(GuiPreferences.class, preferences);

        stateManager = mock(StateManager.class);
        syntaxHighlighter = mock(BibTeXSyntaxHighlighter.class);
        model = mock(CodeTextModel.class);

        when(stateManager.activeSearchQuery(SearchType.NORMAL_SEARCH)).thenReturn(OptionalObjectProperty.empty());
        highlighter = new BibTeXHighlighter(stateManager, syntaxHighlighter);
    }

    @AfterEach
    void tearDown() {
        Injector.forgetAll();
    }

    @Test
    void highlightsWholeFieldNamesAfterEmoji() {
        String firstLine = "@Article{🍯🍫🌚,";
        String secondLine = "  author = {Example},";
        String thirdLine = "  title = {Title},";
        when(model.size()).thenReturn(3);
        when(model.getPlainText(0)).thenReturn(firstLine);
        when(model.getPlainText(1)).thenReturn(secondLine);
        when(model.getPlainText(2)).thenReturn(thirdLine);
        highlighter = new BibTeXHighlighter(stateManager, new BibTeXSyntaxHighlighter());

        RichParagraph author = highlighter.createRichParagraph(model, 1);
        RichParagraph title = highlighter.createRichParagraph(model, 2);

        assertEquals(List.of("  ", "author", " = ", "{Example}", ","),
                IntStream.range(0, author.getSegmentCount()).mapToObj(index -> author.getSegment(index).getText()).toList());
        assertEquals(List.of("  ", "title", " = ", "{Title}", ","),
                IntStream.range(0, title.getSegmentCount()).mapToObj(index -> title.getSegment(index).getText()).toList());
    }

    @Test
    void createRichParagraphCachesHighlightRegionsWhenTextUnchanged() {
        when(model.size()).thenReturn(2);
        when(model.getPlainText(0)).thenReturn("line1");
        when(model.getPlainText(1)).thenReturn("line2");
        when(syntaxHighlighter.computeHighlightRegions("line1\nline2")).thenReturn(List.of());

        highlighter.createRichParagraph(model, 0);
        highlighter.createRichParagraph(model, 1);

        verify(syntaxHighlighter, times(1)).computeHighlightRegions("line1\nline2");
    }

    @Test
    void createRichParagraphRecomputesRegionsWhenTextChanges() {
        when(model.size()).thenReturn(1);
        when(model.getPlainText(0)).thenReturn("line1");
        when(syntaxHighlighter.computeHighlightRegions("line1")).thenReturn(List.of());

        highlighter.createRichParagraph(model, 0);

        when(model.size()).thenReturn(2);
        when(model.getPlainText(0)).thenReturn("line1");
        when(model.getPlainText(1)).thenReturn("line2");
        when(syntaxHighlighter.computeHighlightRegions("line1\nline2")).thenReturn(List.of());

        highlighter.handleChange(model, null, null, 0, 1, 0);

        highlighter.createRichParagraph(model, 0);

        verify(syntaxHighlighter, times(1)).computeHighlightRegions("line1");
        verify(syntaxHighlighter, times(1)).computeHighlightRegions("line1\nline2");
    }

    @Test
    void createRichParagraphIgnoresStaleParagraphAfterClearingTheModel() {
        when(model.size()).thenReturn(5);
        for (int index = 0; index < 5; index++) {
            when(model.getPlainText(index)).thenReturn("line" + index);
        }
        when(syntaxHighlighter.computeHighlightRegions("line0\nline1\nline2\nline3\nline4")).thenReturn(List.of());

        highlighter.createRichParagraph(model, 4);

        when(model.size()).thenReturn(1);
        when(model.getPlainText(0)).thenReturn("");
        when(model.getPlainText(4)).thenThrow(new AssertionError("Stale paragraph access should be guarded"));
        when(syntaxHighlighter.computeHighlightRegions("")).thenReturn(List.of());
        highlighter.handleChange(model, null, null, 0, 0, 0);

        assertDoesNotThrow(() -> highlighter.createRichParagraph(model, 4));
    }

    // [utest->req~search.unaccented-highlighting~1]
    @Test
    void fieldSearchHighlightsAccentedSourceText() {
        String source = "@Article{key,\n  author = {📚 Ke\u0301pes},\n}";
        loadSource(source, Map.of(StandardField.AUTHOR, valueRange(source, "{📚 Ke\u0301pes}")));
        setSearchQuery("author=Kepes");

        assertEquals(List.of("Ke\u0301pes"), highlightedTextOnLine(1));
    }

    @Test
    void fieldSearchDoesNotHighlightDelimitersOrTrailingComma() {
        String doiLine = "  doi = {10.1000/xyz},";
        List<Range> matches = searchMatchesInDoiLine(doiLine, "doi =~ .,");

        assertEquals(List.of(), matches);
    }

    @Test
    void fieldSearchHighlightsOnlyFieldContent() {
        String doiLine = "  doi = {10.1000/xyz},";
        List<Range> matches = searchMatchesInDoiLine(doiLine, "doi =~ .");

        // 1-based, end inclusive: "10.1000/xyz" starts at index 9 (0-based) and has 11 characters
        assertEquals(11, matches.size());
        assertEquals(new Range(10, 10), matches.getFirst());
        assertEquals(new Range(20, 20), matches.getLast());
    }

    // [utest->req~entry-editor.source-tab.complete-field-highlights~1]
    @Test
    void fieldAnchorsUseTheCompleteMultilineValue() {
        String source = "@Article{key,\n  abstract = {foo\nbar},\n}";
        loadSource(source, Map.of(StandardField.ABSTRACT, valueRange(source, "{foo\nbar}")));
        setSearchQuery("abstract =~ ^foo$");

        assertEquals(List.of(), searchMatchesOnLine(1));
        assertEquals(List.of(), searchMatchesOnLine(2));
    }

    // [utest->req~entry-editor.source-tab.complete-field-highlights~1]
    @Test
    void matchAcrossLinesHighlightsEachVisiblePart() {
        String source = "@Article{key,\n  abstract = {foo\nbar},\n}";
        loadSource(source, Map.of(StandardField.ABSTRACT, valueRange(source, "{foo\nbar}")));
        setSearchQuery("abstract =~ ^foo$");
        assertEquals(List.of(), searchMatchesOnLine(1));

        setSearchQuery("abstract =~ ^foo\\s+bar$");

        assertEquals(List.of(new Range(15, 17)), searchMatchesOnLine(1));
        assertEquals(List.of(new Range(1, 3)), searchMatchesOnLine(2));
    }

    // [utest->req~entry-editor.source-tab.visible-field-highlights~1]
    @Test
    void fieldMatchingWaitsUntilARenderedLineIntersectsTheField() {
        String content = "foo\nbar";
        String value = "{" + content + "}";
        String source = "@Article{key,\n  abstract = " + value + ",\n}";
        loadSource(source, Map.of(StandardField.ABSTRACT, valueRange(source, value)));
        setSearchQuery("abstract =~ .");

        try (var matcher = mockStatic(Highlighter.class, CALLS_REAL_METHODS)) {
            assertEquals(List.of(), searchMatchesOnLine(0));
            assertEquals(List.of(), searchMatchesOnLine(3));
            matcher.verify(() -> Highlighter.findMatchPositions(eq(content), any(Highlighter.InMemoryPattern.class)), never());

            assertEquals(List.of("b", "a", "r"), highlightedTextOnLine(2));
            assertEquals(List.of("f", "o", "o"), highlightedTextOnLine(1));
            matcher.verify(() -> Highlighter.findMatchPositions(eq(content), any(Highlighter.InMemoryPattern.class)), times(1));
        }
    }

    // [utest->req~entry-editor.source-tab.current-field-highlights~1]
    @Test
    void unsavedRenameDoesNotReuseSerializedFieldOffsets() {
        String source = "@Article{key,\n  doi = {10.1000/xyz},\n}";
        loadSource(source, Map.of(StandardField.DOI, valueRange(source, "{10.1000/xyz}")));
        setSearchQuery("doi =~ ^10\\.1000/xyz$");
        assertEquals(List.of(new Range(10, 20)), searchMatchesOnLine(1));

        String edited = source.replace("doi", "url");
        replaceSourceText(edited);

        assertEquals(List.of(), searchMatchesOnLine(1));
        setSearchQuery("10.1000/xyz");
        assertEquals(List.of(new Range(10, 20)), searchMatchesOnLine(1));

        replaceSourceText(source);
        setSearchQuery("doi =~ ^10\\.1000/xyz$");
        assertEquals(List.of(new Range(10, 20)), searchMatchesOnLine(1));

        replaceSourceText(edited);
        setSearchQuery("url =~ ^10\\.1000/xyz$");
        assertEquals(List.of(), searchMatchesOnLine(1));

        highlighter.setSourceFieldPositions(edited, Map.of(StandardField.URL, valueRange(edited, "{10.1000/xyz}")));
        assertEquals(List.of(new Range(10, 20)), searchMatchesOnLine(1));
    }

    // [utest->req~entry-editor.source-tab.field-content-highlights~1]
    @Test
    void joinedMonthHighlightsOnlyTheContentWrittenByTheEntryWriter() throws IOException {
        StringWriter output = new StringWriter();
        BibEntryWriter writer = new BibEntryWriter(new FieldWriter(FieldPreferences.getDefault()), new BibEntryTypesManager());
        writer.write(new BibEntry().withField(StandardField.MONTH, "#jan# - #feb#"),
                new BibWriter(output, "\n"), BibDatabaseMode.BIBTEX, true);
        String source = output.toString();
        loadSource(source, writer.getFieldPositions());
        setSearchQuery("month =~ ^.*$");

        int monthStart = writer.getFieldPositions().get(StandardField.MONTH).start();
        int monthLine = (int) source.substring(0, monthStart).chars().filter(c -> c == '\n').count();
        assertEquals(List.of("jan", " - ", "feb"), highlightedTextOnLine(monthLine));
    }

    @Test
    void joinedLiteralsPreserveLiteralHashAndNestedBraces() {
        String value = "{A#B} # \"{C}D\"";
        String source = "@Article{key,\n  title = " + value + ",\n}";
        loadSource(source, Map.of(StandardField.TITLE, valueRange(source, value)));
        setSearchQuery("title =~ ^.*$");

        assertEquals(List.of("A#B", "{C}D"), highlightedTextOnLine(1));
    }

    private List<Range> searchMatchesInDoiLine(String doiLine, String query) {
        String source = "@Article{key,\n" + doiLine + "\n}";
        loadSource(source, Map.of(StandardField.DOI, valueRange(source, "{10.1000/xyz}")));
        setSearchQuery(query);
        return searchMatchesOnLine(1);
    }

    private void setSearchQuery(String query) {
        when(stateManager.activeSearchQuery(SearchType.NORMAL_SEARCH))
                .thenReturn(OptionalObjectProperty.ofNullable(new SearchQuery(query)));
    }

    private void loadSource(String source, Map<Field, Range> fieldPositions) {
        model = new CodeTextModel();
        highlighter = new BibTeXHighlighter(stateManager, new BibTeXSyntaxHighlighter());
        model.setDecorator(highlighter);
        highlighter.setSourceFieldPositions(source, fieldPositions);
        replaceSourceText(source);
    }

    private void replaceSourceText(String source) {
        model.replace(null, TextPos.ZERO, model.getDocumentEnd(), source);
    }

    private Range valueRange(String source, String value) {
        int start = source.indexOf(value);
        return new Range(start, start + value.length());
    }

    private List<String> highlightedTextOnLine(int index) {
        String text = model.getPlainText(index);
        return searchMatchesOnLine(index).stream()
                                         .map(match -> text.substring(match.start() - 1, match.end()))
                                         .toList();
    }

    private List<Range> searchMatchesOnLine(int index) {
        highlighter.createRichParagraph(model, index);
        int lineStart = 0;
        for (int line = 0; line < index; line++) {
            lineStart += model.getPlainText(line).length() + 1;
        }
        return highlighter.getSearchMatches(model.getPlainText(index), lineStart);
    }
}
