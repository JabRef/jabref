package org.jabref.logic.importer.util;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import org.jabref.logic.importer.ImportFormatReader;
import org.jabref.logic.importer.ParserResult;
import org.jabref.logic.preferences.OwnerPreferences;
import org.jabref.logic.preferences.TimestampPreferences;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibtexString;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.types.StandardEntryType;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

@NullMarked
class ImportResultsMergerTest {

    @Test
    void mergeImportResultsPreservesWarningsWithoutFilePaths() {
        ParserResult firstResult = new ParserResult();
        firstResult.addWarning("Missing comma");

        ParserResult secondResult = new ParserResult();
        secondResult.addWarning("Invalid citation key");

        List<ImportFormatReader.ImportResult> imports = List.of(
                new ImportFormatReader.ImportResult("RIS", firstResult),
                new ImportFormatReader.ImportResult("RIS", secondResult));

        ParserResult mergedResult = ImportResultsMerger.mergeImportResults(
                imports,
                ',',
                mock(OwnerPreferences.class),
                mock(TimestampPreferences.class));

        assertEquals(2, mergedResult.warnings().size());
        assertEquals(List.of("[1] Missing comma", "[2] Invalid citation key"),
                mergedResult.warnings().stream().sorted().toList());
    }

    @Test
    void mergeImportResultsPreservesIdenticalWarningsAtTheSamePositionInDifferentFiles() {
        ParserResult.Range range = new ParserResult.Range(1, 19);
        String warning = "Missing comma";
        ParserResult firstResult = new ParserResult();
        firstResult.setPath(Path.of("first", "refs.bib"));
        firstResult.addWarning(range, warning);
        ParserResult secondResult = new ParserResult();
        secondResult.setPath(Path.of("second", "refs.bib"));
        secondResult.addWarning(range, warning);

        List<ImportFormatReader.ImportResult> imports = List.of(
                new ImportFormatReader.ImportResult(ImportFormatReader.BIBTEX_FORMAT, firstResult),
                new ImportFormatReader.ImportResult(ImportFormatReader.BIBTEX_FORMAT, secondResult));

        ParserResult mergedResult = ImportResultsMerger.mergeImportResults(
                imports,
                ',',
                mock(OwnerPreferences.class),
                mock(TimestampPreferences.class));

        assertEquals(List.of("[1] refs.bib: Missing comma", "[2] refs.bib: Missing comma"),
                mergedResult.getWarningsMap().get(range).stream().sorted().toList());
    }

    @Test
    void mergeBibtexImportsPreservesWarningsWithoutPathOrFileName() {
        ParserResult withoutPath = new ParserResult();
        withoutPath.addWarning("Missing comma");
        ParserResult rootPath = new ParserResult();
        rootPath.setPath(Path.of("").toAbsolutePath().getRoot());
        rootPath.addWarning("Missing comma");

        List<ImportFormatReader.ImportResult> imports = List.of(
                new ImportFormatReader.ImportResult(ImportFormatReader.BIBTEX_FORMAT, withoutPath),
                new ImportFormatReader.ImportResult(ImportFormatReader.BIBTEX_FORMAT, rootPath));

        ParserResult mergedResult = ImportResultsMerger.mergeImportResults(
                imports,
                ',',
                mock(OwnerPreferences.class),
                mock(TimestampPreferences.class));

        assertEquals(List.of("[1] Missing comma", "[2] Missing comma"),
                mergedResult.warnings().stream().sorted().toList());
    }

    @Test
    @ResourceLock(Resources.SYSTEM_ERR)
    void mergeImportResultsSanitizesOnlyTheLoggedWarning() {
        String warning = "Missing\r\ncomma\tat\u2028line\u20291";
        ParserResult parserResult = new ParserResult();
        parserResult.addWarning(warning);
        List<ImportFormatReader.ImportResult> imports = List.of(new ImportFormatReader.ImportResult("RIS", parserResult));

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        PrintStream originalError = System.err;
        ParserResult mergedResult;
        try (PrintStream capturedError = new PrintStream(output, true, StandardCharsets.UTF_8)) {
            System.setErr(capturedError);
            mergedResult = ImportResultsMerger.mergeImportResults(
                    imports,
                    ',',
                    mock(OwnerPreferences.class),
                    mock(TimestampPreferences.class));
        } finally {
            System.setErr(originalError);
        }

        assertTrue(output.toString(StandardCharsets.UTF_8).contains("Imported library has errors: Missing comma at line 1"));
        assertEquals(List.of(warning), mergedResult.warnings());
    }

    @Test
    void mergeImportResultsKeepsStringConstantsOfBibtexImport() {
        BibEntry entry = new BibEntry(StandardEntryType.Article)
                .withField(StandardField.JOURNAL, "#venue#");
        BibDatabase importedDatabase = new BibDatabase(List.of(entry));
        importedDatabase.addString(new BibtexString("venue", "Journal of Computer Science"));

        ParserResult result = ImportResultsMerger.mergeImportResults(
                List.of(new ImportFormatReader.ImportResult(ImportFormatReader.BIBTEX_FORMAT, new ParserResult(importedDatabase))),
                ',',
                mock(OwnerPreferences.class),
                mock(TimestampPreferences.class));

        assertEquals(Optional.of("Journal of Computer Science"),
                result.getDatabase().getStringByName("venue").map(BibtexString::getContent));
        assertEquals(Optional.of("#venue#"), entry.getField(StandardField.JOURNAL));
    }
}
