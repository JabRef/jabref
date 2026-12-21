package org.jabref.logic.importer.util;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.jabref.logic.importer.ImportFormatReader;
import org.jabref.logic.importer.ParserResult;
import org.jabref.logic.preferences.OwnerPreferences;
import org.jabref.logic.preferences.TimestampPreferences;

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
    void mergeImportResultsPreservesWarnings() {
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
        assertEquals(List.of("Invalid citation key", "Missing comma"),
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
}
