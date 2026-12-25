package org.jabref.logic.externalfiles;

import java.io.IOException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import org.jabref.logic.FilePreferences;
import org.jabref.logic.undo.JabRefUndoManager;
import org.jabref.logic.util.CurrentThreadTaskExecutor;
import org.jabref.logic.util.NotificationService;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.LinkedFile;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LocalFulltextAttacherTest {

    @TempDir
    private Path tempDir;

    private final FilePreferences filePreferences = mock(FilePreferences.class);
    private final NotificationService notificationService = mock(NotificationService.class);
    private final TaskExecutor taskExecutor = new CurrentThreadTaskExecutor();
    private final JabRefUndoManager undoManager = new JabRefUndoManager();
    private BibDatabaseContext databaseContext;

    @BeforeEach
    void setUp() {
        databaseContext = new BibDatabaseContext();
        // No file directory is configured, so copyOrMoveToDefaultDirectory returns false without throwing.
        when(filePreferences.getUserAndHost()).thenReturn("");
        when(filePreferences.shouldStoreFilesRelativeToBibFile()).thenReturn(false);
        when(filePreferences.getMainFileDirectory()).thenReturn(Optional.empty());
    }

    @Test
    void doesNotAttachWhenFileCannotBeMovedIntoLibraryDirectory() throws IOException {
        Path pdf = tempDir.resolve("fulltext.pdf");
        Files.createFile(pdf);
        URL fileUrl = pdf.toUri().toURL();
        BibEntry entry = new BibEntry().withCitationKey("Smith2024");

        LocalFulltextAttacher.attach(fileUrl, entry, databaseContext, filePreferences, taskExecutor, notificationService, undoManager);

        assertEquals(List.of(), entry.getFiles());
        verify(notificationService).notify(anyString());
    }

    @Test
    void copiesFileIntoLibraryDirectoryAndUndoRemovesTheLink() throws IOException {
        Path libraryDirectory = Files.createDirectory(tempDir.resolve("library"));
        when(filePreferences.getMainFileDirectory()).thenReturn(Optional.of(libraryDirectory));
        when(filePreferences.getFileDirectoryPattern()).thenReturn("");
        when(filePreferences.getFileNamePattern()).thenReturn("[citationkey]");
        Path pdf = Files.writeString(tempDir.resolve("fulltext.pdf"), "%PDF-1.4");
        BibEntry entry = new BibEntry().withCitationKey("Smith2024");

        LocalFulltextAttacher.attach(pdf.toUri().toURL(), entry, databaseContext, filePreferences, taskExecutor, notificationService, undoManager);

        assertEquals(List.of(new LinkedFile("", "Smith2024.pdf", "PDF")), entry.getFiles());
        assertTrue(Files.exists(libraryDirectory.resolve("Smith2024.pdf")));
        assertTrue(Files.exists(pdf), "the provider's file must be left to the provider");

        undoManager.undo();
        assertEquals(List.of(), entry.getFiles());
    }
}
