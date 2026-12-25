package org.jabref.gui.frame;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import javafx.beans.property.SimpleBooleanProperty;
import javafx.collections.FXCollections;

import org.jabref.gui.DialogService;
import org.jabref.gui.LibraryTab;
import org.jabref.gui.LibraryTabContainer;
import org.jabref.gui.StateManager;
import org.jabref.gui.clipboard.ClipBoardManager;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.importer.actions.OpenDatabaseAction;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.testutils.JavaFxTest;
import org.jabref.gui.undo.GuiUndoManager;
import org.jabref.logic.ai.AiService;
import org.jabref.logic.importer.ParserResult;
import org.jabref.logic.shared.DatabaseLocation;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntryTypesManager;
import org.jabref.model.util.FileUpdateMonitor;

import com.airhacks.afterburner.injection.Injector;
import com.tobiasdiez.easybind.EasyBind;
import com.tobiasdiez.easybind.EasyBinding;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Answers;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JabRefFrameViewModelTest extends JavaFxTest {

    private JabRefFrameViewModel viewModel;
    private LibraryTabContainer tabContainer;
    private DialogService dialogService;
    private StateManager stateManager;
    private GuiPreferences preferences;
    private TaskExecutor taskExecutor;

    @BeforeEach
    void setUp() {
        preferences = mock(GuiPreferences.class, Answers.RETURNS_DEEP_STUBS);
        AiService aiService = mock(AiService.class);
        stateManager = mock(StateManager.class);
        dialogService = mock(DialogService.class);
        tabContainer = mock(LibraryTabContainer.class);
        @SuppressWarnings("unchecked")
        Supplier<OpenDatabaseAction> openDatabaseAction = mock(Supplier.class);
        BibEntryTypesManager entryTypesManager = mock(BibEntryTypesManager.class);
        FileUpdateMonitor fileUpdateMonitor = mock(FileUpdateMonitor.class);
        GuiUndoManager undoManager = mock(GuiUndoManager.class);
        ClipBoardManager clipBoardManager = mock(ClipBoardManager.class);
        taskExecutor = mock(TaskExecutor.class);

        Injector.setModelOrService(TaskExecutor.class, taskExecutor);
        Injector.setModelOrService(DialogService.class, dialogService);
        Injector.setModelOrService(StateManager.class, stateManager);
        Injector.setModelOrService(GuiPreferences.class, preferences);
        Injector.setModelOrService(AiService.class, aiService);
        Injector.setModelOrService(ClipBoardManager.class, clipBoardManager);
        Injector.setModelOrService(NativeDesktop.class, mock(NativeDesktop.class));
        Injector.setModelOrService(FileUpdateMonitor.class, fileUpdateMonitor);
        Injector.setModelOrService(BibEntryTypesManager.class, entryTypesManager);

        when(stateManager.getOpenDatabases()).thenReturn(FXCollections.observableArrayList());
        when(stateManager.getUndoManager(any())).thenReturn(undoManager);
        when(stateManager.getActiveDatabase()).thenReturn(Optional.empty());

        viewModel = new JabRefFrameViewModel(
                preferences,
                aiService,
                stateManager,
                dialogService,
                tabContainer,
                openDatabaseAction,
                entryTypesManager,
                fileUpdateMonitor,
                clipBoardManager,
                taskExecutor,
                mock(NativeDesktop.class)
        );
    }

    @Test
    void addParserResultCreatesNewTabIfNoneOpen() {
        // Given
        BibDatabaseContext context = new BibDatabaseContext();
        ParserResult parserResult = new ParserResult(context.getDatabase());

        LibraryTab libraryTab = mock(LibraryTab.class);
        when(libraryTab.getBibDatabaseContext()).thenReturn(context);

        when(tabContainer.getCurrentLibraryTab())
                .thenReturn(null)        // First call in addParserResult
                .thenReturn(libraryTab); // Second call after tabContainer.addTab

        when(stateManager.getOpenDatabases()).thenReturn(FXCollections.observableArrayList(context));
        when(stateManager.getActiveDatabase()).thenReturn(Optional.of(context));

        // When
        interact(() -> viewModel.addParserResult(parserResult));

        // Then
        verify(tabContainer).addTab(any(BibDatabaseContext.class), eq(true));
        verify(dialogService).showCustomDialogAndWait(any());
    }

    @Test
    void addParserResultUsesExistingTabIfOpen() {
        // Given
        BibDatabaseContext context = new BibDatabaseContext();
        ParserResult parserResult = new ParserResult(context.getDatabase());

        LibraryTab libraryTab = mock(LibraryTab.class);
        when(libraryTab.getBibDatabaseContext()).thenReturn(context);
        when(tabContainer.getCurrentLibraryTab()).thenReturn(libraryTab);

        when(stateManager.getOpenDatabases()).thenReturn(FXCollections.observableArrayList(context));
        when(stateManager.getActiveDatabase()).thenReturn(Optional.of(context));

        // When
        interact(() -> viewModel.addParserResult(parserResult));

        // Then
        verify(dialogService).showCustomDialogAndWait(any());
    }

    @Test
    void unconnectedSharedDatabaseStaysRemembered() {
        when(stateManager.getAnyTasksThatWillNotBeRecoveredRunning()).thenReturn(EasyBind.map(new SimpleBooleanProperty(false), Boolean::booleanValue));
        when(tabContainer.getLibraryTabs()).thenReturn(FXCollections.observableArrayList());
        when(tabContainer.getCurrentLibraryTab()).thenReturn(null);
        when(tabContainer.closeTabs(any(), eq(false))).thenReturn(true);
        when(tabContainer.getUnconnectedSharedDatabaseIds()).thenReturn(List.of("shared-1"));
        when(preferences.getWorkspacePreferences().shouldOpenLastEdited()).thenReturn(true);

        interact(() -> assertTrue(viewModel.close()));

        verify(preferences.getLastFilesOpenedPreferences()).setLastSharedDatabasesOpened(List.of("shared-1"));
    }

    @Test
    void sharedDatabaseStillLoadingAtQuitStaysRemembered() {
        BibDatabaseContext loadingContext = new BibDatabaseContext();
        loadingContext.getDatabase().setSharedDatabaseID("shared-1");
        LibraryTab loadingTab = mock(LibraryTab.class);
        when(loadingTab.isLoading()).thenReturn(true);
        when(loadingTab.getBibDatabaseContext()).thenReturn(loadingContext);
        when(stateManager.getAnyTasksThatWillNotBeRecoveredRunning()).thenReturn(EasyBind.map(new SimpleBooleanProperty(false), Boolean::booleanValue));
        when(tabContainer.getLibraryTabs()).thenReturn(FXCollections.observableArrayList(loadingTab));
        when(tabContainer.getCurrentLibraryTab()).thenReturn(null);
        when(tabContainer.closeTabs(any(), eq(false))).thenReturn(true);
        when(preferences.getWorkspacePreferences().shouldOpenLastEdited()).thenReturn(true);

        interact(() -> assertTrue(viewModel.close()));

        verify(preferences.getLastFilesOpenedPreferences()).setLastSharedDatabasesOpened(List.of("shared-1"));
    }

    @Test
    void quittingSucceedsWhenAStepAfterClosingTheLibrariesFails() {
        @SuppressWarnings("unchecked")
        EasyBinding<Boolean> noTasksRunning = mock(EasyBinding.class);
        when(noTasksRunning.getValue()).thenReturn(false);
        when(stateManager.getAnyTasksThatWillNotBeRecoveredRunning()).thenReturn(noTasksRunning);
        when(tabContainer.getLibraryTabs()).thenReturn(FXCollections.observableArrayList());
        when(tabContainer.closeTabs(any(), eq(false))).thenReturn(true);
        when(preferences.getWorkspacePreferences()).thenThrow(new NoClassDefFoundError("org/jabref/logic/preferences/WorkspacePreferences"));

        assertTrue(viewModel.close());
    }

    @Test
    void sharedDatabaseIsNotRememberedWhenStoringItsConnectionFails() {
        BibDatabaseContext sharedContext = mock(BibDatabaseContext.class, Answers.RETURNS_DEEP_STUBS);
        when(sharedContext.getLocation()).thenReturn(DatabaseLocation.SHARED);
        when(sharedContext.getDatabasePath()).thenReturn(Optional.empty());
        when(sharedContext.getDatabase().getSharedDatabaseID()).thenReturn(Optional.of("shared-1"));
        LibraryTab sharedTab = mock(LibraryTab.class);
        when(sharedTab.getBibDatabaseContext()).thenReturn(sharedContext);
        when(stateManager.getAnyTasksThatWillNotBeRecoveredRunning()).thenReturn(EasyBind.map(new SimpleBooleanProperty(false), Boolean::booleanValue));
        when(tabContainer.getLibraryTabs()).thenReturn(FXCollections.observableArrayList(sharedTab));
        when(tabContainer.getCurrentLibraryTab()).thenReturn(null);
        when(tabContainer.closeTabs(any(), eq(false))).thenReturn(true);
        when(tabContainer.getUnconnectedSharedDatabaseIds()).thenReturn(List.of("shared-2"));
        when(preferences.getWorkspacePreferences().shouldOpenLastEdited()).thenReturn(true);
        when(preferences.getSharedDatabasePreferences()).thenThrow(new IllegalStateException("preferences not writable"));

        interact(() -> assertTrue(viewModel.close()));

        verify(preferences.getLastFilesOpenedPreferences()).setLastSharedDatabasesOpened(List.of("shared-2"));
    }
}
