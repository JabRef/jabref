package org.jabref.logic.xmp;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import javax.xml.transform.TransformerException;

import org.jabref.logic.importer.ImportFormatPreferences;
import org.jabref.logic.importer.fileformat.BibtexImporter;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.LinkedFile;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.types.StandardEntryType;
import org.jabref.model.schema.DublinCoreSchemaCustom;
import org.jabref.model.util.DummyFileUpdateMonitor;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDMetadata;
import org.apache.xmpbox.XMPMetadata;
import org.apache.xmpbox.schema.DublinCoreSchema;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.mockito.Answers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@Execution(ExecutionMode.SAME_THREAD)
class XmpUtilReaderTest {

    private XmpPreferences xmpPreferences;
    private BibtexImporter bibtexImporter;
    private final XmpUtilReader xmpUtilReader = new XmpUtilReader();

    @BeforeEach
    void setUp() {
        xmpPreferences = mock(XmpPreferences.class);

        // The test code assumes privacy filters to be off
        when(xmpPreferences.shouldUseXmpPrivacyFilter()).thenReturn(false);

        when(xmpPreferences.getKeywordSeparator()).thenReturn(',');

        ImportFormatPreferences importPrefs = mock(ImportFormatPreferences.class, Answers.RETURNS_DEEP_STUBS);
        when(importPrefs.bibEntryPreferences().getKeywordSeparator()).thenReturn(',');
        bibtexImporter = new BibtexImporter(importPrefs, new DummyFileUpdateMonitor());
    }

    @Test
    void readArticleDublinCoreReadRawXmp() throws IOException, URISyntaxException {
        Path path = Path.of(XmpUtilShared.class.getResource("article_dublinCore_without_day.pdf").toURI());
        List<XMPMetadata> meta = xmpUtilReader.readRawXmp(path);

        DublinCoreSchema dcSchema = DublinCoreSchemaCustom.copyDublinCoreSchema(meta.getFirst().getDublinCoreSchema());
        DublinCoreExtractor dcExtractor = new DublinCoreExtractor(dcSchema, xmpPreferences, new BibEntry());
        Optional<BibEntry> entry = dcExtractor.extractBibtexEntry();

        Path bibFile = Path.of(XmpUtilShared.class.getResource("article_dublinCore_without_day.bib").toURI());
        List<BibEntry> expected = bibtexImporter.importDatabase(bibFile).getDatabase().getEntries();

        assertEquals(expected, List.of(entry.get()));
    }

    @Test
    void readArticleDublinCoreReadXmp() throws IOException, URISyntaxException {
        Path pathPdf = Path.of(XmpUtilShared.class.getResource("article_dublinCore.pdf").toURI());
        List<BibEntry> entries = xmpUtilReader.readXmp(pathPdf, xmpPreferences);

        Path bibFile = Path.of(XmpUtilShared.class.getResource("article_dublinCore.bib").toURI());
        List<BibEntry> expected = bibtexImporter.importDatabase(bibFile).getDatabase().getEntries();
        expected.forEach(bibEntry -> bibEntry.setFiles(Arrays.asList(
                new LinkedFile("", Path.of("paper.pdf"), "PDF"),
                new LinkedFile("", pathPdf.toAbsolutePath(), "PDF"))
        ));

        assertEquals(expected, entries);
    }

    @Test
    void readArticleDublinCoreReadXmpPartialDate() throws IOException, URISyntaxException {
        Path pathPdf = Path.of(XmpUtilShared.class.getResource("article_dublinCore_partial_date.pdf").toURI());
        List<BibEntry> entries = xmpUtilReader.readXmp(pathPdf, xmpPreferences);

        Path bibFile = Path.of(XmpUtilShared.class.getResource("article_dublinCore_partial_date.bib").toURI());
        List<BibEntry> expected = bibtexImporter.importDatabase(bibFile).getDatabase().getEntries();
        expected.forEach(bibEntry -> bibEntry.setFiles(List.of(
                new LinkedFile("", pathPdf.toAbsolutePath(), "PDF"))
        ));

        assertEquals(expected, entries);
    }

    @Test
    void readEmptyMetadata() throws IOException, URISyntaxException {
        List<BibEntry> entries = xmpUtilReader.readXmp(Path.of(XmpUtilShared.class.getResource("empty_metadata.pdf").toURI()), xmpPreferences);
        assertEquals(List.of(), entries);
    }

    /// Test non XMP metadata. Metadata are included in the PDInformation
    @Test
    void readPDMetadataNonXmp() throws IOException, URISyntaxException {
        Path pathPdf = Path.of(XmpUtilShared.class.getResource("PD_metadata.pdf").toURI());
        List<BibEntry> entries = xmpUtilReader.readXmp(pathPdf, xmpPreferences);

        Path bibFile = Path.of(XmpUtilShared.class.getResource("PD_metadata.bib").toURI());
        List<BibEntry> expected = bibtexImporter.importDatabase(bibFile).getDatabase().getEntries();

        expected.forEach(bibEntry -> bibEntry.setFiles(List.of(
                new LinkedFile("", pathPdf.toAbsolutePath(), "PDF"))
        ));

        assertEquals(expected, entries);
    }

    /// Tests an pdf file with metadata which has no description section.
    @Test
    void readNoDescriptionMetadata() throws IOException, URISyntaxException {
        List<BibEntry> entries = xmpUtilReader.readXmp(Path.of(XmpUtilShared.class.getResource("no_description_metadata.pdf").toURI()), xmpPreferences);
        assertEquals(List.of(), entries);
    }

    // [utest->req~import.pdf.xmp-url-from-rdf-resource~1]
    @Test
    void readXmpReadsUrlFromRelationResource() throws IOException {
        String xmp = """
                <?xpacket begin="" id="W5M0MpCehiHzreSzNTczkc9d"?>
                <x:xmpmeta xmlns:x="adobe:ns:meta/">
                  <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
                    <rdf:Description xmlns:dc="http://purl.org/dc/elements/1.1/" rdf:about="">
                      <dc:title>
                        <rdf:Alt>
                          <rdf:li xml:lang="x-default">Markdown Architectural Decision Records</rdf:li>
                        </rdf:Alt>
                      </dc:title>
                      <dc:relation>
                        <rdf:Bag>
                          <rdf:li rdf:resource="https://adr.github.io/madr/"/>
                        </rdf:Bag>
                      </dc:relation>
                    </rdf:Description>
                  </rdf:RDF>
                </x:xmpmeta>
                <?xpacket end="w"?>
                """;
        Path pathPdf = Path.of("madr.pdf");
        List<BibEntry> entries;
        try (PDDocument document = new PDDocument()) {
            document.getDocumentCatalog().setMetadata(new PDMetadata(document, new ByteArrayInputStream(xmp.getBytes(StandardCharsets.UTF_8))));
            entries = xmpUtilReader.readXmp(pathPdf, document, xmpPreferences);
        }

        BibEntry expected = new BibEntry()
                .withField(StandardField.TITLE, "Markdown Architectural Decision Records")
                .withField(StandardField.URL, "https://adr.github.io/madr/")
                .withFiles(List.of(new LinkedFile("", pathPdf, "PDF")));
        assertEquals(List.of(expected), entries);
    }

    @Test
    void readXmpKeepsDublinCoreTypeWhenDocumentInformationHasMoreFields(@TempDir Path tempDir) throws IOException, TransformerException {
        Path dublinCorePdf = tempDir.resolve("dublin-core.pdf");
        Path pdf = tempDir.resolve("subset.pdf");
        try (PDDocument document = new PDDocument()) {
            document.addPage(new PDPage());
            document.save(dublinCorePdf.toFile());
        }
        // Dublin Core: type article and title "A"
        new XmpUtilWriter(xmpPreferences).writeXmp(dublinCorePdf, new BibEntry(StandardEntryType.Article).withField(StandardField.TITLE, "{A}"), new BibDatabase());
        // Document information without explicit type: LaTeX title "{A}" and an additional author
        try (PDDocument document = Loader.loadPDF(dublinCorePdf.toFile())) {
            PDDocumentInformation documentInformation = document.getDocumentInformation();
            documentInformation.setCustomMetadataValue("bibtex/entrytype", null);
            documentInformation.setTitle("{A}");
            documentInformation.setAuthor("Smith");
            document.save(pdf.toFile());
        }

        List<BibEntry> entries = xmpUtilReader.readXmp(pdf, xmpPreferences);

        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withField(StandardField.TITLE, "{A}")
                .withField(StandardField.AUTHOR, "Smith")
                .withFiles(List.of(new LinkedFile("", pdf, "PDF")));
        assertEquals(List.of(expected), entries);
    }
}
