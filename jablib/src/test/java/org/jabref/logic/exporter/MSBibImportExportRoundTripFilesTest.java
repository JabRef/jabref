package org.jabref.logic.exporter;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.jabref.logic.importer.ImportFormatPreferences;
import org.jabref.logic.importer.fileformat.BibtexImporter;
import org.jabref.logic.importer.fileformat.MsBibImporter;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.util.DummyFileUpdateMonitor;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Answers;
import org.xmlunit.diff.DefaultNodeMatcher;
import org.xmlunit.diff.ElementSelectors;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.xmlunit.matchers.CompareMatcher.isSimilarTo;

@Execution(ExecutionMode.SAME_THREAD)
@ResourceLock("exporter")
public class MSBibImportExportRoundTripFilesTest {

    private static Path resourceDir;
    public BibDatabaseContext databaseContext;
    public Charset charset;
    private Path exportedFile;
    private MSBibExporter exporter;
    private BibtexImporter testImporter;

    static Stream<String> fileNames() throws IOException, URISyntaxException {
        // we have to point it to one existing file, otherwise it will return the default class path
        resourceDir = Path.of(MSBibImportExportRoundTripFilesTest.class.getResource("MsBibImportExportRoundTripTest1.bib").toURI()).getParent();
        try (Stream<Path> stream = Files.list(resourceDir)) {
            return stream.map(n -> n.getFileName().toString())
                         .filter(n -> n.endsWith(".bib"))
                         .filter(n -> n.startsWith("MsBibImportExportRoundTripTest"))
                         // mapping required, because we get "source already consumed or closed" otherwise
                         .toList().stream();
        }
    }

    @BeforeEach
    void setUp(@TempDir Path testFolder) throws IOException {
        databaseContext = new BibDatabaseContext();
        charset = StandardCharsets.UTF_8;
        exporter = new MSBibExporter();
        Path path = testFolder.resolve("ARandomlyNamedFile.tmp");
        exportedFile = Files.createFile(path);

        ImportFormatPreferences importPrefs = mock(ImportFormatPreferences.class, Answers.RETURNS_DEEP_STUBS);
        when(importPrefs.bibEntryPreferences().getKeywordSeparator()).thenReturn(',');
        testImporter = new BibtexImporter(importPrefs, new DummyFileUpdateMonitor());
    }

    @ParameterizedTest(name = "{index} file={0}")
    @MethodSource("fileNames")
    void importThenExportProducesExpectedMsBibXml(String filename) throws IOException, SaveException {
        String xmlFileName = filename.replace(".bib", ".xml");
        Path expectedFile = resourceDir.resolve(xmlFileName);
        Path importFile = resourceDir.resolve(filename);

        BibDatabaseContext contextFromImport = testImporter.importDatabase(importFile).getDatabaseContext();
        List<BibEntry> entries = contextFromImport.getEntries();

        contextFromImport.getDatabase().getStringValues().forEach(this.databaseContext.getDatabase()::addString);
        exporter.export(databaseContext, exportedFile, entries);

        String expected = String.join("\n", Files.readAllLines(expectedFile));
        String actual = String.join("\n", Files.readAllLines(exportedFile));

        // The order of the XML elements changes from Windows to Travis environment somehow
        // The order does not really matter, so we ignore it.
        // Source: https://stackoverflow.com/a/16540679/873282
        assertThat(expected, isSimilarTo(actual)
                .ignoreWhitespace()
                .normalizeWhitespace()
                .withNodeMatcher(new DefaultNodeMatcher(ElementSelectors.byNameAndText)));
    }

    /// Compares the names only, because the format does not keep all other data, such as the original entry type.
    @ParameterizedTest(name = "{index} file={0}")
    @MethodSource("fileNames")
    void namesSurviveExportAndReimport(String filename) throws IOException, SaveException {
        BibDatabaseContext contextFromImport = testImporter.importDatabase(resourceDir.resolve(filename)).getDatabaseContext();
        exporter.export(contextFromImport, exportedFile, contextFromImport.getEntries());
        String firstExport = Files.readString(exportedFile);

        BibDatabaseContext reimported = new MsBibImporter().importDatabase(exportedFile).getDatabaseContext();
        exporter.export(reimported, exportedFile, reimported.getEntries());

        assertThat(Files.readString(exportedFile), isSimilarTo(firstExport)
                .ignoreWhitespace()
                .normalizeWhitespace()
                .withNodeFilter(node -> !"Source".equals(node.getParentNode().getLocalName()) || "Author".equals(node.getLocalName()))
                .withNodeMatcher(new DefaultNodeMatcher(ElementSelectors.byNameAndText)));
    }
}
