package org.jabref.gui.preferences;

import java.util.Locale;

import javafx.beans.binding.Bindings;
import javafx.fxml.FXML;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.TreeView;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.VBox;

import org.jabref.gui.DialogService;
import org.jabref.gui.StateManager;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.keyboard.KeyBindingRepository;
import org.jabref.gui.search.SearchTextField;
import org.jabref.gui.util.BaseDialog;
import org.jabref.gui.util.ControlHelper;
import org.jabref.gui.util.ScrollUtils;
import org.jabref.http.server.manager.HttpServerManager;
import org.jabref.languageserver.controller.LanguageServerController;
import org.jabref.logic.UiMessageHandler;
import org.jabref.logic.ai.AiService;
import org.jabref.logic.citedrive.OAuthSessionRegistry;
import org.jabref.logic.journals.JournalAbbreviationRepository;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.protectedterms.ProtectedTermsLoader;
import org.jabref.logic.remote.server.RemoteListenerServerManager;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.model.entry.BibEntryTypesManager;

import com.airhacks.afterburner.views.ViewLoader;
import com.tobiasdiez.easybind.EasyBind;
import jakarta.inject.Inject;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/// Preferences dialog. Contains a TabbedPane, and tabs will be defined in separate classes. Tabs MUST implement the
/// PreferencesTab interface, since this dialog will call the storeSettings() method of all tabs when the user presses
/// ok.
@NullMarked
public class PreferencesDialogView extends BaseDialog<PreferencesDialogViewModel> {

    public static final String DIALOG_TITLE = Localization.lang("JabRef preferences");

    @FXML private VBox sidePane;
    @FXML private TreeView<PreferencesNavigationItem> preferencesTabList;
    @FXML private Label groupTitle;
    @FXML private Label groupSeparator;
    @FXML private Label tabTitle;
    @FXML private ScrollPane preferencesContainer;
    @FXML private ButtonType saveButton;
    @FXML private ButtonType cancelButton;
    @FXML private ToggleButton memoryStickMode;

    @Inject private DialogService dialogService;
    @Inject private GuiPreferences preferences;
    @Inject private TaskExecutor taskExecutor;
    @Inject private KeyBindingRepository keyBindingRepository;
    @Inject private NativeDesktop nativeDesktop;
    @Inject private AiService aiService;
    @Inject private BibEntryTypesManager entryTypesManager;
    @Inject private JournalAbbreviationRepository abbreviationRepository;
    @Inject private ProtectedTermsLoader protectedTermsLoader;
    @Inject private StateManager stateManager;
    @Inject private HttpServerManager httpServerManager;
    @Inject private LanguageServerController languageServerController;
    @Inject private UiMessageHandler uiMessageHandler;
    @Inject private OAuthSessionRegistry oAuthSessionRegistry;
    @Inject private RemoteListenerServerManager remoteListenerServerManager;

    private TextField searchBox;
    private PreferencesDialogViewModel viewModel;
    private final @Nullable Class<? extends PreferencesTab> preferencesTabToSelectClass;

    public PreferencesDialogView(@Nullable Class<? extends PreferencesTab> preferencesTabToSelectClass) {
        this.setTitle(DIALOG_TITLE);
        this.preferencesTabToSelectClass = preferencesTabToSelectClass;

        ViewLoader.view(this)
                  .load()
                  .setAsDialogPane(this);

        ControlHelper.setAction(saveButton, getDialogPane(), _ -> savePreferencesAndCloseDialog());
        getDialogPane().disableProperty().bind(viewModel.savingProperty());
        Button save = (Button) getDialogPane().lookupButton(saveButton);
        save.disableProperty().bind(viewModel.checkingKeyringProperty());
        save.textProperty().bind(Bindings.when(viewModel.savingProperty())
                                         .then(Localization.lang("Saving preferences..."))
                                         .otherwise(save.getText()));
        setOnCloseRequest(event -> {
            if (viewModel.savingProperty().get()) {
                event.consume();
            }
        });

        // Stop the default button from firing when the user hits enter within the search box
        searchBox.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER) {
                event.consume();
            }
        });
    }

    public PreferencesDialogViewModel getViewModel() {
        return viewModel;
    }

    @FXML
    private void initialize() {
        PreferencesTabFactory tabFactory = new PreferencesTabFactory(
                preferences,
                dialogService,
                taskExecutor,
                nativeDesktop,
                aiService,
                entryTypesManager,
                abbreviationRepository,
                protectedTermsLoader,
                stateManager,
                httpServerManager,
                languageServerController,
                uiMessageHandler,
                oAuthSessionRegistry,
                remoteListenerServerManager);
        viewModel = new PreferencesDialogViewModel(preferences, dialogService, taskExecutor, entryTypesManager, tabFactory);

        // The search field of JabRef's other searches: clearable, cleared by the "clear search" key binding.
        searchBox = SearchTextField.create(keyBindingRepository);
        searchBox.setId("searchBox");
        sidePane.getChildren().addFirst(searchBox);
        VBox.setMargin(searchBox, new Insets(3.0));

        groupSeparator.setText("›");
        groupSeparator.visibleProperty().bind(groupTitle.textProperty().isNotEmpty());
        groupSeparator.managedProperty().bind(groupSeparator.visibleProperty());

        PreferencesSearchHandler searchHandler = new PreferencesSearchHandler(viewModel.getPreferenceTabs());
        PreferencesNavigation navigation = new PreferencesNavigation(preferencesTabList, viewModel.getGroupedTabs());
        EasyBind.subscribe(navigation.shownTabProperty(), tabItem -> {
            showTab(tabItem);
            if (tabItem != null) {
                scrollToFirstMatch(searchHandler, tabItem);
            }
        });
        navigation.showTabs(viewModel.getPreferenceTabs(), false);
        navigation.select(preferencesTabToSelectClass);
        searchBox.textProperty().addListener((_, _, newText) -> {
            searchHandler.filterTabs(newText.toLowerCase(Locale.ROOT));
            navigation.showTabs(searchHandler.filteredPreferenceTabsProperty(), !newText.isBlank());
            navigation.selectFirstTab();
            // The shown tab may stay the same while the query changes; its first match may not.
            PreferencesNavigationItem.Tab shown = navigation.shownTabProperty().get();
            if (shown != null) {
                scrollToFirstMatch(searchHandler, shown);
            }
        });

        memoryStickMode.selectedProperty().bindBidirectional(viewModel.getMemoryStickProperty());

        viewModel.setValues();
    }

    private void showTab(PreferencesNavigationItem.@Nullable Tab tabItem) {
        if (tabItem == null) {
            groupTitle.setText("");
            tabTitle.setText("");
            preferencesContainer.setContent(null);
            return;
        }
        groupTitle.setText(tabItem.group().getDisplayName());
        tabTitle.setText(tabItem.tab().getTitle());
        Node content = tabItem.tab().getContent();
        preferencesContainer.setContent(content);
        content.getStyleClass().addAll("padding-4", "preferences-tab-content");
    }

    /// Scrolls the shown tab to the first element matching the search query, or to its top if none does.
    private void scrollToFirstMatch(PreferencesSearchHandler searchHandler, PreferencesNavigationItem.Tab tabItem) {
        preferencesContainer.setVvalue(0);
        searchHandler.firstMatch(tabItem.tab()).ifPresent(this::scrollToSearchMatch);
    }

    /// Brings the first element matching the search query into view.
    ///
    /// The content was attached to the scroll pane just above. A tab shown for the first time has a
    /// content height of 0 until it is laid out, and [ScrollUtils] then reads that as "fits into the
    /// viewport" and does not scroll - hence the explicit layout pass.
    /// [javafx.application.Platform#runLater] is no substitute: measured on this dialog, the queued
    /// task still runs before the pulse's layout and sees the same height of 0.
    // [impl->req~ux.preferences.search-scroll~1]
    private void scrollToSearchMatch(Node match) {
        if (preferencesContainer.getScene() == null) {
            return;
        }
        preferencesContainer.applyCss();
        preferencesContainer.layout();
        ScrollUtils.scrollIntoScrollPane(preferencesContainer, match.localToScene(match.getBoundsInLocal()));
    }

    @FXML
    private void closeDialog() {
        close();
    }

    @FXML
    private void savePreferencesAndCloseDialog() {
        viewModel.storeAllSettings(this::closeDialog);
    }

    @FXML
    void exportPreferences() {
        viewModel.exportPreferences(this.getDialogPane().getScene().getWindow());
    }

    @FXML
    void importPreferences() {
        if (viewModel.importPreferences(this.getDialogPane().getScene().getWindow())) {
            // Hint the user that preferences are already loaded into the UI
            // ToDo: Import into the ui directly and save changes on click on Save button
            this.getDialogPane().lookupButton(cancelButton).setDisable(true);
        }
    }

    @FXML
    void showAllPreferences() {
        viewModel.showPreferences();
    }

    @FXML
    void resetPreferences() {
        if (viewModel.resetPreferences()) {
            // Hint the user that preferences are already loaded into the UI
            // ToDo: Reset the ui and save changes on click on Save button
            this.getDialogPane().lookupButton(cancelButton).setDisable(true);
        }
    }
}
