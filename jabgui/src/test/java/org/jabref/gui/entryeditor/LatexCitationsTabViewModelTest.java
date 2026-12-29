package org.jabref.gui.entryeditor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.jabref.gui.DialogService;
import org.jabref.gui.LibraryTab;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.testutils.JavaFxExtension;
import org.jabref.gui.util.DirectoryMonitor;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.texparser.Citation;

import org.apache.commons.io.monitor.FileAlterationListener;
import org.apache.commons.io.monitor.FileAlterationObserver;
import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Answers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@NullMarked
@ExtendWith(JavaFxExtension.class)
class LatexCitationsTabViewModelTest {

    @Test
    void citationsReportedWhileBindingAreListedOnce(@TempDir Path latexDirectory) throws IOException {
        String line = "Text \\cite{Key}.";
        Path latexFile = Files.writeString(latexDirectory.resolve("paper.tex"), line);

        GuiPreferences preferences = mock(GuiPreferences.class, Answers.RETURNS_DEEP_STUBS);
        when(preferences.getFilePreferences().getUserAndHost()).thenReturn("user-host");
        when(preferences.getFilePreferences().getWorkingDirectory()).thenReturn(latexDirectory);
        LibraryTab libraryTab = mock(LibraryTab.class);
        when(libraryTab.getBibDatabaseContext()).thenReturn(new BibDatabaseContext());

        // The monitor polls in its own thread, so it can report the files before the binding is finished
        DirectoryMonitor directoryMonitor = mock(DirectoryMonitor.class);
        doAnswer(invocation -> {
            FileAlterationObserver observer = invocation.getArgument(0);
            observer.addListener(invocation.getArgument(1));
            observer.checkAndNotify();
            return null;
        }).when(directoryMonitor).addObserver(any(FileAlterationObserver.class), any(FileAlterationListener.class));

        LatexCitationsTabViewModel viewModel = new LatexCitationsTabViewModel(preferences, mock(DialogService.class), directoryMonitor);
        JavaFxExtension.invokeAndWait(() -> viewModel.bindToEntry(libraryTab, new BibEntry().withCitationKey("Key")));
        JavaFxExtension.awaitEvents();

        assertEquals(List.of(new Citation(latexFile, 1, 11, 14, line)), viewModel.getCitationList());
    }
}
