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
import org.jabref.logic.importer.fileformat.MsBibImporter;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.preferences.CliPreferences;
import org.jabref.logic.preferences.OwnerPreferences;
import org.jabref.logic.preferences.TimestampPreferences;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.util.DummyFileUpdateMonitor;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.mockito.Answers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@NullMarked
@ExtendWith(JavaFxExtension.class)
@ResourceLock("Localization.lang")
class ImportCommandTest {
    @TempDir Path tempDir;
    private DialogService dialogService;
    private ImportCommand command;

    @BeforeEach
    void setUp() {
        dialogService = mock(DialogService.class);
        CliPreferences preferences = mock(CliPreferences.class, Answers.RETURNS_DEEP_STUBS);
        when(preferences.getImporterPreferences().getCustomImporters()).thenReturn(FXCollections.emptyObservableSet());
        when(preferences.getBibEntryPreferences().getKeywordSeparator()).thenReturn(',');
        when(preferences.getOwnerPreferences()).thenReturn(OwnerPreferences.getDefault());
        when(preferences.getTimestampPreferences()).thenReturn(TimestampPreferences.getDefault());
        command = new ImportCommand(mock(LibraryTabContainer.class), ImportCommand.ImportMethod.AS_NEW,
                preferences, mock(StateManager.class), new DummyFileUpdateMonitor(), mock(TaskExecutor.class), dialogService);
    }

    @Test
    void rejectedExplicitWordImportReportsDiagnosticAndFailsTask() throws IOException {
        Path file = writeXml("rejected.xml", "<!DOCTYPE Sources><Sources/>");

        IOException exception = assertThrows(IOException.class, () -> importFiles(List.of(file)));
        assertEquals(Localization.lang("No entries found. Please make sure you are using the correct import filter."), exception.getLocalizedMessage());
        verify(dialogService).showWarningDialogAndWait(anyString(), contains("DOCTYPE"));
    }

    @Test
    void mixedBatchRetainsSuccessfulWordEntries() throws IOException {
        Path rejected = writeXml("rejected.xml", "<!DOCTYPE Sources><Sources/>");
        Path accepted = writeXml("accepted.xml", """
                <b:Sources xmlns:b="http://schemas.openxmlformats.org/officeDocument/2006/bibliography">
                  <b:Source><b:Tag>accepted</b:Tag><b:SourceType>Book</b:SourceType><b:Title>Accepted</b:Title></b:Source>
                </b:Sources>
                """);

        ParserResult result = importFiles(List.of(rejected, accepted));

        assertFalse(result.isInvalid());
        assertEquals(List.of("Accepted"), result.getDatabase().getEntries().stream()
                                                .map(entry -> entry.getField(StandardField.TITLE).orElseThrow()).toList());
        verify(dialogService).showWarningDialogAndWait(anyString(), contains("DOCTYPE"));
    }

    @Test
    void validEmptyWordBibliographyRemainsSuccessful() throws IOException {
        ParserResult result = importFiles(List.of(writeXml("empty.xml", "<Sources/>")));

        assertFalse(result.isInvalid());
        assertEquals(List.of(), result.getDatabase().getEntries());
    }

    @Test
    void warningsKeepSelectionPositionsAfterFailedImport() throws IOException {
        Path failed = Files.createFile(tempDir.resolve("empty.bib"));
        String missingComma = """
                @article{Key
                  title = {Example}
                }
                """;
        Path second = Files.writeString(Files.createDirectory(tempDir.resolve("a")).resolve("refs.bib"), missingComma);
        Path third = Files.writeString(Files.createDirectory(tempDir.resolve("b")).resolve("refs.bib"), missingComma);

        ParserResult result = command.doImport(List.of(failed, second, third), null);

        assertEquals(2, result.warnings().size());
        assertTrue(result.warnings().stream().anyMatch(warning -> warning.startsWith("[2] refs.bib: ")));
        assertTrue(result.warnings().stream().anyMatch(warning -> warning.startsWith("[3] refs.bib: ")));
    }

    @Test
    void reportsNoEntriesWhenAutoDetectionFailsForAllFiles() throws IOException {
        Path failed = Files.createFile(tempDir.resolve("empty.bib"));

        IOException exception = assertThrows(IOException.class, () -> command.doImport(List.of(failed), null));
        assertEquals(Localization.lang("No entries found. Please make sure you are using the correct import filter."), exception.getLocalizedMessage());
        verify(dialogService).showWarningDialogAndWait(anyString(), contains(Localization.lang("Please check your library file for wrong syntax.")));
    }

    private Path writeXml(String name, String content) throws IOException {
        return Files.writeString(tempDir.resolve(name), content);
    }

    private ParserResult importFiles(List<Path> files) throws IOException {
        return command.doImport(files, new MsBibImporter());
    }
}
