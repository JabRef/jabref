package org.jabref.logic.texparser;

import java.nio.file.Path;
import java.util.List;

import org.jabref.model.texparser.Citation;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LatexCitationKeyUpdaterTest {

    private final LatexCitationKeyUpdater updater =
            new LatexCitationKeyUpdater();

    @Test
    void updatesSingleCitationKey() {
        String line = "\\cite{Smith2020}";
        Citation citation = new Citation(Path.of("test.tex"),
                1, 6, 15, line);

        String result = updater.updateLine(line,
                List.of(citation), "Smith2020", "Smith2024");

        assertEquals("\\cite{Smith2024}", result);
    }

    @Test
    void updatesMultipleOccurrences() {
        String line = "\\cite{Old} and \\cite{Old}";
        List<Citation> citations = List.of(
                new Citation(Path.of("test.tex"), 1, 6, 9, line),
                new Citation(Path.of("test.tex"), 1, 21, 24, line));

        String result = updater.updateLine(line,
                citations, "Old", "NewKey");

        assertEquals("\\cite{NewKey} and \\cite{NewKey}", result);
    }

    @Test
    void ignoresUnrelatedKeys() {
        String line = "\\cite{Other}";
        Citation citation = new Citation(Path.of("test.tex"),
                1, 6, 11, line);

        String result = updater.updateLine(line,
                List.of(citation), "Old", "NewKey");

        assertEquals(line, result);
    }

    @Test
    void ignoresEmptyCitationList() {
        String line = "This is normal text.";

        String result = updater.updateLine(line,
                List.of(), "Old", "NewKey");

        assertEquals(line, result);
    }

    @Test
    void updatesCitationUsingParser() {
        String line = "Reference \\cite{Smith2020}.";

        String result = updater.updateCitationKey(
                line, "Smith2020", "Smith2024");

        assertEquals("Reference \\cite{Smith2024}.", result);
    }

    @Test
    void preservesNormalText() {
        String line = "Smith2020 is a reference.";

        String result = updater.updateCitationKey(
                line, "Smith2020", "Smith2024");

        assertEquals(line, result);
    }

    @Test
    void updatesMultipleCitationCommands() {
        String line = "\\cite{Old} and \\citep{Old}";

        String result = updater.updateCitationKey(
                line, "Old", "NewKey");

        assertEquals("\\cite{NewKey} and \\citep{NewKey}", result);
    }

    @Test
    void ignoresCommentedCitation() {
        String line = "% \\cite{Old}";

        assertEquals(line,
                updater.updateCitationKey(line, "Old", "New"));
    }

    @Test
    void preservesInlineComment() {
        String line = "\\cite{Old} % \\cite{Old}";

        assertEquals("\\cite{New} % \\cite{Old}",
                updater.updateCitationKey(line, "Old", "New"));
    }

    @Test
    void handlesEscapedPercentage() {
        String line = "50\\% of references \\cite{Old}";

        assertEquals("50\\% of references \\cite{New}",
                updater.updateCitationKey(line, "Old", "New"));
    }

    @Test
    void updatesKeyWithLeadingWhitespace() {
        String line = "\\cite{Smith2020, Jones2021}";

        assertEquals("\\cite{Smith2020, Jones2024}",
                updater.updateCitationKey(line, "Jones2021", "Jones2024"));
    }

    @Test
    void preservesSurroundingWhitespace() {
        String line = "\\cite{ Old , Other }";

        assertEquals("\\cite{ New , Other }",
                updater.updateCitationKey(line, "Old", "New"));
    }

    @Test
    void ignoresPartialKeyMatches() {
        String line = "\\cite{Smith20201}";

        assertEquals(line,
                updater.updateCitationKey(line, "Smith2020", "Smith2024"));
    }

    @Test
    void ignoresVerbatimCitation() {
        String line = "\\verb|\\cite{Old}| and \\cite{Old}";

        assertEquals("\\verb|\\cite{Old}| and \\cite{New}",
                updater.updateCitationKey(line, "Old", "New"));
    }

    @Test
    void ignoresEscapedCitationCommand() {
        String line = "\\\\cite{Old}";

        assertEquals(line,
                updater.updateCitationKey(line, "Old", "New"));
    }

    @Test
    void preservesMultilineVerbatimEnvironment() {
        for (String eol : List.of("\n", "\r\n")) {
            String block = "\\begin{verbatim}" + eol
                    + "\\cite{Old}" + eol
                    + "\\end{verbatim}";

            String input = "\\cite{Old}" + eol
                    + block + eol + "\\cite{Old}";

            String expected = "\\cite{New}" + eol
                    + block + eol + "\\cite{New}";

            assertEquals(expected,
                    updater.updateCitationKey(input, "Old", "New"));
        }
    }

    @Test
    void findsCitationAfterVerbatimPercent() {
        String line = "\\verb|%| \\cite{Old} % \\cite{Old}";
        var hits = new DefaultLatexParser().parse(line).getCitationsByKey("Old");
        assertEquals(1, hits.size());
        assertEquals(line.indexOf("Old"), hits.iterator().next().colStart());
        assertEquals("\\verb|%| \\cite{New} % \\cite{Old}", updater.updateCitationKey(line, "Old", "New"));
    }

    @Test
    void preservesMultilineKeyListAndComment() {
        String text = "\\cite{Other, % comment\r\n  Old,\nOld}\r\n";
        assertEquals("\\cite{Other, % comment\r\n  NewKey,\nNewKey}\r\n", updater.updateCitationKey(text, "Old", "NewKey"));
    }

    @Test
    void skipsCodeListingsAndResumesAfterwards() {
        String code = "\\begin{lstlisting}\n\\cite{Old}\n\\end{lstlisting}\n\\begin{minted}{tex}\n\\cite{Old}\n\\end{minted}";
        assertEquals(code + " \\cite{New}", updater.updateCitationKey(code + " \\cite{Old}", "Old", "New"));
    }
}
