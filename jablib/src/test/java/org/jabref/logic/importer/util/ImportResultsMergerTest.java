package org.jabref.logic.importer.util;

import java.util.List;

import org.jabref.logic.importer.ImportFormatReader;
import org.jabref.logic.importer.ParserResult;
import org.jabref.logic.preferences.OwnerPreferences;
import org.jabref.logic.preferences.TimestampPreferences;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
}
