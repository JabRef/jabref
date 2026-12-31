package org.jabref.gui.frame;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.collections.FXCollections;
import javafx.event.Event;
import javafx.scene.Scene;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;

import org.jabref.gui.DialogService;
import org.jabref.gui.LibraryTab;
import org.jabref.gui.LibraryTabContainer;
import org.jabref.gui.StateManager;
import org.jabref.gui.ai.chat.AiChatView;
import org.jabref.gui.clipboard.ClipBoardManager;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.keyboard.KeyBinding;
import org.jabref.gui.keyboard.KeyBindingRepository;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.shared.SharedDatabaseErrorTab;
import org.jabref.gui.shared.SharedDatabaseUIManager;
import org.jabref.gui.testutils.JavaFxExtension;
import org.jabref.logic.FilePreferences;
import org.jabref.logic.ai.AiService;
import org.jabref.logic.ai.embedding.AsyncEmbeddingModel;
import org.jabref.logic.ai.embedding.EmbeddingModelCache;
import org.jabref.logic.ai.embedding.EmbeddingModelMetadataService;
import org.jabref.logic.ai.ingestion.IngestionTaskAggregator;
import org.jabref.logic.ai.ingestion.repositories.IngestedDocumentsRepository;
import org.jabref.logic.ai.preferences.AiPreferences;
import org.jabref.logic.shared.DBMSConnectionProperties;
import org.jabref.logic.shared.DBMSConnectionPropertiesBuilder;
import org.jabref.logic.shared.DBMSType;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.model.ai.AiAgent;
import org.jabref.model.ai.LlmProvider;
import org.jabref.model.ai.identifiers.FullBibEntry;
import org.jabref.model.ai.llm.LlmProviderType;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.LinkedFile;

import com.airhacks.afterburner.injection.Injector;
import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(JavaFxExtension.class)
@NullMarked
@ResourceLock("Localization.lang")
class JabRefFrameTest {

    @Test
    void closesSelectedWelcomeTabAndRunsItsCleanup() {
        Tab welcomeTab = new Tab("Welcome");
        AtomicBoolean cleanedUp = new AtomicBoolean();
        welcomeTab.setOnClosed(_ -> cleanedUp.set(true));
        TabPane tabbedPane = new TabPane(welcomeTab);
        tabbedPane.getSelectionModel().select(welcomeTab);

        JabRefFrame.closeSelectedNonLibraryTab(tabbedPane);

        assertEquals(List.of(), tabbedPane.getTabs());
        assertTrue(cleanedUp.get());
    }

    @Test
    void selectingNextTabReportsChangedSelection() {
        Tab welcomeTab = new Tab("Welcome");
        Tab remainingLibrary = new Tab("Remaining library");
        TabPane tabbedPane = new TabPane(welcomeTab, remainingLibrary);
        tabbedPane.getSelectionModel().select(welcomeTab);

        assertTrue(JabRefFrame.selectNextTab(tabbedPane));
        assertEquals(remainingLibrary, tabbedPane.getSelectionModel().getSelectedItem());
    }

    @Test
    void selectingNextTabReportsUnchangedSelectionOnLastTab() {
        Tab welcomeTab = new Tab("Welcome");
        TabPane tabbedPane = new TabPane(welcomeTab);
        tabbedPane.getSelectionModel().select(welcomeTab);

        assertFalse(JabRefFrame.selectNextTab(tabbedPane));
        assertEquals(welcomeTab, tabbedPane.getSelectionModel().getSelectedItem());
    }

    @Test
    void keepsTabVetoingItsClose() {
        Tab vetoingTab = new Tab("Vetoing");
        vetoingTab.setOnCloseRequest(Event::consume);
        TabPane tabbedPane = new TabPane(vetoingTab);
        tabbedPane.getSelectionModel().select(vetoingTab);

        JabRefFrame.closeSelectedNonLibraryTab(tabbedPane);

        assertEquals(List.of(vetoingTab), tabbedPane.getTabs());
    }

    // [utest->req~jabgui.autosaveandbackup.autosave-shutdown~1]
    @Test
    void librariesAlreadyConfirmedStayOpenIfAnotherOneIsNotClosed() {
        LibraryTab confirmed = mock(LibraryTab.class);
        when(confirmed.requestClose()).thenReturn(true);
        LibraryTab returnedTo = mock(LibraryTab.class);
        when(returnedTo.requestClose()).thenReturn(false);

        assertFalse(JabRefFrame.requestCloseOfAll(List.of(confirmed, returnedTo)));

        verify(confirmed).cancelClose();
    }

    @Test
    void keepsNonClosableTab() {
        Tab fixedTab = new Tab("Fixed");
        fixedTab.setClosable(false);
        TabPane tabbedPane = new TabPane(fixedTab);
        tabbedPane.getSelectionModel().select(fixedTab);

        JabRefFrame.closeSelectedNonLibraryTab(tabbedPane);

        assertEquals(List.of(fixedTab), tabbedPane.getTabs());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void closingErrorTabShowsWelcomeOnlyWhenLastTab(boolean lastTab) {
        JavaFxExtension.invokeAndWait(() -> {
            TabPane tabbedPane = new TabPane();
            if (!lastTab) {
                tabbedPane.getTabs().add(new Tab("Other library"));
            }
            DBMSConnectionProperties properties = mock(DBMSConnectionProperties.class);
            when(properties.getDatabase()).thenReturn("Literature");
            SharedDatabaseErrorTab errorTab = new SharedDatabaseErrorTab(null, properties);
            AtomicBoolean welcomeShown = new AtomicBoolean();
            JabRefFrame.addSharedDatabaseErrorTab(tabbedPane, errorTab, () -> welcomeShown.set(true));
            tabbedPane.getSelectionModel().select(errorTab);

            JabRefFrame.closeSelectedNonLibraryTab(tabbedPane);

            assertEquals(lastTab, welcomeShown.get());
        });
    }

    @Test
    void reservedRetryIsFoundWhileStillLoading() {
        LibraryTabContainer container = mock(LibraryTabContainer.class);
        LibraryTab retryTab = mock(LibraryTab.class);
        when(retryTab.getLoading()).thenReturn(new SimpleBooleanProperty(true));
        when(container.getLibraryTabs()).thenReturn(FXCollections.observableArrayList(retryTab));
        DBMSConnectionProperties properties = new DBMSConnectionPropertiesBuilder()
                .setType(DBMSType.POSTGRESQL)
                .setHost("localhost")
                .setPort(5432)
                .setDatabase("literature")
                .setUser("user")
                .createDBMSConnectionProperties();

        assertEquals(Optional.empty(), SharedDatabaseUIManager.reserveTab(container, properties, retryTab));
        assertEquals(Optional.of(retryTab), SharedDatabaseUIManager.findOpenTab(container, properties));
        assertEquals(Optional.of(retryTab), SharedDatabaseUIManager.reserveTab(container, properties, mock(LibraryTab.class)));
    }

    // [utest->req~ai.chat.find.unavailable~1]
    @Test
    void librarySearchRunsBeforeControlHandlers() {
        Region target = new Region();
        StackPane root = new StackPane(target);
        List<String> handledBy = new ArrayList<>();
        target.addEventHandler(KeyEvent.KEY_PRESSED, _ -> handledBy.add("local"));
        root.addEventFilter(KeyEvent.KEY_PRESSED,
                event -> JabRefFrame.handleSearchKeyBinding(event, searchKeyBindings(), () -> handledBy.add("library")));

        Event.fireEvent(target, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.F10, false, false, false, false));

        assertEquals(List.of("library"), handledBy);
    }

    // [utest->req~ai.chat.find.open~1]
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void searchIsRoutedAccordingToChatAvailability(boolean available) {
        JavaFxExtension.invokeAndWait(() -> {
            KeyBindingRepository keyBindings = searchKeyBindings();
            AiChatView chat = chatView(keyBindings);
            if (!available) {
                chat.entriesProperty().clear();
            }
            StackPane root = new StackPane(chat);
            Stage stage = new Stage();
            stage.setScene(new Scene(root, 700, 500));
            stage.show();
            List<String> handledBy = new ArrayList<>();
            root.addEventFilter(KeyEvent.KEY_PRESSED,
                    event -> JabRefFrame.handleSearchKeyBinding(event, keyBindings, () -> handledBy.add("library")));

            Event.fireEvent(chat.lookup("#userMessageTextArea"), new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.F10, false, false, false, false));

            assertEquals(available, chat.lookup("#findBar").isVisible());
            assertEquals(available ? List.of() : List.of("library"), handledBy);
        });
    }

    @Test
    void unrelatedShortcutDoesNotFocusLibrarySearch() {
        StackPane root = new StackPane();
        List<String> handledBy = new ArrayList<>();
        root.addEventFilter(KeyEvent.KEY_PRESSED,
                event -> JabRefFrame.handleSearchKeyBinding(event, searchKeyBindings(), () -> handledBy.add("library")));

        Event.fireEvent(root, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.F11, false, false, false, false));

        assertEquals(List.of(), handledBy);
    }

    private static KeyBindingRepository searchKeyBindings() {
        KeyBindingRepository keyBindings = mock(KeyBindingRepository.class);
        when(keyBindings.matches(any(KeyEvent.class), eq(KeyBinding.SEARCH)))
                .thenAnswer(invocation -> ((KeyEvent) invocation.getArgument(0)).getCode() == KeyCode.F10);
        return keyBindings;
    }

    private static AiChatView chatView(KeyBindingRepository keyBindings) {
        AiPreferences aiPreferences = spy(AiPreferences.getDefault());
        doReturn(new SimpleBooleanProperty(true)).when(aiPreferences).aiEnabledProperty();
        aiPreferences.setProviders(List.of(new LlmProvider("prov-1", "OpenAI", LlmProviderType.DEBUG, "")));
        GuiPreferences preferences = mock(GuiPreferences.class);
        when(preferences.getAiPreferences()).thenReturn(aiPreferences);
        when(preferences.getFilePreferences()).thenReturn(mock(FilePreferences.class));
        when(preferences.getKeyBindingRepository()).thenReturn(keyBindings);
        EmbeddingModelCache embeddingModelCache = mock(EmbeddingModelCache.class);
        when(embeddingModelCache.getOrCreate(aiPreferences.getEmbeddingModel())).thenReturn(mock(AsyncEmbeddingModel.class));
        AiAgent agent = new AiAgent("agent-1", "Test Agent", "prov-1", "gpt-4o", "prompt", 0.7, 4096, 5, 0.5);
        AiService aiService = mock(AiService.class);
        when(aiService.getEmbeddingModelCache()).thenReturn(embeddingModelCache);
        when(aiService.getEmbeddingModelMetadataService()).thenReturn(mock(EmbeddingModelMetadataService.class));
        when(aiService.getIngestionTaskAggregator()).thenReturn(mock(IngestionTaskAggregator.class));
        when(aiService.getIngestedDocumentsRepository()).thenReturn(mock(IngestedDocumentsRepository.class));
        when(aiService.getDefaultAgent()).thenReturn(Optional.of(agent));
        when(aiService.defaultAgentProperty()).thenReturn(new SimpleObjectProperty<>(agent));
        when(aiService.getAgents()).thenReturn(FXCollections.observableArrayList(agent));
        Injector.setModelOrService(GuiPreferences.class, preferences);
        Injector.setModelOrService(NativeDesktop.class, mock(NativeDesktop.class));
        Injector.setModelOrService(AiService.class, aiService);
        Injector.setModelOrService(DialogService.class, mock(DialogService.class));
        Injector.setModelOrService(TaskExecutor.class, mock(TaskExecutor.class));
        Injector.setModelOrService(StateManager.class, mock(StateManager.class));
        Injector.setModelOrService(ClipBoardManager.class, mock(ClipBoardManager.class));

        AiChatView chat = new AiChatView();
        BibEntry entry = new BibEntry();
        entry.addFile(new LinkedFile("Paper", "paper.pdf", "pdf"));
        chat.entriesProperty().set(FXCollections.observableArrayList(new FullBibEntry(new BibDatabaseContext(), entry)));
        return chat;
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void configuredSearchReachesLibraryFromTextInput(boolean multiline) {
        JavaFxExtension.invokeAndWait(() -> {
            TextInputControl target = multiline ? new TextArea("draft") : new TextField("draft");
            StackPane root = new StackPane(target);
            Stage stage = new Stage();
            stage.setScene(new Scene(root, 400, 200));
            stage.show();
            root.applyCss();
            root.layout();
            target.requestFocus();

            KeyBindingRepository keyBindings = mock(KeyBindingRepository.class);
            when(keyBindings.matches(any(KeyEvent.class), eq(KeyBinding.SEARCH)))
                    .thenAnswer(invocation -> ((KeyEvent) invocation.getArgument(0)).getCode() == KeyCode.SLASH);
            List<String> handledBy = new ArrayList<>();
            root.addEventFilter(KeyEvent.KEY_PRESSED,
                    event -> JabRefFrame.handleSearchKeyBinding(event, keyBindings, () -> handledBy.add("library")));

            Event.fireEvent(target, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.SLASH, false, false, false, false));

            assertEquals(List.of("library"), handledBy);
            assertEquals("draft", target.getText());
        });
    }
}
