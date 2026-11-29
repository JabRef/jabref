package org.jabref.logic.exporter;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import javafx.beans.property.SimpleObjectProperty;

import org.jabref.logic.FilePreferences;
import org.jabref.logic.journals.JournalAbbreviationLoader;
import org.jabref.logic.layout.LayoutFormatterPreferences;
import org.jabref.logic.layout.format.NameFormatterPreferences;
import org.jabref.logic.preferences.DOIPreferences;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.LinkedFile;
import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.types.StandardEntryType;
import org.jabref.model.groups.AllEntriesGroup;
import org.jabref.model.groups.ExplicitGroup;
import org.jabref.model.groups.GroupHierarchyType;
import org.jabref.model.groups.GroupTreeNode;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@NullMarked
class MarkdownPublicationExporterTest {

    // [utest->feat~export.markdown-publications~1]
    // [utest->req~export.markdown-publications.date-order~1]
    @Test
    void exportsFiveMostRecentPublicationsFirst(@TempDir Path tempDir)
            throws Exception {
        List<BibEntry> entries = List.of(
                publication(2022),
                publication(2020),
                publication(2025),
                publication(2021),
                publication(2024),
                publication(2023)
        );

        Path output = tempDir.resolve("publications.md");

        createExporter().export(
                new BibDatabaseContext(),
                output,
                entries
        );

        assertEquals("""
                ## Recent publications

                * Paper 2025. 2025
                * Paper 2024. 2024
                * Paper 2023. 2023
                * Paper 2022. 2022
                * Paper 2021. 2021

                """, recentSection(output));
    }

    @Test
    void exportsAllAvailablePublicationsWhenFewerThanFive(
            @TempDir Path tempDir) throws Exception {
        Path output = tempDir.resolve("publications.md");

        createExporter().export(
                new BibDatabaseContext(),
                output,
                List.of(publication(2023), publication(2025))
        );

        assertEquals("""
                ## Recent publications

                * Paper 2025. 2025
                * Paper 2023. 2023

                """, recentSection(output));
    }

    // [utest->req~export.markdown-publications.type-headings~1]
    @Test
    void groupsFullListByEntryTypeAndKeepsRecentListFlat(@TempDir Path tempDir) throws Exception {
        Path output = tempDir.resolve("publications.md");
        BibEntry newerConferencePaper = new BibEntry(StandardEntryType.InProceedings)
                .withCitationKey("conference2025")
                .withField(StandardField.TITLE, "Conference 2025")
                .withField(StandardField.YEAR, "2025");
        BibEntry book = new BibEntry(StandardEntryType.Book)
                .withCitationKey("book2023")
                .withField(StandardField.TITLE, "Book 2023")
                .withField(StandardField.YEAR, "2023");
        BibEntry olderConferencePaper = new BibEntry(StandardEntryType.InProceedings)
                .withCitationKey("conference2022")
                .withField(StandardField.TITLE, "Conference 2022")
                .withField(StandardField.YEAR, "2022");

        createExporter().export(
                new BibDatabaseContext(),
                output,
                List.of(olderConferencePaper, publication(2024), book, newerConferencePaper));

        assertEquals("""
                ## Recent publications

                * Conference 2025. 2025
                * Paper 2024. 2024
                * Book 2023. 2023
                * Conference 2022. 2022

                ## All publications

                ### Article

                * Paper 2024. 2024

                ### Book

                * Book 2023. 2023

                ### InProceedings

                * Conference 2025. 2025
                * Conference 2022. 2022
                """, Files.readString(output).replace("\r\n", "\n"));
    }

    @Test
    void retainsOlderPublicationsInFullList(@TempDir Path tempDir)
            throws Exception {
        Path output = tempDir.resolve("publications.md");

        createExporter().export(
                new BibDatabaseContext(),
                output,
                List.of(
                        publication(2022),
                        publication(2020),
                        publication(2025),
                        publication(2021),
                        publication(2024),
                        publication(2023)
                )
        );

        String markdown = Files.readString(output).replace("\r\n", "\n");

        String fullList = markdown.substring(
                markdown.indexOf("## All publications\n")
        );

        assertEquals("""
                ## All publications

                ### Article

                * Paper 2025. 2025
                * Paper 2024. 2024
                * Paper 2023. 2023
                * Paper 2022. 2022
                * Paper 2021. 2021
                * Paper 2020. 2020
                """, fullList);
    }

    @Test
    void sortsSameYearByMonthAndDay(@TempDir Path tempDir)
            throws Exception {
        BibEntry january = publication(2025)
                .withCitationKey("january")
                .withField(StandardField.TITLE, "January paper")
                .withField(StandardField.MONTH, "jan")
                .withField(StandardField.DAY, "20");

        BibEntry earlyJune = publication(2025)
                .withCitationKey("earlyJune")
                .withField(StandardField.TITLE, "Early June paper")
                .withField(StandardField.MONTH, "jun")
                .withField(StandardField.DAY, "5");

        BibEntry lateJune = publication(2025)
                .withCitationKey("lateJune")
                .withField(StandardField.TITLE, "Late June paper")
                .withField(StandardField.MONTH, "jun")
                .withField(StandardField.DAY, "25");

        Path output = tempDir.resolve("publications.md");

        createExporter().export(
                new BibDatabaseContext(),
                output,
                List.of(january, earlyJune, lateJune)
        );

        assertEquals("""
                ## Recent publications

                * Late June paper. 2025
                * Early June paper. 2025
                * January paper. 2025

                """, recentSection(output));
    }

    @Test
    void sortsUsingBiblatexDateField(@TempDir Path tempDir)
            throws Exception {
        BibEntry older = publication(2025)
                .withCitationKey("older")
                .withField(StandardField.TITLE, "Older paper")
                .withField(StandardField.DATE, "2025-02-10");

        BibEntry newer = publication(2025)
                .withCitationKey("newer")
                .withField(StandardField.TITLE, "Newer paper")
                .withField(StandardField.DATE, "2025-09-15");

        Path output = tempDir.resolve("publications.md");

        createExporter().export(
                new BibDatabaseContext(),
                output,
                List.of(older, newer)
        );

        assertEquals("""
                ## Recent publications

                * Newer paper. 2025
                * Older paper. 2025

                """, recentSection(output));
    }

    @ParameterizedTest
    @CsvSource({
            "10.1000/182, '', https://doi.org/10.1000/182",
            "'', https://example.org/paper, https://example.org/paper",
            "10.1000/182, https://example.org/paper, https://doi.org/10.1000/182"
    })
    void linksTitleUsingDoiBeforeUrl(
            String doi,
            String url,
            String expectedLink,
            @TempDir Path tempDir) throws Exception {
        BibEntry entry = publication(2025);

        if (!doi.isBlank()) {
            entry = entry.withField(StandardField.DOI, doi);
        }

        if (!url.isBlank()) {
            entry = entry.withField(StandardField.URL, url);
        }

        Path output = tempDir.resolve("publications.md");

        createExporter().export(
                new BibDatabaseContext(),
                output,
                List.of(entry)
        );

        assertEquals("""
                ## Recent publications

                * [Paper 2025](<%s>). 2025

                """.formatted(expectedLink), recentSection(output));
    }

    @Test
    void linksTitleUsingCustomDoiResolver(@TempDir Path tempDir) throws Exception {
        BibEntry entry = publication(2025).withField(StandardField.DOI, "10.1000/182");
        Path output = tempDir.resolve("publications.md");
        LayoutFormatterPreferences preferences = new LayoutFormatterPreferences(
                new NameFormatterPreferences(List.of(), List.of()),
                new DOIPreferences(true, "https://resolver.example.org"),
                new SimpleObjectProperty<>(tempDir));

        new MarkdownPublicationExporter(preferences).export(new BibDatabaseContext(), output, List.of(entry));

        assertEquals("""
                ## Recent publications

                * [Paper 2025](<https://resolver.example.org/10.1000/182>). 2025

                """, recentSection(output));
    }

    @Test
    void addsLinkToPdfAttachment(@TempDir Path tempDir)
            throws Exception {
        BibEntry entry = publication(2025)
                .withFiles(List.of(
                        new LinkedFile(
                                "Full text",
                                "https://example.org/paper.pdf",
                                "PDF"
                        )
                ));

        Path output = tempDir.resolve("publications.md");

        createExporter().export(
                new BibDatabaseContext(),
                output,
                List.of(entry)
        );

        assertEquals("""
                ## Recent publications

                * Paper 2025. 2025 [PDF](<https://example.org/paper.pdf>)

                """, recentSection(output));
    }

    @ParameterizedTest
    @CsvSource({
            "paper.pdf",
            "paper with spaces.pdf"
    })
    void linksToExistingAbsoluteLocalPdf(
            String fileName,
            @TempDir Path tempDir) throws Exception {
        Path pdf = Files.createFile(tempDir.resolve(fileName));

        BibEntry entry = publication(2025)
                .withFiles(List.of(
                        new LinkedFile(
                                "Local full text",
                                pdf.toAbsolutePath().toString(),
                                "PDF"
                        )
                ));

        Path output = tempDir.resolve("publications.md");

        createExporter().export(
                new BibDatabaseContext(),
                output,
                List.of(entry)
        );

        assertEquals("""
                ## Recent publications

                * Paper 2025. 2025 [PDF](<%s>)

                """.formatted(fileName.replace(" ", "%20")), recentSection(output));
    }

    @Test
    void resolvesRelativePdfUsingProvidedFileDirectory(
            @TempDir Path tempDir) throws Exception {
        Path attachmentDirectory =
                Files.createDirectory(tempDir.resolve("attachments"));
        Path pdf = Files.createFile(
                attachmentDirectory.resolve("relative paper.pdf")
        );

        BibEntry entry = publication(2025)
                .withFiles(List.of(
                        new LinkedFile(
                                "Relative full text",
                                "relative paper.pdf",
                                "PDF"
                        )
                ));

        Path output = tempDir.resolve("publications.md");

        createExporter().export(
                new BibDatabaseContext(),
                output,
                List.of(entry),
                List.of(attachmentDirectory),
                JournalAbbreviationLoader.loadBuiltInRepository()
        );

        assertEquals("""
                ## Recent publications

                * Paper 2025. 2025 [PDF](<%s>)

                """.formatted("attachments/relative%20paper.pdf"), recentSection(output));
    }

    @Test
    void omitsLinkWhenLocalPdfDoesNotExist(
            @TempDir Path tempDir) throws Exception {
        BibEntry entry = publication(2025)
                .withFiles(List.of(
                        new LinkedFile(
                                "Missing full text",
                                tempDir.resolve("missing.pdf").toString(),
                                "PDF"
                        )
                ));

        Path output = tempDir.resolve("publications.md");

        createExporter().export(
                new BibDatabaseContext(),
                output,
                List.of(entry)
        );

        assertEquals("""
                ## Recent publications

                * Paper 2025. 2025

                """, recentSection(output));
    }

    @Test
    void ignoresNonPdfAttachments(@TempDir Path tempDir)
            throws Exception {
        BibEntry entry = publication(2025)
                .withFiles(List.of(
                        new LinkedFile(
                                "Supplement",
                                "https://example.org/supplement.txt",
                                "TXT"
                        )
                ));

        Path output = tempDir.resolve("publications.md");

        createExporter().export(
                new BibDatabaseContext(),
                output,
                List.of(entry)
        );

        assertEquals("""
                ## Recent publications

                * Paper 2025. 2025

                """, recentSection(output));
    }

    @Test
    void skipsMissingPdfAndUsesNextAvailablePdf(
            @TempDir Path tempDir) throws Exception {
        BibEntry entry = publication(2025)
                .withFiles(List.of(
                        new LinkedFile(
                                "Missing local file",
                                tempDir.resolve("missing.pdf").toString(),
                                "PDF"
                        ),
                        new LinkedFile(
                                "Available online file",
                                "https://example.org/available.pdf",
                                "PDF"
                        )
                ));

        Path output = tempDir.resolve("publications.md");

        createExporter().export(
                new BibDatabaseContext(),
                output,
                List.of(entry)
        );

        assertEquals("""
                ## Recent publications

                * Paper 2025. 2025 [PDF](<https://example.org/available.pdf>)

                """, recentSection(output));
    }

    @Test
    void exportsInvalidCalendarDateLast(@TempDir Path tempDir) throws Exception {
        BibEntry invalid = publication(2026)
                .withField(StandardField.TITLE, "Invalid date paper")
                .withField(StandardField.MONTH, "feb")
                .withField(StandardField.DAY, "31");

        Path output = tempDir.resolve("invalid-date.md");

        createExporter().export(
                new BibDatabaseContext(),
                output,
                List.of(invalid, publication(2025))
        );

        assertEquals("""
                ## Recent publications

                * Paper 2025. 2025
                * Invalid date paper. 2026

                """, recentSection(output));
    }

    @Test
    void addsHttpsSchemeToWwwPdfLink(@TempDir Path tempDir) throws Exception {
        BibEntry entry = publication(2025).withFiles(List.of(
                new LinkedFile("Full text", "www.example.org/paper.pdf", "PDF")
        ));
        Path output = tempDir.resolve("www-pdf.md");

        createExporter().export(new BibDatabaseContext(), output, List.of(entry));

        assertEquals("""
                ## Recent publications

                * Paper 2025. 2025 [PDF](<https://www.example.org/paper.pdf>)

                """, recentSection(output));
    }

    @ParameterizedTest
    @CsvSource({
            "https://example.org/a>b, https://example.org/a%3Eb",
            "https://example.org/a<b, https://example.org/a%3Cb",
            "https://example.org/a b, https://example.org/a%20b"
    })
    void encodesMarkdownTitleLinkDestination(
            String url,
            String expectedUrl,
            @TempDir Path tempDir) throws Exception {
        BibEntry entry = publication("Example paper")
                .withField(StandardField.URL, url);

        assertEquals("""
                        ## Recent publications

                        * [Example paper](<%s>). 2025

                        """.formatted(expectedUrl),
                exportRecentSection(tempDir, entry));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void resolvesPdfFromConfiguredDirectory(
            boolean libraryDirectory,
            @TempDir Path tempDir) throws Exception {
        Path attachmentDirectory = Files.createDirectory(tempDir.resolve("attachments"));
        Files.createFile(attachmentDirectory.resolve("paper.pdf"));

        FilePreferences filePreferences = FilePreferences.getDefault();
        BibDatabaseContext context = new BibDatabaseContext();

        if (libraryDirectory) {
            context.getMetaData().setLibrarySpecificFileDirectory(attachmentDirectory.toString());
        } else {
            filePreferences.setStoreFilesRelativeToBibFile(false);
            filePreferences.setMainFileDirectory(attachmentDirectory);
        }

        BibEntry entry = publication(2025).withFiles(List.of(
                new LinkedFile("Full text", "paper.pdf", "PDF")
        ));
        Path output = tempDir.resolve("publications.md");

        new MarkdownPublicationExporter(
                LayoutFormatterPreferences.getDefault(),
                filePreferences
        ).export(context, output, List.of(entry));

        assertEquals("""
                ## Recent publications

                * Paper 2025. 2025 [PDF](<attachments/paper.pdf>)

                """, recentSection(output));
    }

    @Test
    void preservesIncludingGroupMembership(@TempDir Path tempDir) throws Exception {
        GroupTreeNode root = new GroupTreeNode(new AllEntriesGroup("All entries"));
        GroupTreeNode exportGroup = root.addSubgroup(group("Export"));
        GroupTreeNode parent = exportGroup.addSubgroup(
                new ExplicitGroup("Parent", GroupHierarchyType.INCLUDING, ';')
        );
        GroupTreeNode child = parent.addSubgroup(group("Child"));

        BibEntry parentEntry = publication("Parent paper", 2024);
        BibEntry childEntry = publication("Child paper", 2025);
        parent.addEntriesToGroup(List.of(parentEntry));
        child.addEntriesToGroup(List.of(childEntry));

        String markdown = export(tempDir, root, List.of(parentEntry, childEntry));

        assertEquals("""
                ### Parent

                * Child paper. 2025
                * Parent paper. 2024

                #### Child

                * Child paper. 2025
                """, markdown.substring(markdown.indexOf("### Parent\n")));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void writesEmptyFileForEmptyExport(
            boolean existingFile,
            @TempDir Path tempDir) throws Exception {
        Path output = tempDir.resolve("empty-publications.md");
        if (existingFile) {
            Files.writeString(output, "Old publication list");
        }

        createExporter().export(new BibDatabaseContext(), output, List.of());

        assertTrue(Files.exists(output));
        assertEquals("", Files.readString(output));
    }

    private MarkdownPublicationExporter createExporter() {
        LayoutFormatterPreferences preferences = LayoutFormatterPreferences.getDefault();

        return new MarkdownPublicationExporter(preferences);
    }

    private BibEntry publication(int year) {
        return new BibEntry(StandardEntryType.Article)
                .withCitationKey("paper" + year)
                .withField(StandardField.TITLE, "Paper " + year)
                .withField(StandardField.YEAR, Integer.toString(year));
    }

    private String recentSection(Path output) throws Exception {
        String markdown = Files.readString(output).replace("\r\n", "\n");

        return markdown.substring(
                markdown.indexOf("## Recent publications\n"),
                markdown.indexOf("## All publications\n")
        );
    }

    // [utest->req~export.markdown-publications.groups~1]
    @Test
    void usesDescriptionAndIncludesOnlyMatchingEntriesInDateOrder(
            @TempDir Path tempDir) throws Exception {
        GroupTreeNode root =
                new GroupTreeNode(new AllEntriesGroup("All entries"));
        GroupTreeNode exportGroup = root.addSubgroup(group("Export"));

        ExplicitGroup articles = group("Articles");
        articles.setDescription("Journal publications");
        GroupTreeNode articleNode = exportGroup.addSubgroup(articles);

        BibEntry older = publication("Older paper", 2023);
        BibEntry newer = publication("Newer paper", 2025);
        BibEntry unrelated = publication("Unrelated paper", 2024);

        articleNode.addEntriesToGroup(List.of(older, newer));

        String markdown = export(
                tempDir,
                root,
                List.of(older, unrelated, newer)
        );

        String section = markdown.substring(
                markdown.indexOf("### Journal publications\n")
        );

        assertEquals("""
                ### Journal publications

                * Newer paper. 2025
                * Older paper. 2023
                """, section);
    }

    @Test
    void fallsBackToGroupNameWhenDescriptionIsBlank(
            @TempDir Path tempDir) throws Exception {
        GroupTreeNode root =
                new GroupTreeNode(new AllEntriesGroup("All entries"));
        GroupTreeNode exportGroup = root.addSubgroup(group("Export"));

        ExplicitGroup books = group("Books");
        books.setDescription("   ");
        GroupTreeNode bookNode = exportGroup.addSubgroup(books);

        BibEntry entry = publication("Example book", 2025);
        bookNode.addEntriesToGroup(List.of(entry));

        String markdown = export(tempDir, root, List.of(entry));

        assertEquals("""
                ### Books

                * Example book. 2025
                """, markdown.substring(markdown.indexOf("### Books\n")));
    }

    @Test
    void exportsNestedSubgroupsWithNestedHeadings(
            @TempDir Path tempDir) throws Exception {
        GroupTreeNode root =
                new GroupTreeNode(new AllEntriesGroup("All entries"));
        GroupTreeNode exportGroup = root.addSubgroup(group("Export"));

        GroupTreeNode articles = exportGroup.addSubgroup(group("Articles"));
        GroupTreeNode selected = articles.addSubgroup(group("Selected"));

        BibEntry parentEntry = publication("General paper", 2024);
        BibEntry childEntry = publication("Selected paper", 2025);

        articles.addEntriesToGroup(List.of(parentEntry));
        selected.addEntriesToGroup(List.of(childEntry));

        String markdown = export(
                tempDir,
                root,
                List.of(parentEntry, childEntry)
        );

        assertEquals("""
                ### Articles

                * General paper. 2024

                #### Selected

                * Selected paper. 2025
                """, markdown.substring(markdown.indexOf("### Articles\n")));
    }

    @Test
    void ignoresGroupsOutsideExport(
            @TempDir Path tempDir) throws Exception {
        GroupTreeNode root =
                new GroupTreeNode(new AllEntriesGroup("All entries"));
        root.addSubgroup(group("Export"));

        GroupTreeNode privateGroup =
                root.addSubgroup(group("Private notes"));
        BibEntry entry = publication("Example paper", 2025);
        privateGroup.addEntriesToGroup(List.of(entry));

        String markdown = export(tempDir, root, List.of(entry));

        assertFalse(markdown.contains("### Private notes"));
        assertEquals("""
                ### Article

                * Example paper. 2025
                """, markdown.substring(markdown.lastIndexOf("### ")));
    }

    private ExplicitGroup group(String name) {
        return new ExplicitGroup(
                name,
                GroupHierarchyType.INDEPENDENT,
                ';'
        );
    }

    private BibEntry publication(String title, int year) {
        return new BibEntry(StandardEntryType.Article)
                .withCitationKey(title.replace(" ", ""))
                .withField(StandardField.TITLE, title)
                .withField(StandardField.YEAR, Integer.toString(year));
    }

    private String export(
            Path tempDir,
            GroupTreeNode root,
            List<BibEntry> entries) throws Exception {
        BibDatabaseContext context = new BibDatabaseContext();
        context.getMetaData().setGroups(root);

        LayoutFormatterPreferences preferences = LayoutFormatterPreferences.getDefault();

        Path output = tempDir.resolve("grouped-publications.md");

        new MarkdownPublicationExporter(preferences).export(
                context,
                output,
                entries
        );

        return Files.readString(output).replace("\r\n", "\n");
    }

    @Test
    void displaysYearFromBiblatexDateWithoutYearField(
            @TempDir Path tempDir) throws Exception {
        BibEntry entry = new BibEntry(StandardEntryType.Article)
                .withCitationKey("dateOnly")
                .withField(StandardField.TITLE, "Date-only paper")
                .withField(StandardField.DATE, "2025-09-15");

        assertEquals("""
                ## Recent publications

                * Date-only paper. 2025

                """, exportRecentSection(tempDir, entry));
    }

    @Test
    void escapesMarkdownCharactersInLinkedTitle(
            @TempDir Path tempDir) throws Exception {
        BibEntry entry = publication("Paper *star* _under_ [open")
                .withField(StandardField.URL, "https://example.org/paper");

        assertEquals("""
                ## Recent publications

                * [Paper \\*star\\* \\_under\\_ \\[open](<https://example.org/paper>). 2025

                """, exportRecentSection(tempDir, entry));
    }

    @Test
    void avoidsDuplicatePeriodAfterLinkedTitle(
            @TempDir Path tempDir) throws Exception {
        BibEntry entry = publication("Example paper.")
                .withField(StandardField.URL, "https://example.org/paper");

        assertEquals("""
                ## Recent publications

                * [Example paper](<https://example.org/paper>). 2025

                """, exportRecentSection(tempDir, entry));
    }

    @Test
    void convertsLatexAccentsToUnicode(
            @TempDir Path tempDir) throws Exception {
        BibEntry entry = publication("M{\\\"o}nch");

        assertEquals("""
                ## Recent publications

                * Mönch. 2025

                """, exportRecentSection(tempDir, entry));
    }

    @Test
    void includesAuthorAndJournal(
            @TempDir Path tempDir) throws Exception {
        BibEntry entry = publication("Example paper")
                .withField(StandardField.AUTHOR, "Alice Smith")
                .withField(StandardField.JOURNAL, "Example Journal");

        assertEquals("""
                ## Recent publications

                * Alice Smith. Example paper. Example Journal. 2025

                """, exportRecentSection(tempDir, entry));
    }

    @Test
    void usesConferenceVenueWhenJournalIsAbsent(
            @TempDir Path tempDir) throws Exception {
        BibEntry entry = publication("Conference paper")
                .withField(StandardField.BOOKTITLE, "Example Conference");

        assertEquals("""
                ## Recent publications

                * Conference paper. Example Conference. 2025

                """, exportRecentSection(tempDir, entry));
    }

    @Test
    void prefersJournalWhenBothVenueFieldsExist(
            @TempDir Path tempDir) throws Exception {
        BibEntry entry = publication("Example paper")
                .withField(StandardField.JOURNAL, "Example Journal")
                .withField(StandardField.BOOKTITLE, "Other Venue");

        assertEquals("""
                ## Recent publications

                * Example paper. Example Journal. 2025

                """, exportRecentSection(tempDir, entry));
    }

    private BibEntry publication(String title) {
        return new BibEntry(StandardEntryType.Article)
                .withCitationKey("example")
                .withField(StandardField.TITLE, title)
                .withField(StandardField.YEAR, "2025");
    }

    private String exportRecentSection(
            Path tempDir,
            BibEntry entry) throws Exception {
        Path output = tempDir.resolve("edge-cases.md");

        new MarkdownPublicationExporter(
                LayoutFormatterPreferences.getDefault()
        ).export(
                new BibDatabaseContext(),
                output,
                List.of(entry)
        );

        String markdown = Files.readString(output)
                               .replace("\r\n", "\n");

        return markdown.substring(
                markdown.indexOf("## Recent publications\n"),
                markdown.indexOf("## All publications\n")
        );
    }

    @Test
    void omitsEmptySubgroupSections(@TempDir Path tempDir)
            throws Exception {
        GroupTreeNode root =
                new GroupTreeNode(new AllEntriesGroup("All entries"));
        GroupTreeNode exportGroup = root.addSubgroup(group("Export"));
        exportGroup.addSubgroup(group("Empty section"));

        String markdown = export(
                tempDir,
                root,
                List.of(publication("Example paper", 2025))
        );

        assertFalse(markdown.contains("### Empty section"));
    }

    @Test
    void retainsParentHeadingForNonemptyNestedSubgroup(
            @TempDir Path tempDir) throws Exception {
        GroupTreeNode root =
                new GroupTreeNode(new AllEntriesGroup("All entries"));
        GroupTreeNode exportGroup = root.addSubgroup(group("Export"));
        GroupTreeNode parent = exportGroup.addSubgroup(group("Parent"));
        GroupTreeNode child = parent.addSubgroup(group("Child"));

        BibEntry entry = publication("Nested paper", 2025);
        child.addEntriesToGroup(List.of(entry));

        String markdown = export(tempDir, root, List.of(entry));

        assertEquals("""
                ### Parent

                #### Child

                * Nested paper. 2025
                """, markdown.substring(markdown.indexOf("### Parent\n")));
    }

    @ParameterizedTest
    @CsvSource({
            "paper.pdf",
            "paper.PDF"
    })
    void detectsPdfExtensionWhenFileTypeIsMissing(
            String fileName,
            @TempDir Path tempDir) throws Exception {
        Path pdf = Files.createFile(tempDir.resolve(fileName));

        BibEntry entry = publication(2025).withFiles(List.of(
                new LinkedFile(
                        "Full text",
                        pdf.toAbsolutePath().toString(),
                        ""
                )
        ));

        Path output = tempDir.resolve("publications.md");
        createExporter().export(
                new BibDatabaseContext(),
                output,
                List.of(entry)
        );

        assertEquals("""
                ## Recent publications

                * Paper 2025. 2025 [PDF](<%s>)

                """.formatted(fileName), recentSection(output));
    }

    // [utest->req~export.markdown-publications.links~1]
    @Test
    void relativePdfLinkSurvivesMovingExportAndAttachmentsTogether(
            @TempDir Path tempDir) throws Exception {
        Path bundle = Files.createDirectory(tempDir.resolve("original"));
        Path pdfDirectory = Files.createDirectory(bundle.resolve("pdfs"));
        Path reportDirectory =
                Files.createDirectory(bundle.resolve("reports"));
        Path pdf = Files.createFile(pdfDirectory.resolve("paper.pdf"));

        BibEntry entry = publication(2025).withFiles(List.of(
                new LinkedFile(
                        "Full text",
                        pdf.toAbsolutePath().toString(),
                        "PDF"
                )
        ));

        Path output = reportDirectory.resolve("publications.md");
        createExporter().export(
                new BibDatabaseContext(),
                output,
                List.of(entry)
        );

        assertEquals("""
                ## Recent publications

                * Paper 2025. 2025 [PDF](<../pdfs/paper.pdf>)

                """, recentSection(output));

        Path moved = Files.move(bundle, tempDir.resolve("relocated"));
        Path movedOutput = moved.resolve("reports/publications.md");

        assertTrue(Files.exists(
                moved.resolve("pdfs/paper.pdf")
        ));
        assertEquals("""
                ## Recent publications

                * Paper 2025. 2025 [PDF](<../pdfs/paper.pdf>)

                """, recentSection(movedOutput));
    }

    @Test
    void avoidsDuplicatePeriodAfterAuthorInitial(
            @TempDir Path tempDir) throws Exception {
        BibEntry entry = publication("Example paper")
                .withField(StandardField.AUTHOR, "Smith, Alice J.");

        assertEquals("""
                ## Recent publications

                * Smith, Alice J. Example paper. 2025

                """, exportRecentSection(tempDir, entry));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Research question?",
            "Important finding!"
    })
    void avoidsExtraPeriodAfterLinkedTitlePunctuation(
            String title,
            @TempDir Path tempDir) throws Exception {
        BibEntry entry = publication(title)
                .withField(StandardField.URL, "https://example.org/paper");

        assertEquals("""
                        ## Recent publications

                        * [%s](<https://example.org/paper>) 2025

                        """.formatted(title),
                exportRecentSection(tempDir, entry));
    }

    @ParameterizedTest
    @CsvSource({
            "'Research question?'",
            "'Important finding!'"
    })
    void avoidsExtraPeriodAfterUnlinkedTitlePunctuation(
            String title,
            @TempDir Path tempDir) throws Exception {
        assertEquals("""
                        ## Recent publications

                        * %s 2025

                        """.formatted(title),
                exportRecentSection(tempDir, publication(title)));
    }

    @Test
    void escapesAdditionalMarkdownTitleCharacters(
            @TempDir Path tempDir) throws Exception {
        BibEntry entry = publication("A <tag> `code` | # heading")
                .withField(StandardField.URL, "https://example.org/paper");

        assertEquals("""
                ## Recent publications

                * [A \\<tag> \\`code\\` \\| \\# heading](<https://example.org/paper>). 2025

                """, exportRecentSection(tempDir, entry));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Research question? ",
            "Research question?  ",
            "Important finding! ",
            "Important finding!  "
    })
    void handlesTrailingSpacesAfterTitlePunctuation(
            String title,
            @TempDir Path tempDir) throws Exception {
        BibEntry entry = publication(title)
                .withField(StandardField.URL, "https://example.org/paper");

        assertEquals("""
                        ## Recent publications

                        * [%s](<https://example.org/paper>) 2025

                        """.formatted(title.stripTrailing()),
                exportRecentSection(tempDir, entry));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Research question? ",
            "Research question?  ",
            "Important finding! ",
            "Important finding!  "
    })
    void handlesTrailingSpacesAfterUnlinkedTitlePunctuation(
            String title,
            @TempDir Path tempDir) throws Exception {
        assertEquals("""
                        ## Recent publications

                        * %s 2025

                        """.formatted(title.stripTrailing()),
                exportRecentSection(tempDir, publication(title)));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void resolvesConfiguredPdfWhenGenericExportSuppliesNoDirectories(
            boolean libraryDirectory,
            @TempDir Path tempDir) throws Exception {
        Path attachmentDirectory = Files.createDirectory(tempDir.resolve("attachments"));
        Files.createFile(attachmentDirectory.resolve("paper.pdf"));
        FilePreferences preferences = FilePreferences.getDefault();
        BibDatabaseContext context = new BibDatabaseContext();
        if (libraryDirectory) {
            context.getMetaData().setLibrarySpecificFileDirectory(attachmentDirectory.toString());
        } else {
            preferences.setStoreFilesRelativeToBibFile(false);
            preferences.setMainFileDirectory(attachmentDirectory);
        }
        Path output = tempDir.resolve("generic.md");
        BibEntry entry = publication(2025).withFiles(List.of(new LinkedFile("", "paper.pdf", "PDF")));

        new MarkdownPublicationExporter(LayoutFormatterPreferences.getDefault(), preferences)
                .export(context, output, List.of(entry), List.of(),
                        JournalAbbreviationLoader.loadBuiltInRepository());

        assertEquals("""
                ## Recent publications

                * Paper 2025. 2025 [PDF](<attachments/paper.pdf>)

                """, recentSection(output));
    }

    @Test
    void suppliedPdfDirectoryTakesPrecedenceOverConfiguredDirectory(@TempDir Path tempDir) throws Exception {
        Path supplied = Files.createDirectory(tempDir.resolve("supplied"));
        Path configured = Files.createDirectory(tempDir.resolve("configured"));
        Files.createFile(supplied.resolve("paper.pdf"));
        Files.createFile(configured.resolve("paper.pdf"));
        BibDatabaseContext context = new BibDatabaseContext();
        context.getMetaData().setLibrarySpecificFileDirectory(configured.toString());
        Path output = tempDir.resolve("precedence.md");
        BibEntry entry = publication(2025).withFiles(List.of(new LinkedFile("", "paper.pdf", "PDF")));

        createExporter().export(context, output, List.of(entry), List.of(supplied),
                JournalAbbreviationLoader.loadBuiltInRepository());

        assertEquals("""
                ## Recent publications

                * Paper 2025. 2025 [PDF](<supplied/paper.pdf>)

                """, recentSection(output));
    }

    @ParameterizedTest
    @CsvSource({
            "13, ''", "0, ''", "invalid, ''", "feb, 32", "feb, 0",
            "feb, invalid", "feb, 999999999999999999999", "'', 5"
    })
    void suppliedInvalidDatePartsSortAfterUsableDates(
            String month, String day, @TempDir Path tempDir) throws Exception {
        BibEntry invalid = publication(2026);
        if (!month.isEmpty()) {
            invalid.withField(StandardField.MONTH, month);
        }
        if (!day.isEmpty()) {
            invalid.withField(StandardField.DAY, day);
        }
        Path output = tempDir.resolve("invalid-date.md");

        createExporter().export(new BibDatabaseContext(), output, List.of(invalid, publication(2025)));

        assertEquals("""
                ## Recent publications

                * Paper 2025. 2025
                * Paper 2026. 2026

                """, recentSection(output));
    }

    @Test
    void explicitDateTakesPrecedenceOverInvalidSeparateMonth(@TempDir Path tempDir) throws Exception {
        BibEntry entry = publication(2026)
                .withField(StandardField.DATE, "2024-06-15")
                .withField(StandardField.MONTH, "13");
        Path output = tempDir.resolve("date-precedence.md");

        createExporter().export(new BibDatabaseContext(), output, List.of(entry, publication(2025)));

        assertEquals("""
                ## Recent publications

                * Paper 2025. 2025
                * Paper 2026. 2026

                """, recentSection(output));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            " https://example.org/paper.pdf ",
            "\thttps://example.org/paper.pdf\n",
            " www.example.org/paper.pdf "
    })
    void trimsPaddedOnlinePdfLinks(String link, @TempDir Path tempDir) throws Exception {
        BibEntry entry = publication(2025).withFiles(List.of(new LinkedFile("", link, "PDF")));
        String expected = link.strip().startsWith("www.")
                          ? "https://www.example.org/paper.pdf"
                          : "https://example.org/paper.pdf";

        assertEquals("""
                ## Recent publications

                * Paper 2025. 2025 [PDF](<%s>)

                """.formatted(expected), exportRecentSection(tempDir, entry));
    }

    @ParameterizedTest
    @ValueSource(strings = {"www.example.org/paper", " www.example.org/paper "})
    void normalizesSchemeLessTitleLinks(String link, @TempDir Path tempDir) throws Exception {
        BibEntry entry = publication(2025).withField(StandardField.URL, link);

        assertEquals("""
                ## Recent publications

                * [Paper 2025](<https://www.example.org/paper>). 2025

                """, exportRecentSection(tempDir, entry));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void escapesHtmlInGroupDescriptionsAndFallbackNames(boolean description, @TempDir Path tempDir) throws Exception {
        String unsafe = "<img src=x onerror=alert(1)>";
        ExplicitGroup subgroup = group(description ? "Safe group" : unsafe);
        if (description) {
            subgroup.setDescription(unsafe);
        }
        GroupTreeNode root = new GroupTreeNode(new AllEntriesGroup("All entries"));
        GroupTreeNode exportGroup = root.addSubgroup(group("Export"));
        GroupTreeNode section = exportGroup.addSubgroup(subgroup);
        BibEntry entry = publication(2025);
        section.addEntriesToGroup(List.of(entry));

        String markdown = export(tempDir, root, List.of(entry));

        assertEquals("""
                ### \\<img src=x onerror=alert\\(1\\)\\>

                * Paper 2025. 2025
                """, markdown.substring(markdown.lastIndexOf("### ")));
    }

    @Test
    void escapesMarkdownLinksAndEntitiesInGroupHeadings(@TempDir Path tempDir) throws Exception {
        GroupTreeNode root = new GroupTreeNode(new AllEntriesGroup("All entries"));
        GroupTreeNode exportGroup = root.addSubgroup(group("Export"));
        GroupTreeNode section = exportGroup.addSubgroup(group("[click](javascript:alert(1)) &lt;tag&gt;"));
        BibEntry entry = publication(2025);
        section.addEntriesToGroup(List.of(entry));

        String markdown = export(tempDir, root, List.of(entry));

        assertEquals("""
                ### \\[click\\]\\(javascript:alert\\(1\\)\\) &amp;lt;tag&amp;gt;

                * Paper 2025. 2025
                """, markdown.substring(markdown.lastIndexOf("### ")));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "javascript:alert(1)", "JaVaScRiPt:alert(1)", "data:text/html,<script>alert(1)</script>",
            "vbscript:msgbox(1)", "file:///tmp/private.pdf", "https:paper", "paper.html"
    })
    void omitsUnsafeOrRelativeTitleUrls(String link, @TempDir Path tempDir) throws Exception {
        BibEntry entry = publication(2025).withField(StandardField.URL, link);

        assertEquals("""
                ## Recent publications

                * Paper 2025. 2025

                """, exportRecentSection(tempDir, entry));
    }

    @ParameterizedTest
    @ValueSource(strings = {"javascript:alert(1)", "not-a-doi"})
    void invalidDoiFallsBackToValidatedUrl(String doi, @TempDir Path tempDir) throws Exception {
        BibEntry entry = publication(2025)
                .withField(StandardField.DOI, doi)
                .withField(StandardField.URL, "https://example.org/paper");

        assertEquals("""
                ## Recent publications

                * [Paper 2025](<https://example.org/paper>). 2025

                """, exportRecentSection(tempDir, entry));
    }

    @Test
    void invalidDoiWithoutUrlProducesPlainTitle(@TempDir Path tempDir) throws Exception {
        BibEntry entry = publication(2025).withField(StandardField.DOI, "javascript:alert(1)");

        assertEquals("""
                ## Recent publications

                * Paper 2025. 2025

                """, exportRecentSection(tempDir, entry));
    }

    @Test
    void sanitizesInheritedUrlWithoutChangingLibraryEntries(@TempDir Path tempDir) throws Exception {
        BibEntry parent = new BibEntry(StandardEntryType.Article)
                .withCitationKey("parent")
                .withField(StandardField.URL, "javascript:alert(1)");
        BibEntry entry = publication(2025).withField(StandardField.CROSSREF, "parent");
        Map<Field, String> original = Map.copyOf(entry.getFieldMap());
        Map<Field, String> originalParent = Map.copyOf(parent.getFieldMap());
        BibDatabaseContext context = new BibDatabaseContext(new BibDatabase(List.of(parent, entry)));
        Path output = tempDir.resolve("inherited.md");

        createExporter().export(context, output, List.of(entry));

        assertEquals("""
                ## Recent publications

                * Paper 2025. 2025

                """, recentSection(output));
        assertEquals(original, entry.getFieldMap());
        assertEquals(originalParent, parent.getFieldMap());
    }

    @Test
    void standardOutputOmitsLocalPdfButKeepsOnlinePdf(@TempDir Path tempDir) throws Exception {
        Path pdf = Files.createFile(tempDir.resolve("local.pdf"));
        BibEntry entry = publication(2025).withFiles(List.of(
                new LinkedFile("Local", pdf.toString(), "PDF"),
                new LinkedFile("Online", "https://example.org/paper.pdf", "PDF")));
        Path output = tempDir.resolve("stdout.md");

        createExporter().exportToStandardOutput(new BibDatabaseContext(), output, List.of(entry), List.of(),
                JournalAbbreviationLoader.loadBuiltInRepository());

        assertEquals("""
                ## Recent publications

                * Paper 2025. 2025 [PDF](<https://example.org/paper.pdf>)

                """, recentSection(output));
    }

    @Test
    void standardOutputWithOnlyLocalPdfKeepsPublicationUnlinked(@TempDir Path tempDir) throws Exception {
        Path pdf = Files.createFile(tempDir.resolve("local.pdf"));
        BibEntry entry = publication(2025).withFiles(List.of(new LinkedFile("", pdf.toString(), "PDF")));
        Path output = tempDir.resolve("stdout.md");

        createExporter().exportToStandardOutput(new BibDatabaseContext(), output, List.of(entry), List.of(),
                JournalAbbreviationLoader.loadBuiltInRepository());

        assertEquals("""
                ## Recent publications

                * Paper 2025. 2025

                """, recentSection(output));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "2025\n\n<img src=x onerror=alert(1)>",
            "2025 <img src=x onerror=alert(1)>"
    })
    void escapesHtmlAndNormalizesWhitespaceInYear(
            String year, @TempDir Path tempDir) throws Exception {
        BibEntry entry = publication(2025)
                .withField(StandardField.YEAR, year);

        assertEquals("""
                ## Recent publications

                * Paper 2025. 2025 \\<img src=x onerror=alert(1)>

                """, exportRecentSection(tempDir, entry));
    }

    @Test
    void escapesMarkdownInjectionInYear(@TempDir Path tempDir) throws Exception {
        BibEntry entry = publication(2025)
                .withField(StandardField.YEAR,
                        "2025\n\n# Injected [click](javascript:alert(1))");

        assertEquals("""
                ## Recent publications

                * Paper 2025. 2025 \\# Injected \\[click\\](javascript:alert(1))

                """, exportRecentSection(tempDir, entry));
    }
}
