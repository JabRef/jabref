package org.jabref.gui.fieldeditors.contextmenu;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;

import org.jabref.gui.DialogService;
import org.jabref.gui.StateManager;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.fieldeditors.LinkedFileViewModel;
import org.jabref.gui.fieldeditors.LinkedFilesEditorViewModel;
import org.jabref.gui.frame.ExternalApplicationsPreferences;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.testutils.JavaFxExtension;
import org.jabref.logic.FilePreferences;
import org.jabref.logic.bibtex.FieldPreferences;
import org.jabref.logic.citationkeypattern.CitationKeyPatternPreferences;
import org.jabref.logic.importer.ImportFormatPreferences;
import org.jabref.logic.importer.ImporterPreferences;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.undo.UndoManager;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.database.FileDirectories;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.LinkedFile;
import org.jabref.model.util.FileUpdateMonitor;

import com.tobiasdiez.easybind.optional.ObservableOptionalValue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Answers;

import static org.jabref.gui.testutils.JavaFxExtension.invokeAndWait;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(JavaFxExtension.class)
class ContextMenuFactoryTest {

    private FilePreferences filePreferences;
    private BibDatabaseContext bibDatabaseContext;
    private ContextMenuFactory factory;

    @BeforeEach
    @SuppressWarnings("unchecked")
    public void setUp() {
        GuiPreferences guiPreferences = mock(GuiPreferences.class, Answers.RETURNS_DEEP_STUBS);
        ImportFormatPreferences importFormatPreferences = mock(ImportFormatPreferences.class, Answers.RETURNS_DEEP_STUBS);
        ObservableOptionalValue<BibEntry> bibEntry = (ObservableOptionalValue<BibEntry>) mock(ObservableOptionalValue.class);
        when(bibEntry.getValue()).thenReturn(Optional.of(new BibEntry()));

        bibDatabaseContext = mock(BibDatabaseContext.class);
        filePreferences = mock(FilePreferences.class, Answers.RETURNS_DEEP_STUBS);

        when(guiPreferences.getImportFormatPreferences()).thenReturn(importFormatPreferences);
        when(guiPreferences.getFilePreferences()).thenReturn(filePreferences);
        when(guiPreferences.getExternalApplicationsPreferences()).thenReturn(mock(ExternalApplicationsPreferences.class, Answers.RETURNS_DEEP_STUBS));
        when(guiPreferences.getImporterPreferences()).thenReturn(mock(ImporterPreferences.class, Answers.RETURNS_DEEP_STUBS));
        when(guiPreferences.getCitationKeyPatternPreferences()).thenReturn(mock(CitationKeyPatternPreferences.class, Answers.RETURNS_DEEP_STUBS));
        when(guiPreferences.getImporterPreferences().getCustomImporters()).thenReturn(FXCollections.emptyObservableSet());
        FieldPreferences fieldPreferences = mock(FieldPreferences.class);
        when(fieldPreferences.getNonWrappableFields()).thenReturn(FXCollections.emptyObservableList());
        when(guiPreferences.getFieldPreferences()).thenReturn(fieldPreferences);
        when(filePreferences.getMainFileDirectory()).thenReturn(Optional.of(Path.of("/main")));
        when(bibDatabaseContext.getAllFileDirectories(filePreferences))
                .thenReturn(new FileDirectories(Path.of("/user"), Path.of("/library"), Path.of("/main")));
        when(bibDatabaseContext.getDatabaseDirectory()).thenReturn(Optional.of(Path.of("/bib")));

        factory = new ContextMenuFactory(
                mock(DialogService.class),
                guiPreferences,
                bibDatabaseContext,
                bibEntry,
                mock(LinkedFilesEditorViewModel.class),
                mock(TaskExecutor.class),
                mock(FileUpdateMonitor.class),
                mock(UndoManager.class),
                mock(StateManager.class),
                mock(NativeDesktop.class)
        );
    }

    @Test
    void createMenuForSelectionNull() {
        invokeAndWait(() -> {
            assertThrows(NullPointerException.class, () -> factory.createMenuForSelection(null),
                    "Factory should reject null selection");
        });
    }

    @Test
    void createMenuForSelectionEmpty() {
        invokeAndWait(() -> {
            ObservableList<LinkedFileViewModel> emptySelection = FXCollections.observableArrayList();
            ContextMenu contextMenu = factory.createMenuForSelection(emptySelection);

            assertNotNull(contextMenu);
            assertTrue(contextMenu.getItems().isEmpty(), "Menu should be empty for empty selection");
        });
    }

    @Test
    void createMenuForSingleOfflineFile() {
        invokeAndWait(() -> {
            LinkedFileViewModel offlineExistingFileViewModel = mockOfflineExistingFileViewModel(
                    bibDatabaseContext, filePreferences, ""
            );

            ObservableList<LinkedFileViewModel> singleSelection = FXCollections.observableArrayList(offlineExistingFileViewModel);

            ContextMenu contextMenu = factory.createMenuForSelection(singleSelection);

            assertNotNull(contextMenu);
            assertFalse(contextMenu.getItems().isEmpty(), "Single-selection menu should not be empty");
        });
    }

    @Test
    void autoFoundFileOffersLinkInsteadOfRemoveLink() {
        invokeAndWait(() -> {
            LinkedFileViewModel autoFoundFileViewModel = mockOfflineExistingFileViewModel(bibDatabaseContext, filePreferences, "");
            when(autoFoundFileViewModel.isAutomaticallyFound()).thenReturn(true);

            ContextMenu contextMenu = factory.createMenuForSelection(FXCollections.observableArrayList(autoFoundFileViewModel));

            List<String> texts = contextMenu.getItems().stream().map(MenuItem::getText).toList();
            assertTrue(texts.contains(Localization.lang("Link file")));
            assertFalse(texts.contains(Localization.lang("Remove link")));
        });
    }

    @Test
    void createMenuForOfflineAndOnlineFilesMixed() {
        invokeAndWait(() -> {
            LinkedFileViewModel offlineExistingFileViewModel = mockOfflineExistingFileViewModel(
                    bibDatabaseContext, filePreferences, "https://example.com/file.pdf"
            );
            LinkedFileViewModel onlineFileViewModel = mockOnlineFileViewModel();

            ObservableList<LinkedFileViewModel> multiSelection = FXCollections.observableArrayList(
                    List.of(offlineExistingFileViewModel, onlineFileViewModel)
            );

            ContextMenu contextMenu = factory.createMenuForSelection(multiSelection);

            assertNotNull(contextMenu);
            assertFalse(contextMenu.getItems().isEmpty(),
                    "Multi-selection menu should not be empty");
            assertTrue(containsMenuItemWithText(contextMenu, "Remove link"),
                    "Menu should contain 'Remove link' in multi-selection");
            assertTrue(containsMenuItemWithText(contextMenu, "Copy linked file"),
                    "Menu should contain 'Copy linked file' item");
        });
    }

    private static boolean containsMenuItemWithText(ContextMenu contextMenu, String expectedFragment) {
        return contextMenu.getItems().stream()
                          .map(MenuItem::getText)
                          .filter(Objects::nonNull)
                          .anyMatch(text -> text.contains(expectedFragment));
    }

    private static LinkedFileViewModel mockOfflineExistingFileViewModel(BibDatabaseContext bibDatabaseContext,
                                                                        FilePreferences filePreferences,
                                                                        String sourceUrl) {
        LinkedFile modelLinkedFile = mock(LinkedFile.class, Answers.RETURNS_DEEP_STUBS);
        when(modelLinkedFile.isOnlineLink()).thenReturn(false);
        when(modelLinkedFile.findIn(bibDatabaseContext, filePreferences)).thenReturn(Optional.of(Path.of("dummy.pdf")));
        when(modelLinkedFile.linkProperty()).thenReturn(new SimpleStringProperty("dummy.pdf"));
        when(modelLinkedFile.getSourceUrl()).thenReturn(sourceUrl == null ? "" : sourceUrl);
        when(modelLinkedFile.sourceUrlProperty()).thenReturn(new SimpleStringProperty(sourceUrl == null ? "" : sourceUrl));

        LinkedFileViewModel fileViewModel = mock(LinkedFileViewModel.class, Answers.RETURNS_DEEP_STUBS);
        when(fileViewModel.getFile()).thenReturn(modelLinkedFile);
        when(fileViewModel.isGeneratedPathSameAsOriginal()).thenReturn(false);
        when(fileViewModel.isGeneratedNameSameAsOriginal()).thenReturn(false);
        return fileViewModel;
    }

    private static LinkedFileViewModel mockOnlineFileViewModel() {
        LinkedFile modelLinkedFile = mock(LinkedFile.class, Answers.RETURNS_DEEP_STUBS);
        when(modelLinkedFile.isOnlineLink()).thenReturn(true);
        when(modelLinkedFile.findIn(any(), any())).thenReturn(Optional.empty());
        when(modelLinkedFile.linkProperty()).thenReturn(new SimpleStringProperty("https://host/file2.pdf"));
        when(modelLinkedFile.getSourceUrl()).thenReturn("https://host/file2.pdf");
        when(modelLinkedFile.sourceUrlProperty()).thenReturn(new SimpleStringProperty("https://host/file2.pdf"));

        LinkedFileViewModel fileViewModel = mock(LinkedFileViewModel.class, Answers.RETURNS_DEEP_STUBS);
        when(fileViewModel.getFile()).thenReturn(modelLinkedFile);
        when(fileViewModel.isGeneratedPathSameAsOriginal()).thenReturn(false);
        when(fileViewModel.isGeneratedNameSameAsOriginal()).thenReturn(false);
        return fileViewModel;
    }
}
