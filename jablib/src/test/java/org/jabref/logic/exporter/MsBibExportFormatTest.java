package org.jabref.logic.exporter;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import javax.xml.parsers.ParserConfigurationException;

import org.jabref.logic.msbib.MSBibDatabase;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.api.parallel.ResourceLock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.when;

@Execution(ExecutionMode.SAME_THREAD)
@ResourceLock("exporter")
public class MsBibExportFormatTest {

    public BibDatabaseContext databaseContext;
    public MSBibExporter msBibExportFormat;

    @BeforeEach
    void setUp() {
        databaseContext = new BibDatabaseContext();
        msBibExportFormat = new MSBibExporter();
    }

    @Test
    void failedDomConstructionPreservesDestination(@TempDir Path tempDir) throws IOException {
        Path destination = tempDir.resolve("existing.xml");
        Files.writeString(destination, "existing bibliography");
        try (var databases = mockConstruction(MSBibDatabase.class, (database, _) ->
                when(database.getDomForExport()).thenThrow(new ParserConfigurationException("Cannot construct DOM")))) {
            assertThrows(SaveException.class, () -> msBibExportFormat.export(databaseContext, destination, List.of(new BibEntry())));
            assertEquals(1, databases.constructed().size());
        }
        assertEquals("existing bibliography", Files.readString(destination));
    }

    @Test
    final void performExportWithNoEntry(@TempDir Path tempFile) throws IOException, SaveException {
        Path path = tempFile.resolve("ThisIsARandomlyNamedFile");
        Files.createFile(path);
        List<BibEntry> entries = List.of();
        msBibExportFormat.export(databaseContext, path, entries);
        assertEquals(List.of(), Files.readAllLines(path));
    }
}
