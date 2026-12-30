package org.jabref.gui.dialogs;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import org.jabref.gui.DialogService;
import org.jabref.gui.JabRefGuiStateManager;
import org.jabref.gui.LibraryTab;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.undo.HeadlessGuiUndoManager;
import org.jabref.logic.git.util.GitHandlerRegistry;
import org.jabref.logic.journals.JournalAbbreviationRepository;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.logic.util.io.FileSnapshot;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryTypesManager;

import com.airhacks.afterburner.injection.Injector;
import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@NullMarked
class AutosaveUiManagerTest {

    @BeforeEach
    void setUp() {
        Injector.setModelOrService(GitHandlerRegistry.class, mock(GitHandlerRegistry.class));
        Injector.setModelOrService(TaskExecutor.class, mock(TaskExecutor.class));
        Injector.setModelOrService(NativeDesktop.class, mock(NativeDesktop.class));
    }

    @AfterEach
    void tearDown() {
        Injector.forgetAll();
    }

    // [utest->req~jabgui.autosaveandbackup.preserve-external-edits~1]
    // [utest->req~jabgui.autosaveandbackup.direct-save-callback~1]
    @Test
    void autosaveOfAnExternallyChangedFileIsDeferred(@TempDir Path tempDir) throws IOException {
        Path file = tempDir.resolve("library.bib");
        Files.writeString(file, "@article{Key}");
        FileSnapshot loadedState = Optional.ofNullable(FileSnapshot.read(file)).orElseThrow();
        String externalEdit = "@article{Key, title = {External edit}}";
        Files.writeString(file, externalEdit);
        BibDatabaseContext context = new BibDatabaseContext(new BibDatabase(List.of(new BibEntry().withCitationKey("Key"))));
        context.setDatabasePath(file);
        LibraryTab libraryTab = mock(LibraryTab.class);
        when(libraryTab.getBibDatabaseContext()).thenReturn(context);
        when(libraryTab.getAutosaveFileState()).thenReturn(Optional.of(loadedState));
        JabRefGuiStateManager stateManager = mock(JabRefGuiStateManager.class);
        HeadlessGuiUndoManager undoManager = new HeadlessGuiUndoManager();
        undoManager.markChanged();
        when(stateManager.getUndoManager(context)).thenReturn(undoManager);
        AutosaveUiManager autosaveUiManager = new AutosaveUiManager(
                libraryTab,
                mock(DialogService.class),
                mock(GuiPreferences.class),
                new BibEntryTypesManager(),
                stateManager,
                mock(JournalAbbreviationRepository.class));

        assertTrue(autosaveUiManager.save());
        assertEquals(externalEdit, Files.readString(file));
    }
}
