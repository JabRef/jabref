package org.jabref.logic.importer;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.stream.Stream;

import javax.xml.stream.XMLInputFactory;

import javafx.collections.FXCollections;

import org.jabref.logic.citationkeypattern.CitationKeyPatternPreferences;
import org.jabref.model.util.DummyFileUpdateMonitor;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Answers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

class ImportFormatReaderIntegrationTest {

    private ImportFormatReader reader;

    @BeforeEach
    void setUp() {
        reader = createReader();
    }

    private ImportFormatReader createReader() {
        ImporterPreferences importerPreferences = mock(ImporterPreferences.class, Answers.RETURNS_DEEP_STUBS);
        when(importerPreferences.getCustomImporters()).thenReturn(FXCollections.emptyObservableSet());
        CitationKeyPatternPreferences citationKeyPatternPreferences = mock(CitationKeyPatternPreferences.class);
        when(citationKeyPatternPreferences.getUnwantedCharacters()).thenReturn(CitationKeyPatternPreferences.DEFAULT_UNWANTED_CHARACTERS);
        return new ImportFormatReader(
                importerPreferences,
                mock(ImportFormatPreferences.class, Answers.RETURNS_DEEP_STUBS),
                citationKeyPatternPreferences, new DummyFileUpdateMonitor()
        );
    }

    // [utest->req~import.xml-input-resources~1]
    @ParameterizedTest
    @ValueSource(strings = {XMLInputFactory.SUPPORT_DTD, XMLInputFactory.IS_COALESCING})
    void unsupportedStaxSettingDoesNotBlockOtherImportFormats(String setting) throws ImportException, URISyntaxException {
        XMLInputFactory provider = spy(XMLInputFactory.newFactory());
        doThrow(new IllegalArgumentException("Unsupported setting")).when(provider).setProperty(eq(setting), anyBoolean());
        Path xmlFile = Path.of(ImportFormatReaderIntegrationTest.class.getResource("fileformat/EndnoteXmlImporterTestArticle.xml").toURI());
        Path risFile = Path.of(ImportFormatReaderIntegrationTest.class.getResource("fileformat/RisImporterTest1.ris").toURI());

        try (var factories = mockStatic(XMLInputFactory.class)) {
            factories.when(XMLInputFactory::newFactory).thenReturn(provider);

            ImportFormatReader importReader = createReader();
            factories.clearInvocations();

            ParserResult rejected = importReader.importFromFile("endnote", xmlFile);
            assertTrue(rejected.isInvalid());
            assertEquals("XML parser factory could not be configured", rejected.getErrorMessage());
            assertEquals(1, importReader.importFromFile("ris", risFile).getDatabase().getEntryCount());
            factories.verifyNoInteractions();
        }
    }

    @Test
    void endnoteImportsReuseTheConfiguredStaxFactory() throws ImportException, URISyntaxException {
        Path xmlFile = Path.of(ImportFormatReaderIntegrationTest.class.getResource("fileformat/EndnoteXmlImporterTestArticle.xml").toURI());

        try (var factories = mockStatic(XMLInputFactory.class)) {
            assertEquals(1, reader.importFromFile("endnote", xmlFile).getDatabase().getEntryCount());
            assertEquals(1, reader.importFromFile("endnote", xmlFile).getDatabase().getEntryCount());
            factories.verifyNoInteractions();
        }
    }

    @ParameterizedTest
    @MethodSource("importFormats")
    void importFromFileWithAutoDetection(String resource, String format, int count) throws ImportException, URISyntaxException {
        Path file = Path.of(ImportFormatReaderIntegrationTest.class.getResource(resource).toURI());
        ImportFormatReader.ImportResult importResult = reader.importWithAutoDetection(file);
        assertEquals(count, importResult.parserResult().getDatabase().getEntryCount());
    }

    @ParameterizedTest
    @MethodSource("importFormats")
    void importFromFileWithGivenFormat(String resource, String format, int count) throws ImportException, URISyntaxException {
        Path file = Path.of(ImportFormatReaderIntegrationTest.class.getResource(resource).toURI());
        assertEquals(count, reader.importFromFile(format, file).getDatabase().getEntries().size());
    }

    @ParameterizedTest
    @MethodSource("importFormats")
    void importFromStringWithAutoDetection(String resource, String format, int count) throws URISyntaxException, IOException, ImportException {
        Path file = Path.of(ImportFormatReaderIntegrationTest.class.getResource(resource).toURI());
        String data = Files.readString(file);
        assertEquals(count, reader.importWithAutoDetection(data).parserResult().getDatabase().getEntries().size());
    }

    private static Stream<Object[]> importFormats() {
        Collection<Object[]> result = new ArrayList<>();
        result.add(new Object[] {"fileformat/RisImporterTest1.ris", "ris", 1});
        result.add(new Object[] {"fileformat/IsiImporterTest1.isi", "isi", 1});
        result.add(new Object[] {"fileformat/RepecNepImporterTest2.txt", "repecnep", 1});
        result.add(new Object[] {"fileformat/OvidImporterTest3.txt", "ovid", 1});
        result.add(new Object[] {"fileformat/Endnote.entries.enw", "refer", 5});
        result.add(new Object[] {"fileformat/MsBibImporterTest4.xml", "msbib", 1});
        result.add(new Object[] {"fileformat/DnbMarcXmlDoiRecord.xml", "marcxml", 1});
        result.add(new Object[] {"bibframe/book.rdf", "bibframe", 1});
        result.add(new Object[] {"bibframe/article.rdf", "bibframe", 1});
        result.add(new Object[] {"fileformat/MsBibImporterTest4.bib", "bibtex", 1});
        result.add(new Object[] {"fileformat/refer.bibIX.ref", "refer-bibIX", 4});
        return result.stream();
    }
}
