package org.jabref.logic.bst;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.jabref.logic.preview.BstPreviewLayout;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.types.StandardEntryType;
import org.jabref.model.entry.types.UnknownEntryType;

import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BstPreviewLayoutTest {

    private final BibDatabaseContext bibDatabaseContext = new BibDatabaseContext();

    @Test
    void generatePreviewForSimpleEntryUsingAbbr() throws URISyntaxException {
        BstPreviewLayout bstPreviewLayout = new BstPreviewLayout(Path.of(BstPreviewLayoutTest.class.getResource("abbrv.bst").toURI()));
        BibEntry entry = new BibEntry().withField(StandardField.AUTHOR, "Oliver Kopp")
                                       .withField(StandardField.TITLE, "Thoughts on Development");
        String preview = bstPreviewLayout.generatePreview(entry, bibDatabaseContext);
        assertHtmlEquals("O.&nbsp;Kopp. Thoughts on development.", preview);
    }

    @Test
    void generatePreviewForEntryWithMathFormulaInTitle() throws URISyntaxException {
        BstPreviewLayout bstPreviewLayout = new BstPreviewLayout(Path.of(BstPreviewLayoutTest.class.getResource("abbrv.bst").toURI()));
        BibEntry entry = new BibEntry(StandardEntryType.Misc)
                .withField(StandardField.AUTHOR, "Jane Doe")
                .withField(StandardField.TITLE, "Characterization of $\\alpha$");
        String preview = bstPreviewLayout.generatePreview(entry, bibDatabaseContext);
        assertHtmlEquals("J.&nbsp;Doe. Characterization of &alpha;.", preview);
    }

    @Test
    void monthMayIsCorrectlyRendered() throws URISyntaxException {
        BstPreviewLayout bstPreviewLayout = new BstPreviewLayout(Path.of(BstPreviewLayoutTest.class.getResource("abbrv.bst").toURI()));
        BibEntry entry = new BibEntry().withField(StandardField.AUTHOR, "Oliver Kopp")
                                       .withField(StandardField.TITLE, "Thoughts on Development")
                                       .withField(StandardField.MONTH, "#May#");
        String preview = bstPreviewLayout.generatePreview(entry, bibDatabaseContext);
        assertHtmlEquals("O.&nbsp;Kopp. Thoughts on development, May.", preview);
    }

    @Test
    void generatePreviewForSliceTheoremPaperUsingAbbr() throws URISyntaxException {
        BstPreviewLayout bstPreviewLayout = new BstPreviewLayout(Path.of(BstPreviewLayoutTest.class.getResource("abbrv.bst").toURI()));
        String preview = bstPreviewLayout.generatePreview(getSliceTheoremPaper(), bibDatabaseContext);
        assertHtmlEquals("T.&nbsp;Diez. Slice theorem for fréchet group actions and covariant symplectic field theory. May 2014.", preview);
    }

    @Test
    void generatePreviewForSliceTheoremPaperUsingIEEE() throws URISyntaxException {
        BstPreviewLayout bstPreviewLayout = new BstPreviewLayout(Path.of(BstPreviewLayoutTest.class.getResource("IEEEtran.bst").toURI()));
        String preview = bstPreviewLayout.generatePreview(getSliceTheoremPaper(), bibDatabaseContext);
        assertHtmlEquals("T.&nbsp;Diez, \"Slice theorem for fréchet group actions and covariant symplectic field theory\" May 2014.", preview);
    }

    @Test
    void mathSymbolsInBracedMathAreConvertedToUnicode() throws URISyntaxException {
        BstPreviewLayout bstPreviewLayout = new BstPreviewLayout(Path.of(BstPreviewLayoutTest.class.getResource("abbrv.bst").toURI()));
        BibEntry entry = new BibEntry().withField(StandardField.AUTHOR, "Oliver Kopp")
                                       .withField(StandardField.TITLE, "{{$\\Sigma$}}{{$\\Delta$}} Modulator");
        String preview = bstPreviewLayout.generatePreview(entry, bibDatabaseContext);
        assertHtmlEquals("O.&nbsp;Kopp. \u03a3\u0394 modulator.", preview);
    }

    // [utest->adr~use-latex-conv-for-bst-previews~1]
    @ParameterizedTest
    @MethodSource
    void generatePreviewConvertsAlternativeMathDelimiters(String style, String title, String expectedPreview) throws URISyntaxException {
        BstPreviewLayout bstPreviewLayout = new BstPreviewLayout(Path.of(BstPreviewLayoutTest.class.getResource(style).toURI()));
        BibEntry entry = new BibEntry().withField(StandardField.AUTHOR, "Oliver Kopp")
                                       .withField(StandardField.TITLE, title);

        String preview = bstPreviewLayout.generatePreview(entry, bibDatabaseContext);

        assertEquals(expectedPreview, Jsoup.parse(preview).body().text());
    }

    private static Stream<Arguments> generatePreviewConvertsAlternativeMathDelimiters() {
        return Stream.of(
                Arguments.of("abbrv.bst", "{{$\\Sigma$}}{{$\\Delta$}} Modulator", "O. Kopp. ΣΔ modulator."),
                Arguments.of("abbrv.bst", "{\\(\\Sigma\\)}{\\(\\Delta\\)} Modulator", "O. Kopp. ΣΔ modulator."),
                Arguments.of("IEEEtran.bst", "{{$\\Sigma$}}{{$\\Delta$}} Modulator", "O. Kopp, \"ΣΔ modulator\""),
                Arguments.of("IEEEtran.bst", "{\\(\\Sigma\\)}{\\(\\Delta\\)} Modulator", "O. Kopp, \"ΣΔ modulator\""));
    }

    @ParameterizedTest
    @ValueSource(strings = {"abbrv.bst", "IEEEtran.bst"})
    void generatePreviewConvertsProtectedSlashedOInAuthor(String style) throws URISyntaxException {
        BstPreviewLayout bstPreviewLayout = new BstPreviewLayout(Path.of(BstPreviewLayoutTest.class.getResource(style).toURI()));
        BibEntry entry = new BibEntry().withField(StandardField.AUTHOR, "{\\O}ie, Gunvor");

        String preview = bstPreviewLayout.generatePreview(entry, bibDatabaseContext);

        assertEquals("G. Øie.", Jsoup.parse(preview).body().text());
    }

    @ParameterizedTest
    @MethodSource
    void generatePreviewKeepsTextAroundUnknownCommands(String title, String expectedPreview) throws URISyntaxException {
        BstPreviewLayout bstPreviewLayout = new BstPreviewLayout(Path.of(BstPreviewLayoutTest.class.getResource("abbrv.bst").toURI()));
        BibEntry entry = new BibEntry().withField(StandardField.AUTHOR, "Oliver Kopp")
                                       .withField(StandardField.TITLE, title);

        String preview = bstPreviewLayout.generatePreview(entry, bibDatabaseContext);

        assertEquals(expectedPreview, Jsoup.parse(preview).body().text());
    }

    private static Stream<Arguments> generatePreviewKeepsTextAroundUnknownCommands() {
        return Stream.of(
                Arguments.of("Before \\unknown after", "O. Kopp. Before unknown after."),
                Arguments.of("Before \\unknown{middle} after", "O. Kopp. Before middle after."),
                Arguments.of("Before \\unknown{} after", "O. Kopp. Before after."));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "<img src=x onerror=alert(1)> \\emph{broken}",
            "<img src=x onerror=alert(1)> \\emph{broken"
    })
    void generatePreviewEscapesMarkupInValidAndMalformedTitles(String title) throws URISyntaxException {
        BstPreviewLayout bstPreviewLayout = new BstPreviewLayout(Path.of(BstPreviewLayoutTest.class.getResource("abbrv.bst").toURI()));
        BibEntry entry = new BibEntry().withField(StandardField.AUTHOR, "Oliver Kopp")
                                       .withField(StandardField.TITLE, title);

        String preview = bstPreviewLayout.generatePreview(entry, bibDatabaseContext);

        assertEquals("O. Kopp. <img src=x onerror=alert(1)> broken.", Jsoup.parse(preview).body().text());
    }

    @ParameterizedTest
    @MethodSource
    void generatePreviewRepairsOnlyUnmatchedGroupingBraces(String title, String expectedText) throws URISyntaxException {
        BstPreviewLayout bstPreviewLayout = new BstPreviewLayout(Path.of(BstPreviewLayoutTest.class.getResource("abbrv.bst").toURI()));
        BibEntry entry = new BibEntry().withField(StandardField.AUTHOR, "Oliver Kopp")
                                       .withField(StandardField.TITLE, title);
        var originalFields = Map.copyOf(entry.getFieldMap());

        String preview = bstPreviewLayout.generatePreview(entry, bibDatabaseContext);

        assertEquals(expectedText, Jsoup.parse(preview).body().text());
        assertEquals(originalFields, entry.getFieldMap());
    }

    private static Stream<Arguments> generatePreviewRepairsOnlyUnmatchedGroupingBraces() {
        return Stream.of(
                Arguments.of("A \\alpha{ particles", "O. Kopp. A α particles."),
                Arguments.of("A \\alpha}beta", "O. Kopp. A αbeta."),
                Arguments.of("Literal \\{braces\\}", "O. Kopp. Literal {braces}."),
                Arguments.of("An extra} closing", "O. Kopp. An extra closing."),
                Arguments.of("An {unclosed group", "O. Kopp. An unclosed group."));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "\\hskip 1em plus 0.5em minus 0.4em\\relax",
            "\\hskip 1em\\relax",
            "\\hskip -.5pt plus 2em minus .4mm\\relax",
            "\\hskip +1.5cm minus 0.2cm\\relax"
    })
    void generatePreviewConsumesCompleteSpacingDirectiveWithoutLosingPublisher(String glue, @TempDir Path tempDir) throws IOException {
        Path bst = tempDir.resolve("publisher.bst");
        Files.writeString(bst, """
                ENTRY { title } {} {}
                FUNCTION { output.entry } {
                  "\\bibitem{key}" write$ newline$
                  title write$ newline$
                }
                READ
                ITERATE { output.entry }
                """);
        BibEntry entry = new BibEntry().withField(StandardField.TITLE, "Before" + glue + " {{IEEE}} after");

        String preview = new BstPreviewLayout(bst).generatePreview(entry, bibDatabaseContext);

        assertEquals("Before IEEE after", Jsoup.parse(preview).body().text());
    }

    @Test
    void generatePreviewForOriginalSigmaDeltaIssueUsingIEEE() throws URISyntaxException {
        BstPreviewLayout bstPreviewLayout = new BstPreviewLayout(Path.of(BstPreviewLayoutTest.class.getResource("IEEEtran.bst").toURI()));
        BibEntry entry = new BibEntry(StandardEntryType.InProceedings)
                .withCitationKey("Sadeghifar2014")
                .withField(StandardField.AUTHOR, "Mohammad Reza Sadeghifar and J. Jacob Wikner and Oscar Gustafsson")
                .withField(StandardField.BOOKTITLE, "IEEE International Symposium on Circuits and Systemss, ISCAS 2014, Melbourne, Victoria, Australia, June 1-5, 2014")
                .withField(StandardField.TITLE, "Linear programming design of semi-digital FIR filter and {{$\\Sigma$}}{{$\\Delta$}} modulator for VDSL2 transmitter")
                .withField(StandardField.YEAR, "2014")
                .withField(StandardField.MONTH, "#jun#")
                .withField(StandardField.PAGES, "2465--2468")
                .withField(StandardField.PUBLISHER, "{{IEEE}}")
                .withField(StandardField.DOI, "10.1109/ISCAS.2014.6865672")
                .withField(StandardField.URL, "http://dx.doi.org/10.1109/ISCAS.2014.6865672");

        String preview = bstPreviewLayout.generatePreview(entry, bibDatabaseContext);

        assertEquals("M. R. Sadeghifar, J. J. Wikner, and O. Gustafsson, \"Linear programming design of semi-digital fir filter and ΣΔ modulator for vdsl2 transmitter\" in IEEE International Symposium on Circuits and Systemss, ISCAS 2014, Melbourne, Victoria, Australia, June 1-5, 2014. IEEE, June 2014, pp. 2465–2468. [Online]. Available: http://dx.doi.org/10.1109/ISCAS.2014.6865672",
                Jsoup.parse(preview).body().text());
    }

    @ParameterizedTest
    @MethodSource
    void generatePreviewHandlesInlineFormatting(String title, String expectedPreview) throws URISyntaxException {
        BstPreviewLayout bstPreviewLayout = new BstPreviewLayout(Path.of(BstPreviewLayoutTest.class.getResource("abbrv.bst").toURI()));
        BibEntry entry = new BibEntry().withField(StandardField.AUTHOR, "Oliver Kopp")
                                       .withField(StandardField.TITLE, title);
        String preview = bstPreviewLayout.generatePreview(entry, bibDatabaseContext);
        assertHtmlEquals(expectedPreview, preview);
    }

    private static Stream<Arguments> generatePreviewHandlesInlineFormatting() {
        return Stream.of(

                // Small-caps forms that should be preserved in the preview output
                Arguments.of("\\textsc{L{\\'o}pez}", "O.&nbsp;Kopp. <span style=\"font-variant: small-caps\">L&oacute;pez.</span>"),
                Arguments.of("{\\sc L{\\'o}pez}", "O.&nbsp;Kopp. <span style=\"font-variant: small-caps\">L&oacute;pez.</span>"),
                Arguments.of("\\textsc{Outer \\textsc{inner} text}", "O.&nbsp;Kopp. <span style=\"font-variant: small-caps\">Outer <span style=\"font-variant: small-caps\">inner</span> text.</span>"),

                // Parser edge cases that should still keep the surrounding small-caps span intact
                Arguments.of("\\textsc {L{\\'o}pez}", "O.&nbsp;Kopp. <span style=\"font-variant: small-caps\">L&oacute;pez.</span>"),
                Arguments.of("\\textsc{A\\{B\\}C}", "O.&nbsp;Kopp. <span style=\"font-variant: small-caps\">A{B}C.</span>"),
                Arguments.of("{\\scshape Lopez}", "O.&nbsp;Kopp. <span style=\"font-variant: small-caps\">Lopez.</span>"),

                // After BST brace sanitization, recover supported commands as HTML and close remaining formatting scopes.
                Arguments.of("\\textsc{L{\\'o}pez", "O.&nbsp;Kopp. L&oacute;pez."),
                Arguments.of("{\\sc L{\\'o}pez", "O.&nbsp;Kopp. <span style=\"font-variant: small-caps\">l&oacute;pez.</span>"),

                // Emphasis becomes HTML, not Unicode mathematical italic or bold letters
                // abbrv lowercases titles, as BibTeX does inside {\\em ...}
                Arguments.of("On {\\em Drosophila} genetics", "O.&nbsp;Kopp. On <em>drosophila</em> genetics."),
                Arguments.of("On \\emph{Drosophila} genetics", "O.&nbsp;Kopp. On <em>Drosophila</em> genetics."),
                Arguments.of("On \\textit{Drosophila} genetics", "O.&nbsp;Kopp. On <i>Drosophila</i> genetics."),
                Arguments.of("On \\textbf{Drosophila} genetics", "O.&nbsp;Kopp. On <b>Drosophila</b> genetics."),

                // Superscript and subscript become HTML
                Arguments.of("Proceedings of the 9\\textsuperscript{th} symposium", "O.&nbsp;Kopp. Proceedings of the 9<sup>th</sup> symposium."),
                Arguments.of("{H\\textsubscript{2}O}", "O.&nbsp;Kopp. H<sub>2</sub>O.")
        );
    }

    @Test
    void journalEmphasizedByBstIsRenderedItalic() throws URISyntaxException {
        BstPreviewLayout bstPreviewLayout = new BstPreviewLayout(Path.of(BstPreviewLayoutTest.class.getResource("abbrv.bst").toURI()));
        BibEntry entry = new BibEntry(StandardEntryType.Article)
                .withField(StandardField.AUTHOR, "Karen A. Cooper")
                .withField(StandardField.TITLE, "Cocoa and health: a decade of research")
                .withField(StandardField.JOURNAL, "British Journal of Nutrition")
                .withField(StandardField.YEAR, "2007");
        String preview = bstPreviewLayout.generatePreview(entry, bibDatabaseContext);
        assertHtmlEquals("K.&nbsp;A. Cooper. Cocoa and health: a decade of research. <em>British Journal of Nutrition</em>, 2007.", preview);
    }

    @Test
    void unresolvableBracedMathIsKept() throws URISyntaxException {
        BstPreviewLayout bstPreviewLayout = new BstPreviewLayout(Path.of(BstPreviewLayoutTest.class.getResource("abbrv.bst").toURI()));
        BibEntry entry = new BibEntry().withField(StandardField.AUTHOR, "Oliver Kopp")
                                       .withField(StandardField.TITLE, "{{$\\notacommand$}} Modulator");
        String preview = bstPreviewLayout.generatePreview(entry, bibDatabaseContext);
        assertHtmlEquals("O.&nbsp;Kopp. notacommand modulator.", preview);
    }

    @Test
    void multiLineStylePreambleIsNotShownInPreview(@TempDir Path tempDir) throws IOException {
        Path bst = tempDir.resolve("multiline-preamble.bst");
        Files.writeString(bst, """
                ENTRY { title } {} {}
                FUNCTION { begin.bib } {
                  "\\providecommand{\\MRhref}[2]{%" write$ newline$
                  "  \\href{http://www.ams.org/mathscinet-getitem?mr=#1}{#2}" write$ newline$
                  "}" write$ newline$
                }
                FUNCTION { output.entry } {
                  "\\bibitem{" cite$ * "}" * write$ newline$
                  title write$ newline$
                }
                READ
                EXECUTE { begin.bib }
                ITERATE { output.entry }
                """);
        BstPreviewLayout bstPreviewLayout = new BstPreviewLayout(bst);
        BibEntry entry = new BibEntry().withCitationKey("key")
                                       .withField(StandardField.TITLE, "Thoughts on Development");

        assertHtmlEquals("Thoughts on Development", bstPreviewLayout.generatePreview(entry, bibDatabaseContext));
    }

    @Test
    void bibitemInFieldContentKeepsAuthorInPreview() throws URISyntaxException {
        BstPreviewLayout bstPreviewLayout = new BstPreviewLayout(Path.of(BstPreviewLayoutTest.class.getResource("abbrv.bst").toURI()));
        BibEntry entry = new BibEntry().withField(StandardField.AUTHOR, "Oliver Kopp")
                                       .withField(StandardField.TITLE, "Using \\bibitem{key} in LaTeX");
        String preview = bstPreviewLayout.generatePreview(entry, bibDatabaseContext);
        assertHtmlEquals("O.&nbsp;Kopp. Using in latex.", preview);
    }

    @Test
    void indentedBibitemAfterMultiLinePreambleShowsOnlyEntry(@TempDir Path tempDir) throws IOException {
        Path bst = tempDir.resolve("indented-bibitem.bst");
        Files.writeString(bst, """
                ENTRY { title } {} {}
                FUNCTION { begin.bib } {
                  "\\providecommand{\\MRhref}[2]{%" write$ newline$
                  "  \\href{http://www.ams.org/mathscinet-getitem?mr=#1}{#2}" write$ newline$
                  "}" write$ newline$
                }
                FUNCTION { output.entry } {
                  "  \\bibitem{" cite$ * "}" * write$ newline$
                  title write$ newline$
                }
                READ
                EXECUTE { begin.bib }
                ITERATE { output.entry }
                """);
        BstPreviewLayout bstPreviewLayout = new BstPreviewLayout(bst);
        BibEntry entry = new BibEntry().withCitationKey("key")
                                       .withField(StandardField.TITLE, "Thoughts on Development");

        assertHtmlEquals("Thoughts on Development", bstPreviewLayout.generatePreview(entry, bibDatabaseContext));
    }

    @Test
    void bibitemOnSameLineAsBibliographyOpenerKeepsEntryText(@TempDir Path tempDir) throws IOException {
        Path bst = tempDir.resolve("inline-opener.bst");
        Files.writeString(bst, """
                ENTRY { title } {} {}
                FUNCTION { output.entry } {
                  "\\begin{thebibliography}{1} \\bibitem{" cite$ * "} " * title * write$ newline$
                }
                READ
                ITERATE { output.entry }
                """);
        BstPreviewLayout bstPreviewLayout = new BstPreviewLayout(bst);
        BibEntry entry = new BibEntry().withCitationKey("key")
                                       .withField(StandardField.TITLE, "Thoughts on Development");

        assertHtmlEquals("Thoughts on Development", bstPreviewLayout.generatePreview(entry, bibDatabaseContext));
    }

    @Test
    void setupCommandsOnSameLineAsBibitemKeepItalicEntryText(@TempDir Path tempDir) throws IOException {
        Path bst = tempDir.resolve("inline-setup.bst");
        Files.writeString(bst, """
                ENTRY { title } {} {}
                FUNCTION { output.entry } {
                  "\\begin{thebibliography}{1}\\providecommand{\\foo}[1]{#1}\\bibitem{" cite$ * "} " *
                  "{\\em " * title * "}" * write$ newline$
                  "\\end{thebibliography}" write$ newline$
                }
                READ
                ITERATE { output.entry }
                """);
        BstPreviewLayout bstPreviewLayout = new BstPreviewLayout(bst);
        BibEntry entry = new BibEntry().withCitationKey("key")
                                       .withField(StandardField.TITLE, "Thoughts on Development");

        assertHtmlEquals("<em>Thoughts on Development</em>", bstPreviewLayout.generatePreview(entry, bibDatabaseContext));
    }

    @Test
    void entryTypeUnknownToStyleShowsEmptyPreview() throws URISyntaxException {
        BstPreviewLayout bstPreviewLayout = new BstPreviewLayout(Path.of(BstPreviewLayoutTest.class.getResource("IEEEtran.bst").toURI()));
        BibEntry entry = new BibEntry(new UnknownEntryType("weirdtype"))
                .withCitationKey("key")
                .withField(StandardField.TITLE, "Thoughts on Development");

        assertHtmlEquals("", bstPreviewLayout.generatePreview(entry, bibDatabaseContext));
    }

    @Test
    void unparsableBstShowsPreviewError(@TempDir Path tempDir) throws IOException {
        Path invalidBst = tempDir.resolve("invalid.bst");
        Files.writeString(invalidBst, "}");

        BstPreviewLayout bstPreviewLayout = new BstPreviewLayout(invalidBst);
        String preview = bstPreviewLayout.generatePreview(getSliceTheoremPaper(), bibDatabaseContext);

        assertHtmlEquals("Error parsing file '" + invalidBst.toString() + "'", preview);
    }

    @Test
    void generatePreviewResolvesXDataFields() throws URISyntaxException {
        BstPreviewLayout bstPreviewLayout = new BstPreviewLayout(Path.of(BstPreviewLayoutTest.class.getResource("abbrv.bst").toURI()));
        BibEntry xdata = new BibEntry(new UnknownEntryType("xdata"))
                .withCitationKey("CAT")
                .withField(StandardField.PUBLISHER, "Addison-Wesley")
                .withField(StandardField.ADDRESS, "Reading, MA")
                .withField(StandardField.SERIES, "Computers and Typesetting");
        BibEntry book = new BibEntry(StandardEntryType.Book)
                .withCitationKey("Knuth")
                .withField(StandardField.TITLE, "The {\\TeX} Book")
                .withField(StandardField.YEAR, "1984")
                .withField(StandardField.AUTHOR, "Knuth, Donald E.")
                .withField(StandardField.XDATA, "CAT")
                .withField(StandardField.NUMBER, "1");
        BibDatabaseContext context = new BibDatabaseContext(new BibDatabase(List.of(xdata, book)));

        String preview = bstPreviewLayout.generatePreview(book, context);

        assertHtmlEquals("D.&nbsp;E. Knuth. <em>The TeX Book.</em> Number&nbsp;1 in Computers and Typesetting. Addison-Wesley, Reading, MA, 1984.", preview);
    }

    @Test
    void generatePreviewIgnoresLibraryPreambleWhenResolvingXDataFields() throws URISyntaxException {
        BstPreviewLayout bstPreviewLayout = new BstPreviewLayout(Path.of(BstPreviewLayoutTest.class.getResource("abbrv.bst").toURI()));
        BibEntry xdata = new BibEntry(new UnknownEntryType("xdata"))
                .withCitationKey("CAT")
                .withField(StandardField.PUBLISHER, "Addison-Wesley")
                .withField(StandardField.ADDRESS, "Reading, MA")
                .withField(StandardField.SERIES, "Computers and Typesetting");
        BibEntry book = new BibEntry(StandardEntryType.Book)
                .withCitationKey("Knuth")
                .withField(StandardField.TITLE, "The {\\TeX} Book")
                .withField(StandardField.YEAR, "1984")
                .withField(StandardField.AUTHOR, "Knuth, Donald E.")
                .withField(StandardField.XDATA, "CAT")
                .withField(StandardField.NUMBER, "1");
        BibDatabase database = new BibDatabase(List.of(xdata, book));
        database.setPreamble("Plain text preamble");
        BibDatabaseContext context = new BibDatabaseContext(database);

        String preview = bstPreviewLayout.generatePreview(book, context);

        assertHtmlEquals("D.&nbsp;E. Knuth. <em>The TeX Book.</em> Number&nbsp;1 in Computers and Typesetting. Addison-Wesley, Reading, MA, 1984.", preview);
    }

    private static void assertHtmlEquals(String expected, String actual) {
        assertEquals(normalizePreviewHtml(expected), normalizePreviewHtml(actual));
    }

    private static String normalizePreviewHtml(String html) {
        var body = Jsoup.parseBodyFragment(html).body();
        body.select("span[style=\"font-variant: small-caps\"] > span[style=\"font-variant: small-caps\"]")
                .forEach(element -> element.unwrap());
        return body.html();
    }

    private static BibEntry getSliceTheoremPaper() {
        return new BibEntry(StandardEntryType.Article)
                .withField(StandardField.AUTHOR, "Tobias Diez")
                .withField(StandardField.TITLE, "Slice theorem for Fréchet group actions and covariant symplectic field theory")
                .withField(StandardField.DATE, "2014-05-09")
                .withField(StandardField.ABSTRACT, "A general slice theorem for the action of a Fr\\'echet Lie group on a Fr\\'echet manifolds is established. The Nash-Moser theorem provides the fundamental tool to generalize the result of Palais to this infinite-dimensional setting. The presented slice theorem is illustrated by its application to gauge theories: the action of the gauge transformation group admits smooth slices at every point and thus the gauge orbit space is stratified by Fr\\'echet manifolds. Furthermore, a covariant and symplectic formulation of classical field theory is proposed and extensively discussed. At the root of this novel framework is the incorporation of field degrees of freedom F and spacetime M into the product manifold F * M. The induced bigrading of differential forms is used in order to carry over the usual symplectic theory to this new setting. The examples of the Klein-Gordon field and general Yang-Mills theory illustrate that the presented approach conveniently handles the occurring symmetries.")
                .withField(StandardField.EPRINT, "1405.2249v1")
                .withField(StandardField.FILE, ":http\\://arxiv.org/pdf/1405.2249v1:PDF")
                .withField(StandardField.EPRINTTYPE, "arXiv")
                .withField(StandardField.EPRINTCLASS, "math-ph")
                .withField(StandardField.KEYWORDS, "math-ph, math.DG, math.MP, math.SG, 58B99, 58Z05, 58B25, 22E65, 58D19, 53D20, 53D42");
    }
}
