package org.jabref.logic.exporter;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import org.jabref.logic.importer.fileformat.RisImporter;
import org.jabref.logic.layout.LayoutFormatterPreferences;
import org.jabref.logic.util.StandardFileType;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.LinkedFile;
import org.jabref.model.entry.Month;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.types.IEEETranEntryType;
import org.jabref.model.entry.types.StandardEntryType;
import org.jabref.model.metadata.SaveOrder;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@NullMarked
@Execution(ExecutionMode.SAME_THREAD)
@ResourceLock("exporter")
class TemplateExporterTest {

    private static final byte[] ORIGINAL_CONTENT = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF, 'o', 'l', 'd', '\r', '\n'};

    @TempDir
    Path directory;

    private BibDatabaseContext databaseContext;
    private List<BibEntry> entries;
    private TemplateExporter exporter;
    private Path layoutDirectory;
    private Path output;
    private Path outputDirectory;

    @BeforeEach
    void setUp() throws IOException {
        layoutDirectory = Files.createDirectory(directory.resolve("layouts"));
        outputDirectory = Files.createDirectory(directory.resolve("output"));
        output = outputDirectory.resolve("references.txt");
        entries = List.of(new BibEntry().withField(StandardField.AUTHOR, "Doe, Jane").withField(StandardField.TITLE, "Exported title"));
        databaseContext = new BibDatabaseContext(new BibDatabase(entries));
        exporter = new TemplateExporter("Test", layoutDirectory.resolve("custom.layout").toString(), "txt",
                LayoutFormatterPreferences.getDefault(), SaveOrder.getDefaultSaveOrder());
        exporter.setCustomExport(true);
    }

    // [utest->req~logic.exporter.preserve-output-on-template-failure~1]
    @ParameterizedTest
    @CsvSource(textBlock = """
            true,  false
            true,  true
            false, false
            false, true
            """)
    void missingLayoutDoesNotCommitOutput(boolean existingOutput, boolean writeHeader) throws IOException {
        if (existingOutput) {
            Files.write(output, ORIGINAL_CONTENT);
        }
        if (writeHeader) {
            Files.writeString(layoutDirectory.resolve("custom.begin.layout"), "Partial header\n".repeat(2048));
        }

        IOException exception = assertThrows(IOException.class, () -> exporter.export(databaseContext, output, entries));

        assertEquals("Cannot find layout file: '" + layoutDirectory.resolve("custom.layout") + "'.", exception.getMessage());
        if (existingOutput) {
            assertArrayEquals(ORIGINAL_CONTENT, Files.readAllBytes(output));
        }
        try (Stream<Path> files = Files.list(outputDirectory)) {
            assertEquals(existingOutput ? List.of(output) : List.of(), files.toList());
        }
    }

    // [utest->req~logic.exporter.preserve-output-on-template-failure~1]
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void invalidNameFormatterDoesNotCommitOutput(boolean existingOutput) throws IOException {
        if (existingOutput) {
            Files.write(output, ORIGINAL_CONTENT);
        }
        Files.writeString(layoutDirectory.resolve("custom.begin.layout"), "Partial header\n".repeat(2048));
        Files.writeString(layoutDirectory.resolve("custom.formatters"), "InvalidName: not-a-number@*@{ll}");
        Files.writeString(layoutDirectory.resolve("custom.layout"), "\\format[InvalidName]{\\author}");

        assertThrows(NumberFormatException.class, () -> exporter.export(databaseContext, output, entries));

        if (existingOutput) {
            assertArrayEquals(ORIGINAL_CONTENT, Files.readAllBytes(output));
        }
        try (Stream<Path> files = Files.list(outputDirectory)) {
            assertEquals(existingOutput ? List.of(output) : List.of(), files.toList());
        }
    }

    @ParameterizedTest
    @CsvSource(textBlock = """
            true,  false
            true,  true
            false, false
            false, true
            """)
    void successfulExportCommitsCompleteOutput(boolean existingOutput, boolean optionalLayouts) throws IOException {
        if (existingOutput) {
            Files.write(output, ORIGINAL_CONTENT);
        }
        Files.writeString(layoutDirectory.resolve("custom.layout"), "\\title\n");
        if (optionalLayouts) {
            Files.writeString(layoutDirectory.resolve("custom.begin.layout"), "Header\n");
            Files.writeString(layoutDirectory.resolve("custom.end.layout"), "Footer\n");
        }

        exporter.export(databaseContext, output, entries);

        assertEquals(optionalLayouts ? "Header\nExported title\nFooter\n" : "Exported title\n", Files.readString(output));
        try (Stream<Path> files = Files.list(outputDirectory)) {
            assertEquals(List.of(output), files.toList());
        }
    }

    @Test
    void entryTypeWithoutOwnLayoutUsesDefaultLayout() throws IOException {
        Files.writeString(layoutDirectory.resolve("custom.layout"), "Default: \\title\n");
        Files.writeString(layoutDirectory.resolve("custom.book.layout"), "Book: \\title\n");
        List<BibEntry> mixedEntries = List.of(
                new BibEntry(StandardEntryType.Article).withField(StandardField.TITLE, "First"),
                new BibEntry(StandardEntryType.Book).withField(StandardField.TITLE, "Second"),
                new BibEntry(StandardEntryType.Article).withField(StandardField.TITLE, "Third"));

        exporter.export(new BibDatabaseContext(new BibDatabase(mixedEntries)), output, mixedEntries);

        assertEquals("Default: First\nBook: Second\nDefault: Third\n", Files.readString(output));
    }

    // RIS defines SP and EP as alphanumeric page numbers:
    // https://web.archive.org/web/20100726184637/http://www.refman.com/support/risformat_tags_06.asp
    @ParameterizedTest
    @CsvSource(textBlock = """
            345-350, 345, 350
            ' 345-350', 345, 350
            S12–S18, S12, S18
            App.1-App.3, App.1, App.3
            """)
    void risExportSplitsPageRange(String pages, String firstPage, String lastPage) throws IOException {
        BibEntry article = new BibEntry(StandardEntryType.Article).withField(StandardField.PAGES, pages);

        List<String> pageLines = Files.readAllLines(exportRis(article)).stream()
                                      .filter(line -> line.startsWith("SP  - ") || line.startsWith("EP  - "))
                                      .toList();
        assertEquals(List.of("SP  - " + firstPage, "EP  - " + lastPage), pageLines);
    }

    // [utest->req~ris.secondary-author~1,req~ris.serial-numbers~1,req~ris.pdf-links~1]
    @Test
    void risBookRoundTripPreservesEditorIdentifiersAndPdf() throws IOException {
        List<LinkedFile> files = List.of(new LinkedFile("", "papers/book.pdf", StandardFileType.PDF));
        BibEntry book = new BibEntry(StandardEntryType.Book)
                .withField(StandardField.AUTHOR, "Smith, Jane")
                .withField(StandardField.EDITOR, "Jones, Alice")
                .withField(StandardField.ISBN, "978-0-596-52068-7")
                .withField(StandardField.ISSN, "1537-744X")
                .withFiles(files);

        Path risOutput = exportRis(book);
        List<String> serialNumbers = Files.readAllLines(risOutput).stream()
                                          .filter(line -> line.startsWith("SN  - "))
                                          .toList();
        assertEquals(List.of("SN  - 978-0-596-52068-7", "SN  - 1537-744X"), serialNumbers);
        BibEntry imported = new RisImporter().importDatabase(Files.readString(risOutput)).getDatabase().getEntries().getFirst();
        assertEquals(Optional.of("Smith, Jane"), imported.getField(StandardField.AUTHOR));
        assertEquals(Optional.of("Jones, Alice"), imported.getField(StandardField.EDITOR));
        assertEquals(Optional.of("978-0-596-52068-7"), imported.getField(StandardField.ISBN));
        assertEquals(Optional.of("1537-744X"), imported.getField(StandardField.ISSN));
        assertEquals(files, imported.getFiles());
    }

    // [utest->req~ris.publication-date~1]
    @ParameterizedTest
    @CsvSource(textBlock = """
            2024, , 2024///
            2024, may, 2024/05//
            , may, /05//
            , ,
            """)
    void risExportKeepsDateComponentSeparators(@Nullable String year, @Nullable String month, @Nullable String expected) throws IOException {
        BibEntry article = new BibEntry(StandardEntryType.Article);
        Optional.ofNullable(year).ifPresent(value -> article.withField(StandardField.YEAR, value));
        Optional.ofNullable(month).ifPresent(value -> article.withField(StandardField.MONTH, value));

        List<String> dateLines = Files.readAllLines(exportRis(article)).stream()
                                      .filter(line -> line.startsWith("Y1  - "))
                                      .toList();
        assertEquals(Optional.ofNullable(expected).map(value -> List.of("Y1  - " + value)).orElseGet(List::of), dateLines);
    }

    // [utest->req~ris.patent-assignee~1]
    @Test
    void risPatentRoundTripKeepsAssigneeAndIssuingOrganization() throws IOException {
        BibEntry patent = new BibEntry(IEEETranEntryType.Patent)
                .withField(StandardField.ASSIGNEE, "Example Research")
                .withField(StandardField.ORGANIZATION, "Patent Office");
        Path risOutput = exportRis(patent);

        List<String> patentFields = Files.readAllLines(risOutput).stream()
                                         .filter(line -> line.startsWith("PB  - ") || line.startsWith("A2  - "))
                                         .toList();
        assertEquals(List.of("PB  - Example Research", "A2  - Patent Office"), patentFields);

        BibEntry imported = new RisImporter().importDatabase(Files.readString(risOutput)).getDatabase().getEntries().getFirst();
        assertEquals(Optional.of("Example Research"), imported.getField(StandardField.ASSIGNEE));
        assertEquals(Optional.of("Patent Office"), imported.getField(StandardField.ORGANIZATION));
        assertEquals(Optional.empty(), imported.getField(StandardField.EDITOR));
    }

    // [utest->req~ris.patent-assignee~1]
    @Test
    void risPatentRoundTripKeepsAssigneeBeforeTypeAndRepeatedOrganizations() throws IOException {
        RisImporter importer = new RisImporter();
        BibEntry patent = importer.importDatabase("""
                A2  - First Patent Office
                PB  - Example Research
                TY  - PAT
                A2  - Second Patent Office
                ER  -
                """).getDatabase().getEntries().getFirst();

        BibEntry imported = importer.importDatabase(Files.readString(exportRis(patent))).getDatabase().getEntries().getFirst();

        assertEquals(IEEETranEntryType.Patent, imported.getType());
        assertEquals(Optional.of("Example Research"), imported.getField(StandardField.ASSIGNEE));
        assertEquals(Optional.of("First Patent Office and Second Patent Office"), imported.getField(StandardField.ORGANIZATION));
        assertEquals(Optional.empty(), patent.getField(StandardField.EDITOR));
        assertEquals(Optional.empty(), patent.getField(StandardField.PUBLISHER));
    }

    // [utest->req~ris.pdf-link-export~1]
    @Test
    void risRoundTripKeepsMultiplePdfLinks() throws IOException {
        List<LinkedFile> files = List.of(
                new LinkedFile("", "papers/article.pdf", StandardFileType.PDF),
                new LinkedFile("", "https://example.org/supplement.pdf", StandardFileType.PDF));
        BibEntry article = new BibEntry(StandardEntryType.Article).withFiles(files);

        Path risOutput = exportRis(article);
        List<String> pdfLines = Files.readAllLines(risOutput).stream()
                                     .filter(line -> line.startsWith("L1  - "))
                                     .toList();
        assertEquals(List.of("L1  - papers/article.pdf", "L1  - https://example.org/supplement.pdf"), pdfLines);

        BibEntry imported = new RisImporter().importDatabase(Files.readString(risOutput)).getDatabase().getEntries().getFirst();
        assertEquals(files, imported.getFiles());
    }

    // [utest->req~ris.pdf-link-export~1]
    @ParameterizedTest
    @ValueSource(strings = {"papers/part;1.pdf", "https://example.org/paper;download.pdf"})
    void risRoundTripKeepsSemicolonInSecondPdfLink(String secondLink) throws IOException {
        List<LinkedFile> files = List.of(
                new LinkedFile("", "papers/article.pdf", StandardFileType.PDF),
                new LinkedFile("", secondLink, StandardFileType.PDF));
        String ris = Files.readString(exportRis(new BibEntry(StandardEntryType.Article).withFiles(files)));

        BibEntry imported = new RisImporter().importDatabase(ris).getDatabase().getEntries().getFirst();
        assertEquals(files, imported.getFiles());
    }

    // [utest->req~ris.pdf-link-export~1]
    @ParameterizedTest
    @ValueSource(strings = {"\n", "\r", "\r\n", "\u2028"})
    void risPdfLinkWithLineBreakCannotCreateAnotherRecord(String lineBreak) throws IOException {
        List<LinkedFile> safeFiles = List.of(
                new LinkedFile("", "papers/article.pdf", StandardFileType.PDF),
                new LinkedFile("", "papers/supplement.pdf", StandardFileType.PDF));
        String unsafePath = String.join(lineBreak, "papers/unsafe.pdf", "ER  - ", "TY  - JOUR", "TI  - Injected");
        BibEntry article = new BibEntry(StandardEntryType.Article)
                .withField(StandardField.TITLE, "Original")
                .withFiles(List.of(safeFiles.getFirst(), new LinkedFile("", unsafePath, StandardFileType.PDF), safeFiles.getLast()));

        String ris = Files.readString(exportRis(article));
        assertEquals(List.of("TY  - JOUR"), ris.lines().filter(line -> line.startsWith("TY  - ")).toList());
        List<BibEntry> imported = new RisImporter().importDatabase(ris).getDatabase().getEntries();
        assertEquals(List.of(article.withFiles(safeFiles)), imported);
    }

    // [utest->req~ris.month-only-date~1]
    @Test
    void risRoundTripKeepsMonthWithoutYear() throws IOException {
        BibEntry article = new BibEntry(StandardEntryType.Article).withField(StandardField.MONTH, "may");
        Path risOutput = exportRis(article);

        BibEntry imported = new RisImporter().importDatabase(Files.readString(risOutput)).getDatabase().getEntries().getFirst();
        assertEquals(Optional.of(Month.MAY), imported.getMonth());
        assertEquals(Optional.empty(), imported.getField(StandardField.YEAR));
    }

    private Path exportRis(BibEntry entry) throws IOException {
        TemplateExporter risExporter = new TemplateExporter(
                "RIS", "ris", "ris", "ris", StandardFileType.RIS,
                LayoutFormatterPreferences.getDefault(), SaveOrder.getDefaultSaveOrder(), BlankLineBehaviour.DELETE_BLANKS);
        Path risOutput = outputDirectory.resolve("references.ris");
        List<BibEntry> risEntries = List.of(entry);
        risExporter.export(new BibDatabaseContext(new BibDatabase(risEntries)), risOutput, risEntries);
        return risOutput;
    }

    @Test
    void emptySelectionPreservesExistingOutput() throws IOException {
        Files.write(output, ORIGINAL_CONTENT);

        exporter.export(databaseContext, output, List.of());

        assertArrayEquals(ORIGINAL_CONTENT, Files.readAllBytes(output));
    }
}
