package org.jabref.gui.frame;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;

import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.beans.binding.Bindings;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.value.ObservableValue;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.event.Event;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import org.jabref.gui.DialogService;
import org.jabref.gui.LibraryTab;
import org.jabref.gui.LibraryTabContainer;
import org.jabref.gui.StateManager;
import org.jabref.gui.actions.ActionFactory;
import org.jabref.gui.actions.ActionHelper;
import org.jabref.gui.actions.SimpleCommand;
import org.jabref.gui.actions.StandardActions;
import org.jabref.gui.clipboard.ClipBoardManager;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.entryeditor.EntryEditor;
import org.jabref.gui.importer.NewEntryAction;
import org.jabref.gui.importer.actions.OpenDatabaseAction;
import org.jabref.gui.keyboard.KeyBinding;
import org.jabref.gui.keyboard.KeyBindingDispatcher;
import org.jabref.gui.keyboard.KeyBindingRepository;
import org.jabref.gui.keyboard.SearchShortcutTarget;
import org.jabref.gui.libraryproperties.LibraryPropertiesAction;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.push.GuiPushToApplicationCommand;
import org.jabref.gui.search.GlobalSearchBar;
import org.jabref.gui.search.SearchType;
import org.jabref.gui.shared.SharedDatabaseErrorTab;
import org.jabref.gui.shared.SharedDatabaseUIManager;
import org.jabref.gui.sidepane.SidePane;
import org.jabref.gui.sidepane.SidePaneType;
import org.jabref.gui.undo.RedoAction;
import org.jabref.gui.undo.UndoAction;
import org.jabref.gui.util.BindingsHelper;
import org.jabref.gui.welcome.WelcomeTab;
import org.jabref.logic.UiCommand;
import org.jabref.logic.UiMessageHandler;
import org.jabref.logic.ai.AiService;
import org.jabref.logic.citedrive.OAuthSessionRegistry;
import org.jabref.logic.git.util.GitHandlerRegistry;
import org.jabref.logic.journals.JournalAbbreviationRepository;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.shared.DBMSConnectionProperties;
import org.jabref.logic.shared.DatabaseConnectionProperties;
import org.jabref.logic.shared.DatabaseSynchronizer;
import org.jabref.logic.shared.SharedDatabaseSessionService;
import org.jabref.logic.util.BuildInfo;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntryTypesManager;
import org.jabref.model.entry.types.EntryType;
import org.jabref.model.entry.types.StandardEntryType;
import org.jabref.model.util.FileUpdateMonitor;

import com.airhacks.afterburner.injection.Injector;
import com.tobiasdiez.easybind.EasyBind;
import com.tobiasdiez.easybind.EasyObservableList;
import com.tobiasdiez.easybind.Subscription;
import jfx.incubator.scene.control.richtext.CodeArea;
import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.jabref.gui.actions.ActionHelper.needsSavedLocalDatabase;

/// Represents the inner frame of the JabRef window
public class JabRefFrame extends BorderPane implements LibraryTabContainer, UiMessageHandler {
    /// Defines the different modes that the tab can operate in
    private enum PanelMode { MAIN_TABLE, MAIN_TABLE_AND_ENTRY_EDITOR }

    public static final String FRAME_TITLE = "JabRef";

    private static final Logger LOGGER = LoggerFactory.getLogger(JabRefFrame.class);

    private static final Map<KeyBinding, EntryType> NEW_ENTRY_KEY_BINDINGS = Map.of(
            KeyBinding.NEW_ARTICLE, StandardEntryType.Article,
            KeyBinding.NEW_BOOK, StandardEntryType.Book,
            KeyBinding.NEW_INBOOK, StandardEntryType.InBook,
            KeyBinding.NEW_INPROCEEDINGS, StandardEntryType.InProceedings,
            KeyBinding.NEW_MASTERSTHESIS, StandardEntryType.MastersThesis,
            KeyBinding.NEW_PHDTHESIS, StandardEntryType.PhdThesis,
            KeyBinding.NEW_PROCEEDINGS, StandardEntryType.Proceedings,
            KeyBinding.NEW_TECHREPORT, StandardEntryType.TechReport,
            KeyBinding.NEW_UNPUBLISHED, StandardEntryType.Unpublished);

    private final GuiPreferences preferences;
    private final AiService aiService;
    private final GlobalSearchBar globalSearchBar;

    private final FileHistoryMenu fileHistory;

    @SuppressWarnings({"FieldCanBeLocal"}) private EasyObservableList<BibDatabaseContext> openDatabaseList;

    private final Stage mainStage;
    private final StateManager stateManager;
    private final DialogService dialogService;
    private final FileUpdateMonitor fileUpdateMonitor;
    private final BibEntryTypesManager entryTypesManager;
    private final ClipBoardManager clipBoardManager;
    private final TaskExecutor taskExecutor;
    private final GitHandlerRegistry gitHandlerRegistry;
    private final JournalAbbreviationRepository journalAbbreviationRepository;
    private final OAuthSessionRegistry oAuthSessionRegistry;
    private final NativeDesktop nativeDesktop;

    private final JabRefFrameViewModel viewModel;
    private final GuiPushToApplicationCommand pushToApplicationCommand;
    private final SplitPane horizontalSplit = new SplitPane();
    private final SidePane sidePane;
    private final ScrollPane sidePaneScroll = new ScrollPane();
    private final SplitPane verticalSplit = new SplitPane();
    private final TabPane tabbedPane = new TabPane();
    private final EntryEditor entryEditor;
    private final ObjectProperty<PanelMode> panelMode = new SimpleObjectProperty<>(PanelMode.MAIN_TABLE);

    // We need to keep a reference to the subscription, otherwise the binding gets garbage collected
    private Subscription horizontalDividerSubscription;
    private Subscription verticalDividerSubscription;

    public JabRefFrame(Stage mainStage,
                       DialogService dialogService,
                       FileUpdateMonitor fileUpdateMonitor,
                       GuiPreferences preferences,
                       AiService aiService,
                       StateManager stateManager,
                       BibEntryTypesManager entryTypesManager,
                       ClipBoardManager clipBoardManager,
                       TaskExecutor taskExecutor,
                       GitHandlerRegistry gitHandlerRegistry,
                       JournalAbbreviationRepository journalAbbreviationRepository,
                       OAuthSessionRegistry oAuthSessionRegistry,
                       NativeDesktop nativeDesktop) {
        this.mainStage = mainStage;
        this.dialogService = dialogService;
        this.fileUpdateMonitor = fileUpdateMonitor;
        this.preferences = preferences;
        this.aiService = aiService;
        this.stateManager = stateManager;
        this.entryTypesManager = entryTypesManager;
        this.clipBoardManager = clipBoardManager;
        this.taskExecutor = taskExecutor;
        this.gitHandlerRegistry = gitHandlerRegistry;
        this.journalAbbreviationRepository = journalAbbreviationRepository;
        this.oAuthSessionRegistry = oAuthSessionRegistry;
        this.nativeDesktop = nativeDesktop;

        setId("frame");

        // Create components
        this.viewModel = new JabRefFrameViewModel(
                preferences,
                aiService,
                stateManager,
                dialogService,
                this,
                this::getOpenDatabaseAction,
                entryTypesManager,
                fileUpdateMonitor,
                clipBoardManager,
                taskExecutor,
                nativeDesktop);
        Injector.setModelOrService(UiMessageHandler.class, this);

        FrameDndHandler frameDndHandler = new FrameDndHandler(
                tabbedPane,
                mainStage::getScene,
                this::getOpenDatabaseAction,
                stateManager);

        this.globalSearchBar = new GlobalSearchBar(
                this,
                stateManager,
                this.preferences,
                dialogService,
                SearchType.NORMAL_SEARCH);

        this.entryEditor = new EntryEditor(this::getCurrentLibraryTab,
                // Actions are recreated here since this avoids passing more parameters and the amount of additional memory consumption is neglegtable.
                new UndoAction(dialogService, stateManager),
                new RedoAction(dialogService, stateManager));
        Injector.setModelOrService(EntryEditor.class, entryEditor);

        this.sidePane = new SidePane(
                this,
                this.preferences,
                journalAbbreviationRepository,
                taskExecutor,
                dialogService,
                aiService,
                stateManager,
                fileUpdateMonitor,
                entryTypesManager,
                clipBoardManager,
                gitHandlerRegistry,
                nativeDesktop);

        this.pushToApplicationCommand = new GuiPushToApplicationCommand(
                stateManager,
                dialogService,
                this.preferences,
                taskExecutor);

        this.fileHistory = new FileHistoryMenu(
                this.preferences.getLastFilesOpenedPreferences().getFileHistory(),
                dialogService,
                getOpenDatabaseAction());

        fileHistory.disableProperty().bind(Bindings.isEmpty(fileHistory.getItems()));

        this.setOnKeyTyped(key -> {
            if (this.fileHistory.isShowing()) {
                if (this.fileHistory.openFileByKey(key)) {
                    this.fileHistory.getParentMenu().hide();
                }
            }
        });

        initLayout();
        initKeyBindings();
        frameDndHandler.initDragAndDrop();
        initBindings();
    }

    private void initLayout() {
        MainToolBar mainToolBar = new MainToolBar(
                this,
                pushToApplicationCommand,
                globalSearchBar,
                dialogService,
                stateManager,
                preferences,
                aiService,
                fileUpdateMonitor,
                taskExecutor,
                entryTypesManager,
                clipBoardManager,
                journalAbbreviationRepository,
                gitHandlerRegistry,
                nativeDesktop);

        MainMenu mainMenu = new MainMenu(
                this,
                fileHistory,
                sidePane,
                pushToApplicationCommand,
                preferences,
                stateManager,
                fileUpdateMonitor,
                taskExecutor,
                dialogService,
                journalAbbreviationRepository,
                entryTypesManager,
                clipBoardManager,
                this::getOpenDatabaseAction,
                aiService,
                entryEditor,
                gitHandlerRegistry,
                journalAbbreviationRepository,
                oAuthSessionRegistry,
                nativeDesktop
        );

        VBox head = new VBox(0, mainMenu, mainToolBar);
        setTop(head);

        verticalSplit.getItems().addAll(tabbedPane);
        verticalSplit.setOrientation(Orientation.VERTICAL);
        updateEditorPane();

        horizontalSplit.getItems().addAll(verticalSplit);
        horizontalSplit.setOrientation(Orientation.HORIZONTAL);

        sidePaneScroll.setContent(sidePane);
        sidePaneScroll.setFitToWidth(true);
        sidePaneScroll.setFitToHeight(true);
        sidePaneScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        sidePaneScroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        sidePaneScroll.getStyleClass().add("side-pane-scroll");

        SplitPane.setResizableWithParent(sidePaneScroll, false);
        sidePane.widthProperty().addListener(_ -> updateSidePane());
        sidePane.getChildren().addListener((InvalidationListener) _ -> updateSidePane());
        updateSidePane();
        setCenter(horizontalSplit);
    }

    private void updateSidePane() {
        if (sidePane.getChildren().isEmpty()) {
            unsubscribeHorizontalDivider();
            horizontalSplit.getItems().remove(sidePaneScroll);
        } else {
            if (!horizontalSplit.getItems().contains(sidePaneScroll)) {
                horizontalSplit.setVisible(false);
                horizontalSplit.getItems().addFirst(sidePaneScroll);
                Platform.runLater(() -> {
                    updateHorizontalDividerPosition();
                    horizontalSplit.setVisible(true);
                });
            }
        }
    }

    private void updateEditorPane() {
        if (panelMode.get() == PanelMode.MAIN_TABLE) {
            if (verticalDividerSubscription != null) {
                verticalDividerSubscription.unsubscribe();
            }
            verticalSplit.getItems().remove(entryEditor);
        } else {
            if (!verticalSplit.getItems().contains(entryEditor)) {
                verticalSplit.getItems().addLast(entryEditor);
                updateVerticalDividerPosition();
            }
        }
    }

    public void updateHorizontalDividerPosition() {
        // Rapid toggling queues several runLater calls; a leftover listener would keep writing.
        unsubscribeHorizontalDivider();
        if (!mainStage.isShowing() || sidePane.getChildren().isEmpty()) {
            return;
        }
        horizontalSplit.setDividerPositions(preferences.getGuiPreferences().getHorizontalDividerPosition());
        horizontalDividerSubscription = EasyBind.valueAt(horizontalSplit.getDividers(), 0)
                                                .mapObservable(SplitPane.Divider::positionProperty)
                                                .listenToValues((_, newValue) -> {
                                                    double position = newValue.doubleValue();
                                                    // 0 and 1 occur while the pane is added or removed, not as a user's choice
                                                    if (position > 0 && position < 1) {
                                                        preferences.getGuiPreferences().setHorizontalDividerPosition(position);
                                                    }
                                                });
    }

    private void unsubscribeHorizontalDivider() {
        if (horizontalDividerSubscription != null) {
            horizontalDividerSubscription.unsubscribe();
            horizontalDividerSubscription = null;
        }
    }

    public void updateVerticalDividerPosition() {
        if (mainStage.isShowing() && panelMode.get() == PanelMode.MAIN_TABLE_AND_ENTRY_EDITOR) {
            verticalSplit.setDividerPositions(preferences.getGuiPreferences().getVerticalDividerPosition());
            verticalDividerSubscription = EasyBind.valueAt(verticalSplit.getDividers(), 0)
                                                  .mapObservable(SplitPane.Divider::positionProperty)
                                                  .listenToValues((_, newValue) ->
                                                          preferences.getGuiPreferences()
                                                                     .setVerticalDividerPosition(newValue.doubleValue()));
        }
    }

    /// The frame captures shortcuts before child views; a view that handles Search must receive it itself.
    // [impl->req~ai.chat.find.unavailable~1]
    static boolean handleSearchKeyBinding(KeyEvent event, KeyBindingRepository keyBindings, Runnable focusLibrarySearch) {
        if (!keyBindings.matches(event, KeyBinding.SEARCH)) {
            return false;
        }

        if (event.getTarget() instanceof Node target && hasSearchShortcutTarget(target)) {
            return true;
        }
        focusLibrarySearch.run();
        event.consume();
        return true;
    }

    private static boolean hasSearchShortcutTarget(Node node) {
        if (node instanceof SearchShortcutTarget searchTarget) {
            return searchTarget.canHandleSearch();
        }
        return Optional.ofNullable(node.getParent()).map(JabRefFrame::hasSearchShortcutTarget).orElse(false);
    }

    private void initKeyBindings() {
        KeyBindingDispatcher keyBindingDispatcher = new KeyBindingDispatcher(preferences.getKeyBindingRepository())
                .on(KeyBinding.FOCUS_ENTRY_TABLE, () -> getCurrentLibraryTab().getMainTable().requestFocus())
                .on(KeyBinding.FOCUS_GROUP_LIST, () -> sidePane.getSidePaneComponent(SidePaneType.GROUPS).requestFocus())
                .on(KeyBinding.NEXT_LIBRARY, () -> tabbedPane.getSelectionModel().selectNext())
                .on(KeyBinding.PREVIOUS_LIBRARY, () -> tabbedPane.getSelectionModel().selectPrevious())
                .onWithoutConsuming(KeyBinding.OPEN_GLOBAL_SEARCH_DIALOG, globalSearchBar::openGlobalSearchDialog)
                .onConditionally(KeyBinding.BACK, () -> navigateHistory(LibraryTab::back))
                .onConditionally(KeyBinding.FORWARD, () -> navigateHistory(LibraryTab::forward))
                // Handled here so that it also fires when the keyboard focus is outside the entry editor
                .onConditionally(KeyBinding.JUMP_TO_FIELD, this::jumpToField)
                .on(KeyBinding.CLOSE_DATABASE, () -> {
                    if (getCurrentLibraryTab() == null) {
                        closeSelectedNonLibraryTab(tabbedPane);
                    } else {
                        new CloseDatabaseAction(this, stateManager).execute();
                    }
                });
        NEW_ENTRY_KEY_BINDINGS.forEach((keyBinding, entryType) -> keyBindingDispatcher.onWithoutConsuming(keyBinding,
                () -> new NewEntryAction(entryType, this::getCurrentLibraryTab, dialogService, preferences, stateManager).execute()));

        addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            // Check search before the dispatcher, which only sees the first matching key binding.
            if (handleSearchKeyBinding(event, preferences.getKeyBindingRepository(), globalSearchBar::requestFocus)) {
                return;
            }
            keyBindingDispatcher.handle(event);
        });
    }

    /// History navigation keys are left to text inputs, where they move the caret.
    ///
    /// @return whether the navigation was performed
    private boolean navigateHistory(Consumer<LibraryTab> navigation) {
        Node focusOwner = getScene().getFocusOwner();
        if (focusOwner instanceof TextInputControl || focusOwner instanceof CodeArea) {
            return false;
        }
        Optional.ofNullable(getCurrentLibraryTab()).ifPresent(navigation);
        return true;
    }

    /// @return whether the jump to field dialog was opened
    private boolean jumpToField() {
        if (stateManager.getSelectedEntries().isEmpty()) {
            return false;
        }
        // Jumping to a field is only meaningful with a visible editor, so open it if it is closed
        stateManager.getEditorShowing().set(true);
        entryEditor.openJumpToFieldDialog();
        return true;
    }

    private void initBindings() {
        // Every tab shows its close button, so selecting a tab does not shift its label
        tabbedPane.setTabClosingPolicy(TabPane.TabClosingPolicy.ALL_TABS);
        BindingsHelper.bindContentFiltered(tabbedPane.getTabs(), stateManager.getOpenDatabases(), LibraryTab.class::isInstance);

        // the binding for stateManager.activeDatabaseProperty() is at org.jabref.gui.LibraryTab.onDatabaseLoadingSucceed

        // Subscribe to the search
        EasyBind.subscribe(stateManager.activeSearchQuery(SearchType.NORMAL_SEARCH), query -> {
            if (getCurrentLibraryTab() != null) {
                getCurrentLibraryTab().searchQueryProperty().set(query);
            }
        });

        // Wait for the scene to be created, otherwise focusOwnerProperty is not provided
        Platform.runLater(() -> stateManager.focusOwnerProperty().bind(
                EasyBind.map(mainStage.getScene().focusOwnerProperty(), Optional::ofNullable)));

        EasyBind.subscribe(tabbedPane.getSelectionModel().selectedItemProperty(), selectedTab -> {
            if (selectedTab instanceof LibraryTab libraryTab) {
                stateManager.setActiveDatabase(libraryTab.getBibDatabaseContext());
                stateManager.activeTabProperty().set(Optional.of(libraryTab));
                stateManager.setSelectedEntries(libraryTab.getSelectedEntries());
                // The editor keeps its last entry on an empty selection (req~entry-editor.keep-showing~1), which
                // would leave another library's entry on screen here; the new library has nothing to edit yet.
                if (libraryTab.getSelectedEntries().isEmpty()) {
                    stateManager.getEditorShowing().set(false);
                }

                // Update active search query when switching between databases
                if (preferences.getSearchPreferences().shouldKeepSearchString()) {
                    libraryTab.searchQueryProperty().set(stateManager.activeSearchQuery(SearchType.NORMAL_SEARCH).get());
                } else {
                    stateManager.activeSearchQuery(SearchType.NORMAL_SEARCH).set(libraryTab.searchQueryProperty().get());
                }
                stateManager.searchResultSize(SearchType.NORMAL_SEARCH).bind(libraryTab.resultSizeProperty());
                globalSearchBar.setAutoCompleter(libraryTab.getAutoCompleter());

                // Listen for auto-completer changes after real context is loaded
                libraryTab.setAutoCompleterChangedListener(() -> globalSearchBar.setAutoCompleter(libraryTab.getAutoCompleter()));

                // [impl->req~maintable.focus~1]
                Platform.runLater(() -> libraryTab.getMainTable().requestFocus());

                // Set window title dynamically
                mainStage.titleProperty().bind(Bindings.createStringBinding(
                        () -> libraryTab.textProperty().getValue() + " – " + FRAME_TITLE, // not a minus, but codepoint 2013
                        libraryTab.textProperty()));
            } else {
                // Check if the previously active database was closed
                if (stateManager.getActiveDatabase().isPresent()) {
                    String activeUID = stateManager.getActiveDatabase().get().getUid();
                    boolean wasClosed = tabbedPane.getTabs().stream()
                                                  .filter(tab -> tab instanceof LibraryTab)
                                                  .noneMatch(ltab -> ((LibraryTab) ltab).getBibDatabaseContext()
                                                                                        .getUid()
                                                                                        .equals(activeUID));
                    if (wasClosed && selectNextTab(tabbedPane)) {
                        // The nested selection change already set the state for the newly selected tab; continuing would clear it again
                        return;
                    }
                }

                // All databases are closed or an unknown tab is selected
                stateManager.setActiveDatabase(null);
                stateManager.activeTabProperty().set(Optional.empty());
                stateManager.setSelectedEntries(List.of());
                stateManager.searchResultSize(SearchType.NORMAL_SEARCH).unbind();
                stateManager.searchResultSize(SearchType.NORMAL_SEARCH).set(0);
                mainStage.titleProperty().unbind();
                mainStage.setTitle(FRAME_TITLE);
            }
        });

        BindingsHelper.bindBidirectional((ObservableValue<Boolean>) stateManager.getEditorShowing(), panelMode,
                mode -> stateManager.getEditorShowing().setValue(mode == PanelMode.MAIN_TABLE_AND_ENTRY_EDITOR),
                showing -> panelMode.setValue(showing ? PanelMode.MAIN_TABLE_AND_ENTRY_EDITOR : PanelMode.MAIN_TABLE));

        EasyBind.subscribe(panelMode, mode -> {
            updateEditorPane();
            if (mode == PanelMode.MAIN_TABLE_AND_ENTRY_EDITOR) {
                entryEditor.requestFocus();
            }
        });

        // Hide tab bar
        stateManager.getOpenDatabases().addListener((ListChangeListener<BibDatabaseContext>) _ -> updateTabBarVisible());
        tabbedPane.getTabs().addListener((ListChangeListener<Tab>) _ -> updateTabBarVisible());
        preferences.getWorkspacePreferences().hideTabBarProperty().addListener((_, _, _) -> updateTabBarVisible());

        stateManager.canGoBackProperty().bind(
                stateManager.activeTabProperty().flatMap(
                        optionalTab -> optionalTab
                                .map(LibraryTab::canGoBackProperty)
                                .orElse(new SimpleBooleanProperty(false))
                )
        );

        stateManager.canGoForwardProperty().bind(
                stateManager.activeTabProperty().flatMap(
                        optionalTab -> optionalTab
                                .map(LibraryTab::canGoForwardProperty)
                                .orElse(new SimpleBooleanProperty(false))
                )
        );
    }

    /// Selects the tab after the currently selected one.
    ///
    /// @return `false` if there is no such tab, so the selection did not change
    static boolean selectNextTab(TabPane tabbedPane) {
        Tab previouslySelected = tabbedPane.getSelectionModel().getSelectedItem();
        tabbedPane.getSelectionModel().selectNext();
        return tabbedPane.getSelectionModel().getSelectedItem() != previouslySelected;
    }

    /// Closes the selected tab if it is no [LibraryTab] (the welcome tab): [CloseDatabaseAction] only knows library tabs, so the close shortcut would do nothing there.
    ///
    /// Mirrors what the tab's close button does in `TabPaneBehavior`: the tab close events are notifications, a [TabPane] never removes a tab in response to one, so the removal has to happen here.
    static void closeSelectedNonLibraryTab(TabPane tabbedPane) {
        Tab selectedTab = tabbedPane.getSelectionModel().getSelectedItem();
        if ((selectedTab == null) || (selectedTab instanceof LibraryTab) || !selectedTab.isClosable()) {
            return;
        }
        Event closeRequest = new Event(selectedTab, selectedTab, Tab.TAB_CLOSE_REQUEST_EVENT);
        Event.fireEvent(selectedTab, closeRequest);
        if (closeRequest.isConsumed()) {
            return;
        }
        tabbedPane.getTabs().remove(selectedTab);
        Event.fireEvent(selectedTab, new Event(selectedTab, selectedTab, Tab.CLOSED_EVENT));
    }

    private void updateTabBarVisible() {
        // When WelcomeTab is open, the tabbar should be visible
        if (preferences.getWorkspacePreferences().shouldHideTabBar() && tabbedPane.getTabs().size() <= 1) {
            if (!tabbedPane.getStyleClass().contains("hide-tab-bar")) {
                tabbedPane.getStyleClass().add("hide-tab-bar");
            }
        } else {
            tabbedPane.getStyleClass().remove("hide-tab-bar");
        }
    }

    /* ************************************************************************
     *
     * Public API
     *
     **************************************************************************/

    /// Returns a list of all LibraryTabs in this frame.
    public @NonNull ObservableList<LibraryTab> getLibraryTabs() {
        return EasyBind.map(tabbedPane.getTabs().filtered(LibraryTab.class::isInstance), LibraryTab.class::cast);
    }

    /// Returns the currently viewed LibraryTab.
    public LibraryTab getCurrentLibraryTab() {
        if (tabbedPane.getSelectionModel().getSelectedItem() == null
                || !(tabbedPane.getSelectionModel().getSelectedItem() instanceof LibraryTab)) {
            return null;
        }
        return (LibraryTab) tabbedPane.getSelectionModel().getSelectedItem();
    }

    public void showLibraryTab(@NonNull LibraryTab libraryTab) {
        tabbedPane.getSelectionModel().select(libraryTab);
    }

    public void showWelcomeTab() {
        // The loop iterates through all tabs in tabbedPane to check if a WelcomeTab already exists. If yes, it is selected.
        for (Tab tab : tabbedPane.getTabs()) {
            if (!(tab instanceof LibraryTab)) {
                tabbedPane.getSelectionModel().select(tab);
                return;
            }
        }
        // WelcomeTab not found

        WelcomeTab welcomeTab = new WelcomeTab(
                Injector.instantiateModelOrService(Stage.class),
                this,
                preferences,
                aiService,
                dialogService,
                stateManager,
                fileUpdateMonitor,
                entryTypesManager,
                clipBoardManager,
                taskExecutor,
                gitHandlerRegistry,
                fileHistory,
                Injector.instantiateModelOrService(BuildInfo.class),
                nativeDesktop);
        tabbedPane.getTabs().add(welcomeTab);
        tabbedPane.getSelectionModel().select(welcomeTab);
    }

    /// Opens a new tab with existing data.
    /// Asynchronous loading is done at [LibraryTab#createLibraryTab].
    /// Similar method: [OpenDatabaseAction#openTheFile(Path)]
    public void addTab(@NonNull BibDatabaseContext databaseContext, boolean raisePanel) {
        LibraryTab libraryTab = LibraryTab.createLibraryTab(
                databaseContext,
                this,
                dialogService,
                aiService,
                preferences,
                stateManager,
                fileUpdateMonitor,
                entryTypesManager,
                clipBoardManager,
                taskExecutor,
                gitHandlerRegistry);
        addTab(libraryTab, raisePanel);
    }

    public void addTab(@NonNull LibraryTab libraryTab, boolean raisePanel) {
        tabbedPane.getTabs().add(libraryTab);
        if (raisePanel) {
            tabbedPane.getSelectionModel().select(libraryTab);
            tabbedPane.requestFocus();
            libraryTab.getMainTable().requestFocus();
        }

        libraryTab.setContextMenu(createTabContextMenuFor(libraryTab));
    }

    @Override
    public void removeSharedDatabaseErrorTabFor(BibDatabaseContext databaseContext) {
        // Only a shared database carries a synchronizer, so its absence already rules out a matching placeholder.
        Optional.ofNullable(databaseContext.getDBMSSynchronizer())
                .map(DatabaseSynchronizer::getConnectionProperties)
                .ifPresent(this::removeSharedDatabaseErrorTabsFor);
    }

    /// Matches by database, not by `equals`: a retry entered in expert mode or with other SSL settings still targets
    /// the database the placeholder stands for.
    private void removeSharedDatabaseErrorTabsFor(DatabaseConnectionProperties connectionProperties) {
        tabbedPane.getTabs().removeIf(tab -> (tab instanceof SharedDatabaseErrorTab errorTab)
                && DBMSConnectionProperties.isSameDatabase(errorTab.getConnectionProperties(), connectionProperties));
    }

    private ContextMenu createTabContextMenuFor(LibraryTab tab) {
        ContextMenu contextMenu = new ContextMenu();
        ActionFactory factory = new ActionFactory();

        contextMenu.getItems().addAll(
                factory.createMenuItem(StandardActions.LIBRARY_PROPERTIES,
                        new LibraryPropertiesAction(tab::getBibDatabaseContext, stateManager)),
                factory.createMenuItem(StandardActions.OPEN_DATABASE_FOLDER,
                        new OpenDatabaseFolder(dialogService, stateManager, nativeDesktop, tab::getBibDatabaseContext)),
                factory.createMenuItem(StandardActions.OPEN_CONSOLE,
                        new OpenConsoleAction(() -> {
                            LibraryTab currentTab = getCurrentLibraryTab();
                            return (currentTab == null) ? null : currentTab.getBibDatabaseContext();
                        }, stateManager, preferences, dialogService, nativeDesktop)),
                factory.createMenuItem(StandardActions.SORT_TABS_ALPHABETICALLY, new SimpleCommand() {
                    @Override
                    public void execute() {
                        tabbedPane.getTabs().sort((tab1, tab2) -> {
                            String text1 = tab1.getText() != null ? tab1.getText() : "";
                            String text2 = tab2.getText() != null ? tab2.getText() : "";
                            return text1.compareToIgnoreCase(text2);
                        });
                    }
                }),
                new SeparatorMenuItem(),
                factory.createMenuItem(StandardActions.CLOSE_LIBRARY,
                        new CloseDatabaseAction(this, tab, stateManager)),
                factory.createMenuItem(StandardActions.CLOSE_OTHER_LIBRARIES,
                        new CloseOthersDatabaseAction(tab))
        );

        return contextMenu;
    }

    public boolean close() {
        return viewModel.close();
    }

    public boolean closeTab(LibraryTab tab) {
        return closeTabs(List.of(tab), true);
    }

    /// Asks each library whether it can be closed. If one of them stays open, all of them do.
    static boolean requestCloseOfAll(List<LibraryTab> libraryTabs) {
        for (LibraryTab libraryTab : libraryTabs) {
            if (!libraryTab.requestClose()) {
                libraryTabs.forEach(LibraryTab::cancelClose);
                return false;
            }
        }
        return true;
    }

    public boolean closeTabs(@NonNull List<LibraryTab> tabs, boolean showWelcomeTab) {
        // Only accept library tabs that are shown in the tab container
        List<LibraryTab> toClose = tabs.stream()
                                       .distinct()
                                       .filter(getLibraryTabs()::contains)
                                       .toList();

        if (toClose.isEmpty()) {
            // Nothing to do
            return true;
        }

        // Ask before closing any tab, if any tab has changes
        if (!requestCloseOfAll(toClose)) {
            return false;
        }

        // Close after checking for changes and saving all databases
        for (LibraryTab libraryTab : toClose) {
            tabbedPane.getTabs().remove(libraryTab);
            // Trigger org.jabref.gui.LibraryTab.onClosed
            Event.fireEvent(libraryTab, new Event(this, libraryTab, Tab.CLOSED_EVENT));
        }
        if (tabbedPane.getTabs().isEmpty()) {
            // Force group update in the GroupTreeViewModel by clearing the active database so the group pane doesn't keep displaying groups from a library that's no longer open
            stateManager.setActiveDatabase(null);
            // No library remains open, so show the welcome screen instead of an empty tab pane
            if (showWelcomeTab) {
                showWelcomeTab();
            }
        }
        return true;
    }

    private OpenDatabaseAction getOpenDatabaseAction() {
        return new OpenDatabaseAction(
                this,
                preferences,
                aiService,
                dialogService,
                stateManager,
                fileUpdateMonitor,
                entryTypesManager,
                clipBoardManager,
                taskExecutor,
                gitHandlerRegistry,
                nativeDesktop);
    }

    /// Refreshes the ui after preferences changes
    public void refresh() {
        // Disabled, because Bindings implement automatic update. Left here as commented out code to guide if something does not work after updating the preferences.
        // getLibraryTabs().forEach(LibraryTab::setupMainPanel);
        getLibraryTabs().forEach(tab -> tab.getMainTable().getTableModel().resetFieldFormatter());
    }

    public void openLastEditedDatabases() {
        List<Path> lastFiles = preferences.getLastFilesOpenedPreferences().getLastFilesOpened();
        if (!lastFiles.isEmpty()) {
            getOpenDatabaseAction().openFiles(lastFiles);

            // [impl->req~ux.startup.last-selected-entries~1]
            getLibraryTabs().stream()
                            .filter(tab -> tab.getLoading().get())
                            .forEach(LibraryTab::restoreLastSelectedEntryAfterLoading);

            // [impl->req~ux.startup.last-opened-library~1]
            Optional.ofNullable(preferences.getLastFilesOpenedPreferences().getLastFocusedFile())
                    .map(Path::toAbsolutePath)
                    .flatMap(lastFocusedFile -> getLibraryTabs().stream()
                                                                .filter(tab -> tab.getBibDatabaseContext().getDatabasePath()
                                                                                  .filter(path -> path.toAbsolutePath().equals(lastFocusedFile))
                                                                                  .isPresent())
                                                                .findFirst())
                    .ifPresent(this::showLibraryTab);
        }

        // [impl->req~shared-database.reopen-on-startup~1]
        SharedDatabaseSessionService sessionService = new SharedDatabaseSessionService(preferences.getSharedDatabasePreferences());
        for (SharedDatabaseSessionService.Reconnection reconnection : sessionService.getDatabasesToReconnect(preferences.getLastFilesOpenedPreferences())) {
            reconnectSharedDatabase(sessionService, reconnection);
        }
    }

    /// Opens a loading tab for a remembered shared database and connects in the background.
    private void reconnectSharedDatabase(SharedDatabaseSessionService sessionService, SharedDatabaseSessionService.Reconnection reconnection) {
        Optional<LibraryTab> existingTab = SharedDatabaseUIManager.findOpenTab(this, reconnection.connectionProperties());
        if (existingTab.isPresent()) {
            showLibraryTab(existingTab.orElseThrow());
            return;
        }
        SharedDatabaseUIManager manager = new SharedDatabaseUIManager(this, dialogService, preferences, aiService, stateManager, entryTypesManager, fileUpdateMonitor, clipBoardManager, taskExecutor, gitHandlerRegistry, nativeDesktop);
        // Connecting blocks on the network; on the JavaFX thread an unreachable server would stall the whole startup.
        // The callbacks check the stage so a connection that completes during shutdown is closed with its loading tab.
        BibDatabaseContext placeholderContext = manager.createPlaceholderContext();
        // The id keeps the database remembered if JabRef quits while this tab is still loading
        placeholderContext.getDatabase().setSharedDatabaseID(reconnection.sharedDatabaseId());
        LibraryTab newTab = LibraryTab.createLibraryTab(
                () -> manager.connect(reconnection.connectionProperties()),
                placeholderContext,
                reconnection.connectionProperties().getDatabase(),
                dialogService,
                aiService,
                preferences,
                stateManager,
                this,
                fileUpdateMonitor,
                entryTypesManager,
                clipBoardManager,
                taskExecutor,
                gitHandlerRegistry,
                (tab, bibDatabaseContext) -> handleSharedDatabaseReconnectionSuccess(sessionService, reconnection, tab, bibDatabaseContext),
                exception -> handleSharedDatabaseReconnectionFailure(sessionService, reconnection, exception));
        Optional<LibraryTab> reservedTab = SharedDatabaseUIManager.reserveTab(this, reconnection.connectionProperties(), newTab);
        if (reservedTab.isPresent()) {
            showLibraryTab(reservedTab.orElseThrow());
            return;
        }
        addTab(newTab, true);
        newTab.startDataLoadingTask();
    }

    private void handleSharedDatabaseReconnectionSuccess(SharedDatabaseSessionService sessionService,
                                                         SharedDatabaseSessionService.Reconnection reconnection,
                                                         LibraryTab tab,
                                                         BibDatabaseContext bibDatabaseContext) {
        if (!mainStage.isShowing()) {
            closeTab(tab);
            return;
        }
        sessionService.restoreSharedDatabaseId(bibDatabaseContext, reconnection.sharedDatabaseId());
    }

    /// The failed loading tab has already closed itself; a [SharedDatabaseErrorTab] takes its place instead of a dialog,
    /// so the connection can be retried and stays remembered for the next session.
    private void handleSharedDatabaseReconnectionFailure(SharedDatabaseSessionService sessionService,
                                                         SharedDatabaseSessionService.Reconnection reconnection,
                                                         Exception exception) {
        LOGGER.error("Could not reconnect to shared database {}", reconnection.sharedDatabaseId(), exception);
        if (!mainStage.isShowing()) {
            return;
        }
        // The tab alone is easy to miss among the libraries that did open, so the failure is announced as well.
        dialogService.notify(Localization.lang("Could not reconnect to shared database %0.", reconnection.connectionProperties().getDatabase()));
        SharedDatabaseErrorTab errorTab = new SharedDatabaseErrorTab(reconnection.sharedDatabaseId(), reconnection.connectionProperties());
        errorTab.setRetryAction(tab -> {
            tab.close();
            reconnectSharedDatabase(sessionService, reconnection);
        });
        errorTab.showError(exception);
        addSharedDatabaseErrorTab(errorTab);
    }

    @Override
    public void showSharedDatabaseErrorTab(SharedDatabaseErrorTab errorTab) {
        // Keep the remembered id while retrying with the settings from the latest attempt.
        Optional<SharedDatabaseErrorTab> remembered = tabbedPane.getTabs().stream()
                                                                .filter(SharedDatabaseErrorTab.class::isInstance)
                                                                .map(SharedDatabaseErrorTab.class::cast)
                                                                .filter(existing -> DBMSConnectionProperties.isSameDatabase(existing.getConnectionProperties(), errorTab.getConnectionProperties()))
                                                                .filter(existing -> existing.getSharedDatabaseId().isPresent())
                                                                .findFirst();
        if (remembered.isPresent()) {
            SharedDatabaseErrorTab rememberedTab = remembered.orElseThrow();
            rememberedTab.updateFailure(errorTab);
            tabbedPane.getSelectionModel().select(rememberedTab);
            return;
        }
        removeSharedDatabaseErrorTabsFor(errorTab.getConnectionProperties());
        addSharedDatabaseErrorTab(errorTab);
        tabbedPane.getSelectionModel().select(errorTab);
    }

    private void addSharedDatabaseErrorTab(SharedDatabaseErrorTab errorTab) {
        addSharedDatabaseErrorTab(tabbedPane, errorTab, this::showWelcomeTab);
    }

    static void addSharedDatabaseErrorTab(TabPane tabbedPane, SharedDatabaseErrorTab errorTab, Runnable showWelcomeTab) {
        errorTab.setOnClosed(_ -> {
            if (tabbedPane.getTabs().isEmpty()) {
                showWelcomeTab.run();
            }
        });
        tabbedPane.getTabs().add(errorTab);
    }

    @Override
    public List<String> getUnconnectedSharedDatabaseIds() {
        return tabbedPane.getTabs().stream()
                         .filter(SharedDatabaseErrorTab.class::isInstance)
                         .flatMap(tab -> ((SharedDatabaseErrorTab) tab).getSharedDatabaseId().stream())
                         .toList();
    }

    @Override
    public void handleUiCommands(List<UiCommand> uiCommands) {
        Platform.runLater(() -> {
            if (uiCommands.stream().anyMatch(UiCommand.Focus.class::isInstance)) {
                mainStage.toFront();
            }
            viewModel.handleUiCommands(uiCommands);
        });
    }

    /// The action concerned with closing the window.
    static protected class CloseAction extends SimpleCommand {

        private final JabRefFrame frame;

        public CloseAction(JabRefFrame frame) {
            this.frame = frame;
        }

        @Override
        public void execute() {
            if (frame.viewModel.close()) {
                frame.mainStage.close();
            }
        }
    }

    static protected class CloseDatabaseAction extends SimpleCommand {

        private final LibraryTabContainer tabContainer;
        private final LibraryTab libraryTab;

        public CloseDatabaseAction(LibraryTabContainer tabContainer, LibraryTab libraryTab, StateManager stateManager) {
            this.tabContainer = tabContainer;
            this.libraryTab = libraryTab;
            this.executable.bind(ActionHelper.needsDatabase(stateManager));
        }

        /// Using this constructor will result in executing the command on the currently open library tab
        public CloseDatabaseAction(LibraryTabContainer tabContainer, StateManager stateManager) {
            this(tabContainer, null, stateManager);
        }

        @Override
        public void execute() {
            Platform.runLater(() -> {
                if (libraryTab == null) {
                    if (tabContainer.getCurrentLibraryTab() == null) {
                        LOGGER.error("No library tab to close");
                        return;
                    }
                    tabContainer.closeTab(tabContainer.getCurrentLibraryTab());
                } else {
                    tabContainer.closeTab(libraryTab);
                }
            });
        }
    }

    protected class CloseOthersDatabaseAction extends SimpleCommand {

        private final LibraryTab libraryTab;

        public CloseOthersDatabaseAction(LibraryTab libraryTab) {
            this.libraryTab = libraryTab;
            this.executable.bind(ActionHelper.needsMultipleDatabases(stateManager));
        }

        @Override
        public void execute() {
            LibraryTab toKeepLibraryTab = Optional.of(libraryTab).get();
            List<LibraryTab> libraryTabs = tabbedPane.getTabs().stream()
                                                     .filter(LibraryTab.class::isInstance)
                                                     .map(LibraryTab.class::cast)
                                                     .filter(tab -> tab != toKeepLibraryTab)
                                                     .toList();
            for (LibraryTab tab : libraryTabs) {
                Platform.runLater(() -> closeTab(tab));
            }
        }
    }

    public static class OpenDatabaseFolder extends SimpleCommand {

        private final Supplier<BibDatabaseContext> databaseContext;
        private final DialogService dialogService;
        private final NativeDesktop nativeDesktop;

        public OpenDatabaseFolder(DialogService dialogService, StateManager stateManager, NativeDesktop nativeDesktop, Supplier<BibDatabaseContext> databaseContext) {
            this.dialogService = dialogService;
            this.nativeDesktop = nativeDesktop;
            this.databaseContext = databaseContext;
            this.executable.bind(needsSavedLocalDatabase(stateManager));
        }

        @Override
        public void execute() {
            Optional.of(databaseContext.get()).flatMap(BibDatabaseContext::getDatabasePath).ifPresent(path -> {
                try {
                    nativeDesktop.openFolderAndSelectFile(path, dialogService);
                } catch (IOException e) {
                    LOGGER.info("Could not open folder", e);
                }
            });
        }
    }
}
