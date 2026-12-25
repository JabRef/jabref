package org.jabref.gui.collab;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;

import org.jabref.gui.DialogService;
import org.jabref.gui.StateManager;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.logic.importer.ImportFormatPreferences;
import org.jabref.logic.importer.OpenDatabase;
import org.jabref.logic.importer.ParserResult;
import org.jabref.logic.sync.LibraryBaseline;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntryTypesManager;
import org.jabref.model.util.DummyFileUpdateMonitor;

import org.jspecify.annotations.NullMarked;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@NullMarked
public class ChangeScanner {

    /// The library file was parsed, but its content is not a library, for example because of merge conflict markers.
    public static class UnreadableLibraryFileException extends IOException {
        public UnreadableLibraryFileException(Path file) {
            super("Library file cannot be parsed: " + file);
        }
    }

    private static final Logger LOGGER = LoggerFactory.getLogger(ChangeScanner.class);
    private final BibDatabaseContext database;
    private final GuiPreferences preferences;
    private final BibEntryTypesManager entryTypesManager;

    private final DatabaseChangeResolverFactory databaseChangeResolverFactory;

    public ChangeScanner(BibDatabaseContext database,
                         DialogService dialogService,
                         GuiPreferences preferences,
                         BibEntryTypesManager entryTypesManager,
                         StateManager stateManager,
                         NativeDesktop nativeDesktop) {
        this.database = database;
        this.preferences = preferences;
        this.entryTypesManager = entryTypesManager;
        this.databaseChangeResolverFactory = new DatabaseChangeResolverFactory(dialogService, database, preferences, stateManager, nativeDesktop);
    }

    public List<DatabaseChange> scanForChanges() {
        try {
            return scanForChanges(() -> true).orElse(List.of());
        } catch (IOException e) {
            LOGGER.warn("Error while parsing changed file.", e);
            return List.of();
        }
    }

    /// @param readyToParse consulted right before the file is parsed, e.g. to wait until a sync client has finished writing it; `false` abandons the scan
    /// @return the changes, or empty when the scan was abandoned
    /// @throws IOException when the file could not be read or parsed; unlike no changes, a failed read must be retried
    public Optional<List<DatabaseChange>> scanForChanges(BooleanSupplier readyToParse) throws IOException {
        if (database.getDatabasePath().isEmpty()) {
            return Optional.of(List.of());
        }
        if (!readyToParse.getAsBoolean()) {
            return Optional.empty();
        }
        Path path = database.getDatabasePath().get();
        ParserResult result = load(path);
        if (result.isInvalid()) {
            // No changes would mark the file as handled, and the next save would overwrite it
            throw new UnreadableLibraryFileException(path);
        }
        return Optional.of(compare(result));
    }

    /// The differences between the in-memory library and the given file, e.g. a conflicted copy left by a sync client.
    ///
    /// @throws IOException when the file cannot be read or parsed; unlike for the library file itself, an unreadable copy must not pass as "nothing to merge"
    public List<DatabaseChange> scanFile(Path file) throws IOException {
        ParserResult result = OpenDatabase.loadDatabase(file, preferences.getImportFormatPreferences(), new DummyFileUpdateMonitor());
        if (result.isInvalid()) {
            throw new IOException("Could not parse " + file + ": " + result.getErrorMessage());
        }
        return DatabaseChangeList.compareAndGetChanges(database, result.getDatabaseContext(), entryTypesManager, databaseChangeResolverFactory);
    }

    /// @return the given external changes sorted by the side they happened on, see [ChangeTriage#triage]
    public ChangeTriage.Triage triage(LibraryBaseline baseline, List<DatabaseChange> changes) {
        return ChangeTriage.triage(baseline, changes, database, databaseChangeResolverFactory);
    }

    /// @return what is left to be reviewed, see [ChangeTriage#changesToReview]
    public List<DatabaseChange> changesToReview(ChangeTriage.Triage triage) {
        return ChangeTriage.changesToReview(triage, database, databaseChangeResolverFactory);
    }

    public List<DatabaseChange> getDatabaseChanges(Path fileToCompare) throws IOException {
        return compare(load(fileToCompare));
    }

    private ParserResult load(Path fileToCompare) throws IOException {
        ImportFormatPreferences importFormatPreferences = preferences.getImportFormatPreferences();
        return OpenDatabase.loadDatabase(fileToCompare, importFormatPreferences, new DummyFileUpdateMonitor());
    }

    private List<DatabaseChange> compare(ParserResult result) {
        if (result.isInvalid() || result.isEmpty()) {
            return List.of();
        }

        BibDatabaseContext databaseOnDisk = result.getDatabaseContext();
        return DatabaseChangeList.compareAndGetChanges(database, databaseOnDisk, entryTypesManager, databaseChangeResolverFactory);
    }
}
