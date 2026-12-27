package org.jabref.gui.collab;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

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

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ChangeScanner {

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
            Optional<Path> path = database.getDatabasePath();
            return path.isPresent() ? getDatabaseChanges(path.orElseThrow()) : List.of();
        } catch (IOException e) {
            LOGGER.warn("Error while parsing changed file.", e);
            return List.of();
        }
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
        ParserResult result = parse(fileToCompare);
        return result.isInvalid() || result.isEmpty() ? List.of() : compare(result);
    }

    /// A recoverable parse error can leave a usable library with some entries missing. Reject that comparison
    /// because the merge would otherwise treat the skipped entries as deletions on disk.
    ///
    /// @return an empty optional if the file could not be compared, or the changes found in a complete comparison
    // [impl->req~ux.external-library-changes.skipped-entries~1]
    Optional<List<DatabaseChange>> scanFile(Path path) throws IOException {
        ParserResult result = parse(path);
        if (result.isInvalid() || result.hasSkippedEntries()) {
            return Optional.empty();
        }

        return Optional.of(compare(result));
    }

    private ParserResult parse(Path path) throws IOException {
        ImportFormatPreferences importFormatPreferences = preferences.getImportFormatPreferences();
        return OpenDatabase.loadDatabase(path, importFormatPreferences, new DummyFileUpdateMonitor());
    }

    private List<DatabaseChange> compare(ParserResult result) {
        BibDatabaseContext databaseOnDisk = result.getDatabaseContext();
        return DatabaseChangeList.compareAndGetChanges(database, databaseOnDisk, entryTypesManager, databaseChangeResolverFactory);
    }
}
