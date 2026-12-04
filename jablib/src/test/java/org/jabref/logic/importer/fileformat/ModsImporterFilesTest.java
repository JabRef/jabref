package org.jabref.logic.importer.fileformat;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Stream;

import org.jabref.logic.importer.ImportException;
import org.jabref.logic.importer.ImportFormatPreferences;
import org.jabref.model.entry.Author;
import org.jabref.model.entry.AuthorList;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.field.UnknownField;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Answers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ModsImporterFilesTest {

    private static final String FILE_ENDING = ".xml";
    private ImportFormatPreferences importFormatPreferences;

    private static Stream<String> fileNames() throws IOException {
        Predicate<String> fileName = name -> name.startsWith("MODS") && name.endsWith(FILE_ENDING);
        return ImporterTestEngine.getTestFiles(fileName).stream();
    }

    @BeforeEach
    void setUp() {
        importFormatPreferences = mock(ImportFormatPreferences.class, Answers.RETURNS_DEEP_STUBS);
        when(importFormatPreferences.bibEntryPreferences().getKeywordSeparator()).thenReturn(',');
    }

    @ParameterizedTest
    @MethodSource("fileNames")
    void isRecognizedFormat(String fileName) throws IOException {
        ImporterTestEngine.testIsRecognizedFormat(new ModsImporter(importFormatPreferences), fileName);
    }

    @ParameterizedTest
    @MethodSource("fileNames")
    void importEntries(String fileName) throws ImportException, IOException {
        ImporterTestEngine.testImportEntries(new ModsImporter(importFormatPreferences), fileName, FILE_ENDING);
    }

    @Test
    void importsLegacyNamesAndDeduplicatesEquivalentRoleTerms() throws IOException {
        String xml = """
                <mods xmlns="http://www.loc.gov/mods/v3">
                    <name>
                        <namePart>Doe, John</namePart>
                    </name>
                    <name>
                        <namePart>Sanders, Sandra</namePart>
                        <role>
                            <roleTerm type="code" authority="marcrelator">edt</roleTerm>
                            <roleTerm type="text" authority="marcrelator">Editor</roleTerm>
                        </role>
                        <role>
                            <roleTerm type="code" authority="marcrelator">trl</roleTerm>
                        </role>
                    </name>
                    <name>
                        <namePart>Smith, Jane</namePart>
                        <role>
                            <roleTerm type="code" authority="marcrelator">ill</roleTerm>
                        </role>
                    </name>
                    <name>
                        <namePart>Reed, Robert</namePart>
                        <role><roleTerm type="text" authority="marcrelator">Thesis advisor</roleTerm></role>
                    </name>
                    <name>
                        <namePart>Jones, Alice</namePart>
                        <role><roleTerm type="code" authority="marcrelator">ctb</roleTerm></role>
                    </name>
                    <name>
                        <namePart>Baker, Alex</namePart>
                        <role><roleTerm type="text">Custom credit</roleTerm></role>
                    </name>
                </mods>
                """;
        ModsImporter importer = new ModsImporter(importFormatPreferences);

        BibEntry entry = importer.importDatabase(new BufferedReader(Reader.of(xml))).getDatabase().getEntries().getFirst();

        assertEquals(Optional.of("Doe, John"), entry.getField(StandardField.AUTHOR));
        assertEquals(Optional.of("Sanders, Sandra"), entry.getField(StandardField.EDITOR));
        assertEquals(Optional.of("Sanders, Sandra"), entry.getField(StandardField.TRANSLATOR));
        assertEquals(Optional.of("Smith, Jane"), entry.getField(new UnknownField("illustrator")));
        assertEquals(Optional.of("Reed, Robert"), entry.getField(new UnknownField("thesisadvisor")));
        assertEquals(Optional.of("Jones, Alice and Baker, Alex"), entry.getField(new UnknownField("contributor")));
    }

    @Test
    void importsCorporateNameWithoutTypedDatePart() throws IOException {
        String xml = """
                <mods xmlns="http://www.loc.gov/mods/v3">
                    <name type="corporate">
                        <namePart>Example University</namePart>
                        <namePart>Research Institute</namePart>
                        <namePart type="date">1890-1940</namePart>
                    </name>
                </mods>
                """;
        ModsImporter importer = new ModsImporter(importFormatPreferences);

        BibEntry entry = importer.importDatabase(new BufferedReader(Reader.of(xml))).getDatabase().getEntries().getFirst();

        assertEquals(Optional.of("{Example University. Research Institute}"), entry.getField(StandardField.AUTHOR));
    }

    @Test
    void importsFamilyNameWhenOnlySuffixIsPresent() throws IOException {
        String xml = """
                <mods xmlns="http://www.loc.gov/mods/v3">
                    <name type="personal">
                        <namePart type="family">Smith</namePart>
                        <namePart type="termsOfAddress">Jr.</namePart>
                    </name>
                </mods>
                """;
        ModsImporter importer = new ModsImporter(importFormatPreferences);

        BibEntry entry = importer.importDatabase(new BufferedReader(Reader.of(xml))).getDatabase().getEntries().getFirst();

        String authorField = entry.getField(StandardField.AUTHOR).orElseThrow();
        assertEquals("Smith", authorField);
        Author author = AuthorList.parse(authorField).getAuthor(0);
        assertEquals(Optional.of("Smith"), author.getFamilyName());
        assertEquals(Optional.empty(), author.getNameSuffix());
        assertEquals(Optional.empty(), author.getGivenName());
    }

    @Test
    void rejectsExternalEntities() throws IOException {
        String xmlWithExternalEntity = """
                <!DOCTYPE modsCollection [<!ENTITY entity SYSTEM "file:///not-accessed">]>
                <modsCollection><mods><titleInfo><title>&entity;</title></titleInfo></mods></modsCollection>
                """;
        ModsImporter importer = new ModsImporter(importFormatPreferences);

        assertTrue(importer.importDatabase(new BufferedReader(Reader.of(xmlWithExternalEntity))).isInvalid());
    }
}
