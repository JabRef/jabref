package org.jabref.gui.preferences;

import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;

import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.value.ObservableValue;
import javafx.css.PseudoClass;
import javafx.fxml.FXML;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.VBox;

import org.jabref.gui.DialogService;
import org.jabref.gui.StateManager;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.icon.JabRefIcon;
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
    private static final PseudoClass GROUP = PseudoClass.getPseudoClass("group");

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
    /// The groups the user closed. A search opens all groups for its results; once it is cleared,
    /// these are closed again.
    private final Set<PreferencesGroup> collapsedGroups = EnumSet.noneOf(PreferencesGroup.class);
    /// The tab whose content is shown. It stays shown while the selection is on a closed group heading.
    private PreferencesNavigationItem.@Nullable Tab shownTab;
    /// The hidden root of the side pane; replaced whenever a search lists other tabs.
    private TreeItem<PreferencesNavigationItem> root = new TreeItem<>();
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
        viewModel = new PreferencesDialogViewModel(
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

        // The search field of JabRef's other searches: clearable, cleared by the "clear search" key binding.
        searchBox = SearchTextField.create(keyBindingRepository);
        searchBox.setId("searchBox");
        sidePane.getChildren().addFirst(searchBox);
        VBox.setMargin(searchBox, new Insets(3.0));

        groupSeparator.setText("›");
        groupSeparator.visibleProperty().bind(groupTitle.textProperty().isNotEmpty());
        groupSeparator.managedProperty().bind(groupSeparator.visibleProperty());
        preferencesTabList.setCellFactory(_ -> new NavigationCell());

        PreferencesSearchHandler searchHandler = new PreferencesSearchHandler(viewModel.getPreferenceTabs());
        showTabs(viewModel.getPreferenceTabs(), false);
        searchBox.textProperty().addListener((_, _, newText) -> {
            preferencesTabList.getSelectionModel().clearSelection();
            searchHandler.filterTabs(newText.toLowerCase(Locale.ROOT));
            showTabs(searchHandler.filteredPreferenceTabsProperty(), !newText.isBlank());
            selectFirstTab();
        });

        EasyBind.subscribe(preferencesTabList.getSelectionModel().selectedItemProperty(), selected -> {
            if (selected == null) {
                // The search found nothing.
                showTab(null);
            } else if (selected.getValue() instanceof PreferencesNavigationItem.Tab tabItem) {
                showTab(tabItem);
                searchHandler.firstMatch(tabItem.tab()).ifPresent(this::scrollToSearchMatch);
            }
            // A group heading is no page of its own: the tab shown before stays shown. Selection is on a
            // heading only while it is closed (see skipGroupHeading).
        });
        preferencesTabList.getSelectionModel().selectedItemProperty().addListener(this::skipGroupHeading);
        preferencesTabList.addEventFilter(KeyEvent.KEY_PRESSED, this::closeGroupOfSelectedTab);

        Optional.ofNullable(preferencesTabToSelectClass)
                .flatMap(this::findTab)
                .ifPresentOrElse(this::selectTab, this::selectFirstTab);

        memoryStickMode.selectedProperty().bindBidirectional(viewModel.getMemoryStickProperty());

        viewModel.setValues();
    }

    /// Lists `tabs` in the side pane, each under the heading of its group. A group is open unless the
    /// user closed it; `openAllGroups` opens every group, so that no search result is hidden.
    // [impl->req~ux.preferences.grouped-navigation~1]
    private void showTabs(List<PreferencesTab> tabs, boolean openAllGroups) {
        root = new TreeItem<>();
        // The root row is hidden, but its children are listed only while it is open.
        root.setExpanded(true);
        viewModel.getGroupedTabs().forEach((group, groupTabs) -> {
            List<TreeItem<PreferencesNavigationItem>> rows = groupTabs.stream()
                                                                      .filter(tabs::contains)
                                                                      .map(tab -> new TreeItem<PreferencesNavigationItem>(new PreferencesNavigationItem.Tab(tab, group)))
                                                                      .toList();
            if (rows.isEmpty()) {
                return;
            }
            TreeItem<PreferencesNavigationItem> heading = new TreeItem<>(new PreferencesNavigationItem.Group(group));
            heading.getChildren().setAll(rows);
            heading.setExpanded(openAllGroups || !collapsedGroups.contains(group));
            heading.expandedProperty().addListener((_, _, expanded) -> groupToggled(heading, group, expanded));
            root.getChildren().add(heading);
        });
        preferencesTabList.setRoot(root);
    }

    /// Remembers a group the user opened or closed, unless a search opened all groups. Opening the
    /// heading the selection is on moves the selection back to a tab: the shown one if it is in this
    /// group, else the group's first. However a group is opened (click, right arrow, a tab selected in
    /// it), this is where it is handled.
    private void groupToggled(TreeItem<PreferencesNavigationItem> heading, PreferencesGroup group, boolean expanded) {
        if (searchBox.getText().isBlank()) {
            if (expanded) {
                collapsedGroups.remove(group);
            } else {
                collapsedGroups.add(group);
            }
        }
        if (expanded && isSelected(heading) && !heading.getChildren().isEmpty()) {
            TreeItem<PreferencesNavigationItem> tab = heading.getChildren().stream()
                                                             .filter(child -> child.getValue().equals(shownTab))
                                                             .findFirst()
                                                             .orElse(heading.getChildren().getFirst());
            selectLater(tab, () -> isSelected(heading));
        }
    }

    /// Closes a group, by a click on its heading or the left arrow on one of its tabs. If the selection
    /// is in the group, it moves to the heading, which stays selected while closed; the shown tab stays
    /// shown.
    private void closeGroup(TreeItem<PreferencesNavigationItem> heading) {
        TreeItem<PreferencesNavigationItem> selected = preferencesTabList.getSelectionModel().getSelectedItem();
        boolean holdsSelection = selected != null && selected.getParent() == heading;
        heading.setExpanded(false);
        if (holdsSelection) {
            preferencesTabList.getSelectionModel().select(heading);
        }
    }

    /// Left arrow on a tab closes its group, as it does on the group heading itself. Without this, the
    /// tree would move the selection to the open heading, which then passes it on to the row above.
    private void closeGroupOfSelectedTab(KeyEvent event) {
        TreeItem<PreferencesNavigationItem> selected = preferencesTabList.getSelectionModel().getSelectedItem();
        if (event.getCode() == KeyCode.LEFT && selected != null && selected.getValue() instanceof PreferencesNavigationItem.Tab) {
            closeGroup(selected.getParent());
            event.consume();
        }
    }

    private boolean isSelected(TreeItem<PreferencesNavigationItem> item) {
        return preferencesTabList.getSelectionModel().getSelectedItem() == item;
    }

    /// Selects `item` once the current event is handled: changing the selection from within its own
    /// change notification confuses the selection model. The selection is dropped if a search rebuilt
    /// the side pane in between and selected its own result, or if `stillWanted` no longer holds.
    private void selectLater(TreeItem<PreferencesNavigationItem> item, BooleanSupplier stillWanted) {
        TreeItem<PreferencesNavigationItem> queuedRoot = root;
        Platform.runLater(() -> {
            if (root == queuedRoot && stillWanted.getAsBoolean()) {
                preferencesTabList.getSelectionModel().select(item);
            }
        });
    }

    private void showTab(PreferencesNavigationItem.@Nullable Tab tabItem) {
        shownTab = tabItem;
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
        preferencesContainer.setVvalue(0);
    }

    /// Selects the first tab not hidden in a closed group. If every group is closed, the first heading
    /// is selected instead, so that the groups the user closed stay closed; the tab shown before stays
    /// shown.
    private void selectFirstTab() {
        root.getChildren().stream()
            .filter(TreeItem::isExpanded)
            .flatMap(heading -> heading.getChildren().stream())
            .findFirst()
            .or(() -> root.getChildren().stream().findFirst())
            .ifPresent(preferencesTabList.getSelectionModel()::select);
    }

    /// Selects a tab, opening its group if it is closed: the tree cannot select a hidden row.
    private void selectTab(TreeItem<PreferencesNavigationItem> tab) {
        tab.getParent().setExpanded(true);
        preferencesTabList.getSelectionModel().select(tab);
    }

    private Optional<TreeItem<PreferencesNavigationItem>> findTab(Class<? extends PreferencesTab> tabClass) {
        return root.getChildren().stream()
                   .flatMap(heading -> heading.getChildren().stream())
                   .filter(item -> item.getValue() instanceof PreferencesNavigationItem.Tab tab && tab.tab().getClass().equals(tabClass))
                   .findFirst();
    }

    /// An open group heading cannot be selected: moving onto it with the arrow keys goes on to the next
    /// row in the same direction, so that up and down walk through the tabs alone. A closed heading
    /// stays selected, so that the right arrow can open it. A click on a heading opens or closes it (see
    /// [NavigationCell]).
    private void skipGroupHeading(ObservableValue<? extends TreeItem<PreferencesNavigationItem>> observable,
                                  @Nullable TreeItem<PreferencesNavigationItem> oldItem,
                                  @Nullable TreeItem<PreferencesNavigationItem> newItem) {
        if (newItem == null || !(newItem.getValue() instanceof PreferencesNavigationItem.Group) || !newItem.isExpanded()) {
            return;
        }
        int row = preferencesTabList.getRow(newItem);
        boolean movingUp = oldItem != null && preferencesTabList.getRow(oldItem) > row;
        TreeItem<PreferencesNavigationItem> next = preferencesTabList.getTreeItem(movingUp && row > 0 ? row - 1 : row + 1);
        Optional.ofNullable(next != null ? next : oldItem)
                .ifPresent(item -> selectLater(item, () -> true));
    }

    /// A row of the side pane: a group heading with its icon, or a tab.
    private final class NavigationCell extends TreeCell<PreferencesNavigationItem> {

        NavigationCell() {
            addEventFilter(MouseEvent.MOUSE_PRESSED, event -> {
                TreeItem<PreferencesNavigationItem> heading = getTreeItem();
                if (getItem() instanceof PreferencesNavigationItem.Group && heading != null) {
                    // The whole heading opens and closes the group, not only its arrow; it is not selected.
                    // Focus moves to the side pane as on any other click into it, so that the arrow keys
                    // go on from here.
                    preferencesTabList.requestFocus();
                    if (heading.isExpanded()) {
                        closeGroup(heading);
                    } else {
                        heading.setExpanded(true);
                    }
                    event.consume();
                }
            });
        }

        @Override
        protected void updateItem(@Nullable PreferencesNavigationItem item, boolean empty) {
            super.updateItem(item, empty);
            pseudoClassStateChanged(GROUP, !empty && item instanceof PreferencesNavigationItem.Group);
            if (empty || item == null) {
                setText(null);
                setGraphic(null);
                return;
            }
            setText(item.displayName());
            setGraphic(item.icon().map(JabRefIcon::getGraphicNode).orElse(null));
        }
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
