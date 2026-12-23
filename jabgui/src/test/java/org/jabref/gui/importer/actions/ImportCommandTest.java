package org.jabref.gui.importer.actions;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import javafx.collections.FXCollections;

import org.jabref.gui.DialogService;
import org.jabref.gui.LibraryTabContainer;
import org.jabref.gui.StateManager;
import org.jabref.gui.testutils.JavaFxExtension;
import org.jabref.logic.importer.ParserResult;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.preferences.CliPreferences;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.model.util.DummyFileUpdateMonitor;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Answers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@NullMarked
@ExtendWith(JavaFxExtension.class)
class ImportCommandTest {
    private final DialogService dialogService = mock(DialogService.class);

    private ImportCommand createCommand() {
        CliPreferences preferences = mock(CliPreferences.class, Answers.RETURNS_DEEP_STUBS);
        when(preferences.getImporterPreferences().getCustomImporters()).thenReturn(FXCollections.emptyObservableSet());
        return new ImportCommand(
                mock(LibraryTabContainer.class),
                ImportCommand.ImportMethod.AS_NEW,
                preferences,
                mock(StateManager.class),
                new DummyFileUpdateMonitor(),
                mock(TaskExecutor.class),
                dialogService);
    }

    @Test
    void warningsKeepSelectionPositionsAfterFailedImport(@TempDir Path directory) throws IOException {
        Path failed = Files.createFile(directory.resolve("empty.bib"));
        String missingComma = """
                @article{Key
                  title = {Example}
                }
                """;
        Path second = Files.writeString(Files.createDirectory(directory.resolve("a")).resolve("refs.bib"), missingComma);
        Path third = Files.writeString(Files.createDirectory(directory.resolve("b")).resolve("refs.bib"), missingComma);

        ParserResult result = createCommand().doImport(List.of(failed, second, third), null);

        assertEquals(2, result.warnings().size());
        assertTrue(result.warnings().stream().anyMatch(warning -> warning.startsWith("[2] refs.bib: ")));
        assertTrue(result.warnings().stream().anyMatch(warning -> warning.startsWith("[3] refs.bib: ")));
    }

    @Test
    void reportsNoEntriesWhenAllImportsFail(@TempDir Path directory) throws IOException {
        Path failed = Files.createFile(directory.resolve("empty.bib"));

        ParserResult result = createCommand().doImport(List.of(failed), null);

        assertTrue(result.getDatabase().getEntries().isEmpty());
        verify(dialogService).showWarningDialogAndWait(
                Localization.lang("Import error"),
                Localization.lang("No entries found. Please make sure you are using the correct import filter."));
    }
}
