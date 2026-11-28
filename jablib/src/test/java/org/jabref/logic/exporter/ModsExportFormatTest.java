package org.jabref.logic.exporter;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

import javax.xml.parsers.DocumentBuilderFactory;

import org.jabref.logic.importer.ImportFormatPreferences;
import org.jabref.logic.importer.fileformat.ModsImporter;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.types.IEEETranEntryType;
import org.jabref.model.entry.types.StandardEntryType;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Answers;
import org.w3c.dom.Element;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;

@Execution(ExecutionMode.SAME_THREAD)
@ResourceLock("exporter")
class ModsExportFormatTest {

    private ModsExporter modsExportFormat;
    private BibDatabaseContext databaseContext;
    private DocumentBuilderFactory documentBuilderFactory;

    @BeforeEach
    void setUp() {
        databaseContext = new BibDatabaseContext();
        modsExportFormat = new ModsExporter();
        documentBuilderFactory = DocumentBuilderFactory.newInstance();
        documentBuilderFactory.setNamespaceAware(true);
    }

    @Test
    final void exportForNoEntriesWritesNothing(@TempDir Path tempFile) throws IOException, SaveException {
        Path file = tempFile.resolve("ThisIsARandomlyNamedFile");
        Files.createFile(file);
        modsExportFormat.export(databaseContext, tempFile, List.of());
        assertEquals(List.of(), Files.readAllLines(file));
    }

    static Stream<Arguments> authorAndEditorNames() {
        return Stream.of(
                Arguments.of(
                        "Sandra Sanders and John Smith",
                        "Sam Flanders and Alice Johnson",
                        List.of(
                                "Sanders|Sandra|aut",
                                "Smith|John|aut",
                                "Flanders|Sam|edt",
                                "Johnson|Alice|edt"
                        )
                ),
                Arguments.of(
                        "Doe, John and Smith, Sandra and Sanders, Bill",
                        "Flanders, Sam",
                        List.of(
                                "Doe|John|aut",
                                "Smith|Sandra|aut",
                                "Sanders|Bill|aut",
                                "Flanders|Sam|edt"
                        )
                ),
                Arguments.of(
                        "Sandra  Sanders",
                        "Sam  Flanders  and  Alice  Johnson",
                        List.of(
                                "Sanders|Sandra|aut",
                                "Flanders|Sam|edt",
                                "Johnson|Alice|edt"
                        )
                ),
                Arguments.of(
                        "Sandra  Sanders\nJohn  Smith",
                        "Sam  Flanders",
                        List.of(
                                "Sanders|Sandra|aut",
                                "Smith|John|aut",
                                "Flanders|Sam|edt"
                        )
                )
        );
    }

    // [utest->req~export.mods.names~1]
    @ParameterizedTest
    @MethodSource("authorAndEditorNames")
    void exportNamesWithAuthorAndEditorRoles(
            String authors,
            String editors,
            List<String> expected,
            @TempDir Path tempDir) throws Exception {
        BibEntry entry = new BibEntry(StandardEntryType.Book)
                .withField(StandardField.TITLE, "Sands")
                .withField(StandardField.AUTHOR, authors)
                .withField(StandardField.EDITOR, editors)
                .withField(StandardField.DATE, "2026")
                .withField(StandardField.PUBLISHER, "Sanders Academic");

        Path file = tempDir.resolve("names.xml");
        modsExportFormat.export(databaseContext, file, List.of(entry));

        var document = documentBuilderFactory.newDocumentBuilder().parse(file.toFile());
        String namespace = "http://www.loc.gov/mods/v3";
        var names = document.getElementsByTagNameNS(namespace, "name");

        assertEquals(expected.size(), names.getLength());

        for (int i = 0; i < names.getLength(); i++) {
            Element name = (Element) names.item(i);
            var parts = name.getElementsByTagNameNS(namespace, "namePart");

            assertEquals(2, parts.getLength());

            Element family = (Element) parts.item(0);
            Element given = (Element) parts.item(1);
            Element role = (Element) name.getElementsByTagNameNS(namespace, "roleTerm").item(0);

            assertEquals("personal", name.getAttribute("type"));
            assertEquals("family", family.getAttribute("type"));
            assertEquals("given", given.getAttribute("type"));
            assertEquals("code", role.getAttribute("type"));
            assertEquals("marcrelator", role.getAttribute("authority"));

            assertEquals(expected.get(i),
                    family.getTextContent() + "|" + given.getTextContent() + "|" + role.getTextContent());
        }
    }

    // [utest->req~export.mods.names~1]
    @Test
    void roundTripKeepsAuthorsAndEditorsInTheirFields(@TempDir Path tempDir) throws Exception {
        Map<StandardField, String> contributors = Map.of(
                StandardField.AUTHOR, "Sanders, Sandra and Smith, Jr., John and {Research and Development}",
                StandardField.EDITOR, "Flanders, Sam and Johnson, Alice",
                StandardField.TRANSLATOR, "Doe, Jane"
        );
        BibEntry entry = new BibEntry(StandardEntryType.Book);
        contributors.forEach(entry::withField);
        entry.withField(StandardField.AUTHOR, contributors.get(StandardField.AUTHOR) + " and others")
             .withField(StandardField.EDITOR, contributors.get(StandardField.EDITOR) + " and others");
        Path file = tempDir.resolve("contributors.xml");
        modsExportFormat.export(databaseContext, file, List.of(entry));

        var document = documentBuilderFactory.newDocumentBuilder().parse(file.toFile());
        String namespace = "http://www.loc.gov/mods/v3";
        var names = document.getElementsByTagNameNS(namespace, "name");
        assertEquals(6, names.getLength());

        Element personalName = (Element) names.item(1);
        Element suffix = (Element) personalName.getElementsByTagNameNS(namespace, "namePart").item(2);
        assertEquals("termsOfAddress", suffix.getAttribute("type"));
        assertEquals("Jr.", suffix.getTextContent());

        Element corporateName = (Element) names.item(2);
        assertEquals("corporate", corporateName.getAttribute("type"));
        var corporateParts = corporateName.getElementsByTagNameNS(namespace, "namePart");
        assertEquals(1, corporateParts.getLength());
        Element namePart = (Element) corporateParts.item(0);
        assertEquals("", namePart.getAttribute("type"));
        assertEquals("Research and Development", namePart.getTextContent());

        ModsImporter importer = new ModsImporter(mock(ImportFormatPreferences.class, Answers.RETURNS_DEEP_STUBS));
        try (var reader = Files.newBufferedReader(file)) {
            BibEntry imported = importer.importDatabase(reader).getDatabase().getEntries().getFirst();
            contributors.forEach((field, expectedNames) -> assertEquals(Optional.of(expectedNames), imported.getField(field)));
        }
    }

    // [utest->req~export.mods.names~1]
    @Test
    void exportsPatentAssigneeAsPatentHolder(@TempDir Path tempDir) throws Exception {
        BibEntry entry = new BibEntry(IEEETranEntryType.Patent)
                .withField(StandardField.ASSIGNEE, "{Example Research}");
        Path file = tempDir.resolve("patent.xml");
        modsExportFormat.export(databaseContext, file, List.of(entry));

        var document = documentBuilderFactory.newDocumentBuilder().parse(file.toFile());
        var roles = document.getElementsByTagNameNS("http://www.loc.gov/mods/v3", "roleTerm");

        assertEquals(1, roles.getLength());
        assertEquals("pth", roles.item(0).getTextContent());

        ModsImporter importer = new ModsImporter(mock(ImportFormatPreferences.class, Answers.RETURNS_DEEP_STUBS));
        try (var reader = Files.newBufferedReader(file)) {
            BibEntry imported = importer.importDatabase(reader).getDatabase().getEntries().getFirst();
            assertEquals(Optional.of("{Example Research}"), imported.getField(StandardField.HOLDER));
        }
    }

    static Stream<Arguments> contributorRoles() {
        return Stream.of(
                Arguments.of(StandardField.AFTERWORD, "waw"),
                Arguments.of(StandardField.ANNOTATOR, "ann"),
                Arguments.of(StandardField.ASSIGNEE, "asg"),
                Arguments.of(StandardField.AUTHOR, "aut"),
                Arguments.of(StandardField.COMMENTATOR, "cwt"),
                Arguments.of(StandardField.EDITOR, "edt"),
                Arguments.of(StandardField.FOREWORD, "wfw"),
                Arguments.of(StandardField.HOLDER, "pth"),
                Arguments.of(StandardField.INTRODUCTION, "win"),
                Arguments.of(StandardField.TRANSLATOR, "trl")
        );
    }

    // [utest->req~export.mods.names~1]
    @ParameterizedTest
    @MethodSource("contributorRoles")
    void exportNamesWithContributorRoles(
            StandardField field,
            String expectedRole,
            @TempDir Path tempDir) throws Exception {
        BibEntry entry = new BibEntry(StandardEntryType.Book)
                .withField(StandardField.TITLE, "Sands")
                .withField(field, "Sandra Sanders")
                .withField(StandardField.DATE, "2026")
                .withField(StandardField.PUBLISHER, "Sanders Academic");

        Path file = tempDir.resolve("names.xml");
        modsExportFormat.export(databaseContext, file, List.of(entry));

        var document = documentBuilderFactory.newDocumentBuilder().parse(file.toFile());
        String namespace = "http://www.loc.gov/mods/v3";
        var names = document.getElementsByTagNameNS(namespace, "name");

        assertEquals(1, names.getLength());

        Element name = (Element) names.item(0);
        var parts = name.getElementsByTagNameNS(namespace, "namePart");

        assertEquals(2, parts.getLength());

        Element family = (Element) parts.item(0);
        Element given = (Element) parts.item(1);
        Element role = (Element) name.getElementsByTagNameNS(namespace, "roleTerm").item(0);

        assertEquals("personal", name.getAttribute("type"));
        assertEquals("family", family.getAttribute("type"));
        assertEquals("given", given.getAttribute("type"));
        assertEquals("code", role.getAttribute("type"));
        assertEquals("marcrelator", role.getAttribute("authority"));

        assertEquals("Sanders", family.getTextContent());
        assertEquals("Sandra", given.getTextContent());
        assertEquals(expectedRole, role.getTextContent());
    }
}
