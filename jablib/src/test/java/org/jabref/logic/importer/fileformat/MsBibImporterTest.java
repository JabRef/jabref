package org.jabref.logic.importer.fileformat;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import org.jabref.logic.importer.Importer;
import org.jabref.logic.importer.ParserResult;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.types.StandardEntryType;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MsBibImporterTest {

    Importer importer = new MsBibImporter();

    // [utest->req~import.xml-external-entities~1]
    @Test
    void importRejectsDoctype() throws IOException {
        String xml = """
                <!DOCTYPE Sources [<!ENTITY injected "Unsafe title">]>
                <b:Sources xmlns:b="http://schemas.openxmlformats.org/officeDocument/2006/bibliography">
                  <b:Source><b:Tag>test</b:Tag><b:SourceType>Book</b:SourceType>
                    <b:Title>&injected;</b:Title>
                  </b:Source>
                </b:Sources>
                """;

        assertFalse(importer.isRecognizedFormat(Reader.of(xml)));
        ParserResult result = importer.importDatabase(new BufferedReader(Reader.of(xml)));
        assertTrue(result.isInvalid());
        assertTrue(result.hasWarnings());
        assertEquals(List.of(), result.getDatabase().getEntries());
    }

    @Test
    void importSourceWithoutSourceType() throws IOException {
        String xml = """
                <b:Sources xmlns:b="http://schemas.openxmlformats.org/officeDocument/2006/bibliography">
                  <b:Source><b:Title>Example</b:Title></b:Source>
                </b:Sources>
                """;

        ParserResult result = importer.importDatabase(new BufferedReader(Reader.of(xml)));

        assertEquals(List.of(new BibEntry(StandardEntryType.Misc).withField(StandardField.TITLE, "Example")),
                result.getDatabase().getEntries());
    }

    @Test
    void importSourceWithLanguageTagAsLcid() throws IOException {
        String xml = """
                <b:Sources xmlns:b="http://schemas.openxmlformats.org/officeDocument/2006/bibliography">
                  <b:Source><b:SourceType>Book</b:SourceType><b:Title>Example</b:Title><b:LCID>de-DE</b:LCID></b:Source>
                </b:Sources>
                """;

        ParserResult result = importer.importDatabase(new BufferedReader(Reader.of(xml)));

        assertEquals(List.of(new BibEntry(StandardEntryType.Book)
                        .withField(StandardField.TITLE, "Example")
                        .withField(StandardField.LANGUAGE, "german")),
                result.getDatabase().getEntries());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            Gabriel | José | García Márquez | García Márquez, Gabriel José
            Jan     | ''   | van der Berg   | van der Berg, Jan
            Martin  | ''   | King, Jr.      | King, Jr., Martin
            Johann  | S.   | Bach           | Bach, Johann S.
            ''      | ''   | Plato          | Plato
            Plato   | ''   | ''             | Plato
            ''      | ''   | World Health Organization | {World Health Organization}
            ''      | ''   | Smith, John    | Smith, John
            ''      | ''   | Anna Smith and Paul Miller | Smith, Anna and Miller, Paul
            """)
    void importKeepsNamePartsOfAuthor(String first, String middle, String last, String expectedAuthor) throws IOException {
        String xml = """
                <b:Sources xmlns:b="http://schemas.openxmlformats.org/officeDocument/2006/bibliography">
                  <b:Source><b:SourceType>Book</b:SourceType>
                    <b:Author><b:Author><b:NameList><b:Person>
                      <b:Last>%s</b:Last><b:First>%s</b:First><b:Middle>%s</b:Middle>
                    </b:Person></b:NameList></b:Author></b:Author>
                  </b:Source>
                </b:Sources>
                """.formatted(last, first, middle);

        ParserResult result = importer.importDatabase(new BufferedReader(Reader.of(xml)));

        assertEquals(List.of(new BibEntry(StandardEntryType.Book).withField(StandardField.AUTHOR, expectedAuthor)),
                result.getDatabase().getEntries());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            Berlin      | ''  | ''      | Berlin
            Stroudsburg | PA  | USA     | Stroudsburg, PA, USA
            Berlin      | ''  | Germany | Berlin, Germany
            ''          | PA  | USA     | PA, USA
            ''          | ''  | USA     | USA
            """)
    void importJoinsAddressParts(String city, String state, String country, String expectedLocation) throws IOException {
        String xml = """
                <b:Sources xmlns:b="http://schemas.openxmlformats.org/officeDocument/2006/bibliography">
                  <b:Source><b:SourceType>Book</b:SourceType>
                    <b:City>%s</b:City><b:StateProvince>%s</b:StateProvince><b:CountryRegion>%s</b:CountryRegion>
                  </b:Source>
                </b:Sources>
                """.formatted(city, state, country);

        ParserResult result = importer.importDatabase(new BufferedReader(Reader.of(xml)));

        assertEquals(List.of(new BibEntry(StandardEntryType.Book).withField(StandardField.LOCATION, expectedLocation)),
                result.getDatabase().getEntries());
    }

    @Test
    final void isNotRecognizedFormat() throws IOException, URISyntaxException {
        List<String> notAccepted = Arrays.asList("CopacImporterTest1.txt", "IsiImporterTest1.isi",
                "IsiImporterTestInspec.isi", "emptyFile.xml", "IsiImporterTestWOS.isi");
        for (String s : notAccepted) {
            Path file = Path.of(MsBibImporter.class.getResource(s).toURI());
            assertFalse(importer.isRecognizedFormat(file));
        }
    }

    @Test
    final void importEntriesEmpty() throws IOException, URISyntaxException {
        Path file = Path.of(MsBibImporter.class.getResource("EmptyMsBib_Test.xml").toURI());
        ParserResult result = importer.importDatabase(file);
        assertFalse(result.isInvalid());
        assertEquals(List.of(), result.getDatabase().getEntries());
    }

    @Test
    final void importEntriesNotRecognizedFormat() throws IOException, URISyntaxException {
        Path file = Path.of(MsBibImporter.class.getResource("CopacImporterTest1.txt").toURI());
        List<BibEntry> entries = importer.importDatabase(file).getDatabase().getEntries();
        assertEquals(0, entries.size());
    }

    @Test
    final void getCommandLineId() {
        assertEquals("msbib", importer.getId());
    }
}
