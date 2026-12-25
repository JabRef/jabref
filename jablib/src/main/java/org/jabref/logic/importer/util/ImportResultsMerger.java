package org.jabref.logic.importer.util;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

import org.jabref.logic.database.DatabaseMerger;
import org.jabref.logic.importer.ImportFormatReader;
import org.jabref.logic.importer.ImportFormatReader.ImportResult;
import org.jabref.logic.importer.ParserResult;
import org.jabref.logic.preferences.OwnerPreferences;
import org.jabref.logic.preferences.TimestampPreferences;
import org.jabref.logic.util.UpdateField;
import org.jabref.model.database.BibDatabase;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ImportResultsMerger {
    private static final Logger LOGGER = LoggerFactory.getLogger(ImportResultsMerger.class);
    private static final Pattern LOG_CONTROL_CHARACTERS = Pattern.compile("[\\p{Cc}\\p{Zl}\\p{Zp}]+");

    public static ParserResult mergeImportResults(
            List<@Nullable ImportResult> imports,
            Character keyWordSeparator,
            OwnerPreferences ownerPreferences,
            TimestampPreferences timestampPreferences) {
        BibDatabase resultDatabase = new BibDatabase();
        ParserResult result = new ParserResult(resultDatabase);

        for (int i = 0; i < imports.size(); i++) {
            ImportResult importResult = imports.get(i);
            if (importResult == null) {
                continue;
            }

            ParserResult parserResult = importResult.parserResult();
            Optional<String> fileName = parserResult.getPath().map(Path::getFileName).map(Path::toString);
            if (parserResult.hasWarnings()) {
                // ParserResult deduplicates by range and message, even when two files share a name.
                String prefix = imports.size() > 1
                                ? "[%d] ".formatted(i + 1) + fileName.map(name -> name + ": ").orElse("")
                                : "";
                String warningsForLog = prefix + String.join("; ", parserResult.warnings());
                LOGGER.warn("Imported library has errors: {}", LOG_CONTROL_CHARACTERS.matcher(warningsForLog).replaceAll(" "));
                parserResult.getWarningsMap().forEach((range, warning) -> result.addWarning(range, prefix + warning));
            }

            resultDatabase.insertEntries(parserResult.getDatabase().getEntries());

            if (ImportFormatReader.BIBTEX_FORMAT.equals(importResult.format())) {
                // additional treatment of BibTeX
                DatabaseMerger databaseMerger = new DatabaseMerger(keyWordSeparator);
                // Keep the string constants of the imported file, otherwise references such as "#venue#"
                // would later resolve to a different definition in the target library
                databaseMerger.mergeStrings(resultDatabase, parserResult.getDatabase());
                databaseMerger.mergeMetaData(
                        result.getMetaData(),
                        parserResult.getMetaData(),
                        fileName.orElse("unknown"),
                        parserResult.getDatabase().getEntries());
            }
        }

        // set timestamp and owner
        UpdateField.setAutomaticFields(resultDatabase.getEntries(), ownerPreferences, timestampPreferences);

        return result;
    }
}
