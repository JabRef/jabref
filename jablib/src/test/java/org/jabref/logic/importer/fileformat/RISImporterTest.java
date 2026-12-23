package org.jabref.logic.importer.fileformat;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import org.jabref.logic.util.StandardFileType;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.LinkedFile;
import org.jabref.model.entry.Month;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.field.UnknownField;
import org.jabref.model.entry.types.StandardEntryType;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class RISImporterTest {

    private RisImporter importer = new RisImporter();

    @Test
    void ifNotRecognizedFormat() throws IOException, URISyntaxException {
        Path file = Path.of(RISImporterTest.class.getResource("RisImporterCorrupted.ris").toURI());
        assertFalse(importer.isRecognizedFormat(file));
    }

    @Test
    void serialNumberOfABookIsImportedAsIsbn() throws IOException {
        BibEntry entry = importOne("""
                TY  - BOOK
                ED  - Kempf, Ute
                SN  - ISBN 978-3-932869-19-8
                TI  - Gender effects: how women shape tomorrow's technology
                VL  - Band 19
                ER  -
                """);

        assertEquals(StandardEntryType.Book, entry.getType());
        assertEquals(Optional.of("978-3-932869-19-8"), entry.getField(StandardField.ISBN));
        assertEquals(Optional.empty(), entry.getField(StandardField.ISSN));
    }

    @Test
    void serialNumberOfABookChapterIsImportedAsIsbn() throws IOException {
        BibEntry entry = importOne("""
                TY  - CHAP
                SN  - 978-1-4822-5326-9
                TI  - A chapter
                ER  -
                """);

        assertEquals(StandardEntryType.InCollection, entry.getType());
        assertEquals(Optional.of("978-1-4822-5326-9"), entry.getField(StandardField.ISBN));
        assertEquals(Optional.empty(), entry.getField(StandardField.ISSN));
    }

    @ParameterizedTest
    @CsvSource({"BOOK, isbn: 978-3-932869-19-8", "CHAP, IsSn : 978-3-932869-19-8"})
    void serialNumberLabelsAreRemovedFromBooksAndChapters(String risType, String serialNumber) throws IOException {
        BibEntry entry = importOne("""
                TY  - %s
                SN  - %s
                ER  -
                """.formatted(risType, serialNumber));

        assertEquals(Optional.of("978-3-932869-19-8"), entry.getField(StandardField.ISBN));
    }

    @ParameterizedTest
    @CsvSource({"EBOOK, Book", "ECHAP, InCollection"})
    void electronicBooksAndChaptersImportSerialNumberAsIsbn(String risType, StandardEntryType expectedType) throws IOException {
        BibEntry entry = importOne("""
                TY  - %s
                SN  - ISBN: 978-3-932869-19-8
                ER  -
                """.formatted(risType));

        assertEquals(expectedType, entry.getType());
        assertEquals(Optional.of("978-3-932869-19-8"), entry.getField(StandardField.ISBN));
        assertEquals(Optional.empty(), entry.getField(StandardField.ISSN));
    }

    @Test
    void serialNumberIsImportedAsIsbnWhenItComesBeforeTheType() throws IOException {
        BibEntry entry = importOne("""
                SN  - 978-3-932869-19-8
                TY  - BOOK
                TI  - A book
                ER  -
                """);

        assertEquals(Optional.of("978-3-932869-19-8"), entry.getField(StandardField.ISBN));
        assertEquals(Optional.empty(), entry.getField(StandardField.ISSN));
    }

    @ParameterizedTest
    @CsvSource({"JOUR", "MGZN", "CONF", "THES", "RPRT", "GEN"})
    void serialNumberOfOtherEntryTypesStaysIssn(String risType) throws IOException {
        BibEntry entry = importOne("""
                TY  - %s
                SN  - 1537-744X
                TI  - Something
                ER  -
                """.formatted(risType));

        assertEquals(Optional.of("1537-744X"), entry.getField(StandardField.ISSN));
        assertEquals(Optional.empty(), entry.getField(StandardField.ISBN));
    }

    @Test
    void accessionNumberDoesNotOverwriteIssueNumber() throws IOException {
        String ris = """
                TY  - JOUR
                VL  - 28
                IS  - 1
                AN  - 26957754
                ER  -
                """;

        BibEntry entry = importer.importDatabase(new BufferedReader(Reader.of(ris)))
                                 .getDatabase().getEntries().getFirst();

        assertEquals(Optional.of("1"), entry.getField(StandardField.NUMBER));
        assertEquals(Optional.of("26957754"), entry.getField(new UnknownField("accession-num")));
    }

    // [utest->req~ris.secondary-author~1]
    @Test
    void secondaryAuthorsImportAsEditors() throws IOException {
        BibEntry entry = importOne("""
                TY  - BOOK
                AU  - Smith, Jane
                A2  - Jones, Alice
                ED  - Doe, Bob
                ER  -
                """);

        assertEquals(Optional.of("Smith, Jane"), entry.getField(StandardField.AUTHOR));
        assertEquals(Optional.of("Jones, Alice and Doe, Bob"), entry.getField(StandardField.EDITOR));
    }

    // [utest->req~ris.pdf-links~1]
    @Test
    void importsRepeatedAndSemicolonSeparatedPdfLinks() throws IOException {
        BibEntry entry = importOne("""
                TY  - JOUR
                UR  - https://example.org/article
                L1  - https://example.org/Résumé–2024.pdf; https://example.org/supplement.pdf
                L1  - papers/local.pdf
                ER  -
                """);

        assertEquals(List.of(
                new LinkedFile("", "https://example.org/Résumé–2024.pdf", StandardFileType.PDF),
                new LinkedFile("", "https://example.org/supplement.pdf", StandardFileType.PDF),
                new LinkedFile("", "papers/local.pdf", StandardFileType.PDF)), entry.getFiles());
        assertEquals(Optional.of("https://example.org/article"), entry.getField(StandardField.URL));
    }

    // [utest->req~ris.record-terminator~1]
    @Test
    void terminatorInFieldValueDoesNotSplitRecord() throws IOException {
        List<BibEntry> entries = importer.importDatabase("""
                TY  - JOUR
                TI  - LASER  - calibration
                AU  - Smith, Jane
                ER  -
                TY  - JOUR
                TI  - A second article
                ER  -
                """).getDatabase().getEntries();

        assertEquals(List.of(
                new BibEntry(StandardEntryType.Article).withField(StandardField.TITLE, "LASER - calibration").withField(StandardField.AUTHOR, "Smith, Jane"),
                new BibEntry(StandardEntryType.Article).withField(StandardField.TITLE, "A second article")), entries);
    }

    // [utest->req~ris.month-only-date~1]
    @ParameterizedTest
    @CsvSource({
            "Y1  - /05//, PY  - 2020, MAY",
            "PY  - 2020, Y1  - /05//, MAY",
            "Y1  - /05//, PY  - 2020/11//, NOVEMBER"
    })
    void monthOnlyDateDoesNotReplaceYear(String firstTag, String secondTag, Month expected) throws IOException {
        BibEntry entry = importOne("""
                TY  - JOUR
                %s
                %s
                ER  -
                """.formatted(firstTag, secondTag));

        assertEquals(Optional.of("2020"), entry.getField(StandardField.YEAR));
        assertEquals(Optional.of(expected), entry.getMonth());
    }

    // [utest->req~ris.month-only-date~1]
    @ParameterizedTest
    @CsvSource({"Y1  - 2020///, Y2", "Y1  - 2020///, DA", "'', Y2"})
    void ignoresMonthOnlySecondaryDatesAndLowerPriorityDates(String yearTag, String monthTag) throws IOException {
        BibEntry entry = importOne("""
                TY  - JOUR
                TI  - An article
                %s
                %s  - /05//
                ER  -
                """.formatted(yearTag, monthTag));

        assertEquals(yearTag.isEmpty() ? Optional.empty() : Optional.of("2020"), entry.getField(StandardField.YEAR));
        assertEquals(Optional.empty(), entry.getMonth());
    }

    private BibEntry importOne(String ris) throws IOException {
        var entries = importer.importDatabase(ris).getDatabase().getEntries();
        assertEquals(1, entries.size());
        return entries.getFirst();
    }
}
