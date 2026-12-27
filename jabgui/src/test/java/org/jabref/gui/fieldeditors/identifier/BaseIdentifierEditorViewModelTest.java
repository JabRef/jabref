package org.jabref.gui.fieldeditors.identifier;

import java.io.IOException;
import java.util.stream.Stream;

import org.jabref.gui.DialogService;
import org.jabref.gui.StateManager;
import org.jabref.gui.autocompleter.SuggestionProvider;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.logic.importer.FetcherException;
import org.jabref.logic.importer.IdFetcher;
import org.jabref.logic.integrity.FieldCheckers;
import org.jabref.logic.undo.UndoManager;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.model.entry.identifier.DOI;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@NullMarked
class BaseIdentifierEditorViewModelTest {

    private final DialogService dialogService = mock(DialogService.class);
    private final DoiIdentifierEditorViewModel viewModel = new DoiIdentifierEditorViewModel(
            mock(SuggestionProvider.class),
            mock(FieldCheckers.class),
            dialogService,
            mock(TaskExecutor.class),
            mock(GuiPreferences.class),
            mock(UndoManager.class),
            mock(StateManager.class),
            mock(NativeDesktop.class));

    @ParameterizedTest
    @MethodSource
    void fetchingErrorIsShownToUser(Exception exception, String expectedMessage) {
        IdFetcher<DOI> fetcher = mock();
        when(fetcher.getName()).thenReturn("Crossref");

        viewModel.handleIdentifierFetchingError(exception, fetcher);

        verify(dialogService).showWarningDialogAndWait("Look up Crossref", expectedMessage);
    }

    static Stream<Arguments> fetchingErrorIsShownToUser() {
        return Stream.of(
                Arguments.of(new FetcherException("no cause"), "Error occurred no cause"),
                Arguments.of(new FetcherException("outer", new IOException("inner")), "Error occurred inner"),
                Arguments.of(new FetcherException("outer", new IOException()), "Error occurred java.io.IOException")
        );
    }
}
