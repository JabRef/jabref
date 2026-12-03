package org.jabref.logic.formatter.bibtexfields;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LatexCleanupFormatterTest {

    private LatexCleanupFormatter formatter;

    @BeforeEach
    void setUp() {
        formatter = new LatexCleanupFormatter();
    }

    @ParameterizedTest
    @CsvSource({
            // General LaTeX cleanup
            "$\\alpha\\beta$, $\\alpha$$\\beta$",
            "{VLSI DSP}, {VLSI} {DSP}",
            "\\textbf{VLSI} {DSP}, \\textbf{VLSI} {DSP}",
            "A ${\\Delta\\Sigma}$ modulator for {FPGA DSP}, A ${\\Delta}$${\\Sigma}$ modulator for {FPGA} {DSP}",

            // Preserve and escape percent signs
            "\\%, %",
            "\\%, \\%",
            "50\\%, 50\\%",
            "\\%\\%, %%",
            "\\\\\\%, \\\\%",
            "\\verb|50%| and 60\\%, \\verb|50%| and 60%",
            "\\url{https://example.org/file%20name}, \\url{https://example.org/file%20name}",
            "\\url|https://example.org/file%20name| and 50\\%, \\url|https://example.org/file%20name| and 50%",
            "\\url{https://example.org/{file}%20name} and 50\\%, \\url{https://example.org/{file}%20name} and 50%"
    })
    void test(String expected, String oldString) {
        assertEquals(expected, formatter.format(oldString));
    }

    @Test
    void preservesPercentSignsBetweenSupplementaryVerbatimDelimiters() {
        String delimiter = Character.toString(0xF0000);
        String verbatim = "\\verb*" + delimiter + "50%" + delimiter;

        assertEquals(verbatim + " and 60\\%", formatter.format(verbatim + " and 60%"));
    }

    @Test
    void preservesPercentSignsInVerbatimEnvironments() {
        assertEquals("\\begin{verbatim}\n50%\n\\end{verbatim}\n60\\%",
                formatter.format("\\begin{verbatim}\n50%\n\\end{verbatim}\n60%"));
    }

    @Test
    void preservesBalancedUrlAfterUnterminatedUrl() {
        assertEquals("\\url{50\\% and \\url{https://example.org/{file}%20name}",
                formatter.format("\\url{50% and \\url{https://example.org/{file}%20name}"));
    }

    @Test
    void preservesPercentSignsInKeysForManualRenaming() {
        String keys = "\\cite{Smith%2020} and \\label{sec%intro} and \\ref{sec\\%intro}";

        assertEquals(keys + " and 50\\%", formatter.format(keys + " and 50%"));
    }

    @Test
    void formatExample() {
        assertEquals("{VLSI DSP}", formatter.format(formatter.getExampleInput()));
    }
}
