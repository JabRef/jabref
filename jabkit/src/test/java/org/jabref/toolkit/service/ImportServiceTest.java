package org.jabref.toolkit.service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import org.jabref.logic.importer.ParserResult;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.database.BibDatabaseMode;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.StandardField;
import org.jabref.toolkit.commands.AbstractJabKitTest;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ImportServiceTest extends AbstractJabKitTest {

    @Test
    void importBibtexFile() throws Exception {
        Path source = getClassResourceAsPath("origin.bib").toAbsolutePath();
        ParserResult parserResult = ImportService.importBibTexFile(source, preferences, true);

        BibDatabase database = parserResult.getDatabase();
        assertTrue(database.getEntries().size() > 1);
        database.getEntries().forEach(entry -> assertTrue(entry.getField(StandardField.TITLE).isPresent()));
    }

    @Test
    void importFileWithAutoDetection() throws Exception {
        Path source = getClassResourceAsPath("origin.bib").toAbsolutePath();
        ParserResult parserResult = ImportService.importFile(source, "*", preferences, true);

        BibDatabase database = parserResult.getDatabase();
        assertTrue(database.getEntries().size() > 1);
        database.getEntries().forEach(entry -> assertTrue(entry.getField(StandardField.TITLE).isPresent()));
    }

    @Test
    void autoDetectionReadsBibFileAsBibtexWhenContentMatchesIsi(@TempDir Path tempDir) throws Exception {
        Path source = tempDir.resolve("library.bib");
        Files.writeString(source, """
                @inproceedings{Doe1999,
                  author = {Doe, Jane},
                  booktitle = {Proceedings IEEE VR 1999}
                }

                @article{Roe2020,
                  author = {Roe, Rick}
                }
                """);

        ParserResult parserResult = ImportService.importFile(source, "*", preferences, true);

        List<Optional<String>> citationKeys = parserResult.getDatabase().getEntries().stream()
                                                          .map(BibEntry::getCitationKey)
                                                          .toList();
        assertEquals(List.of(Optional.of("Doe1999"), Optional.of("Roe2020")), citationKeys);
    }

    @Test
    void autoDetectionReadsBibFileWithoutEntries(@TempDir Path tempDir) throws Exception {
        Path source = tempDir.resolve("library.bib");
        Files.writeString(source, "@Comment{jabref-meta: databaseType:biblatex;}");

        ParserResult parserResult = ImportService.importFile(source, "*", preferences, true);

        assertEquals(Optional.of(BibDatabaseMode.BIBLATEX), parserResult.getMetaData().getMode());
    }
}
