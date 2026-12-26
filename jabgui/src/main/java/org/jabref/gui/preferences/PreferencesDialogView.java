package org.jabref.gui.preferences;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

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
import org.jspecify.annotations.Nullable;

/// Preferences dialog. Contains a TabbedPane, and tabs will be defined in separate classes. Tabs MUST implement the
/// PreferencesTab interface, since this dialog will call the storeSettings() method of all tabs when the user presses
/// ok.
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
    private final Class<? extends PreferencesTab> preferencesTabToSelectClass;

    public PreferencesDialogView(Class<? extends PreferencesTab> preferencesTabToSelectClass) {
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
            PreferencesNavigationItem item = selected == null ? null : selected.getValue();
            if (item instanceof PreferencesNavigationItem.Group) {
                // A group heading is no page of its own: the tab shown before stays shown. Selection is on a
                // heading only while it is closed (see skipGroupHeading).
                return;
            }
            if (!(item instanceof PreferencesNavigationItem.Tab tabItem)) {
                showTab(null);
                return;
            }
            showTab(tabItem);
            searchHandler.firstMatch(tabItem.tab()).ifPresent(this::scrollToSearchMatch);
        });
        preferencesTabList.getSelectionModel().selectedItemProperty().addListener(this::skipGroupHeading);
        preferencesTabList.addEventFilter(KeyEvent.KEY_PRESSED, this::collapseGroupOfSelectedTab);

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
        TreeItem<PreferencesNavigationItem> root = new TreeItem<>();
        // The root row is hidden, but its children are listed only while it is open.
        root.setExpanded(true);
        Map<PreferencesGroup, TreeItem<PreferencesNavigationItem>> headings = new HashMap<>();
        for (PreferencesTab tab : tabs) {
            PreferencesGroup group = viewModel.getGroup(tab).orElse(null);
            TreeItem<PreferencesNavigationItem> tabItem = new TreeItem<>(new PreferencesNavigationItem.Tab(tab, group));
            if (group == null) {
                root.getChildren().add(tabItem);
                continue;
            }
            headings.computeIfAbsent(group, heading -> {
                        TreeItem<PreferencesNavigationItem> headingItem = new TreeItem<>(new PreferencesNavigationItem.Group(heading));
                        headingItem.setExpanded(openAllGroups || !collapsedGroups.contains(heading));
                        headingItem.expandedProperty().addListener((_, _, expanded) -> groupToggled(headingItem, expanded));
                        root.getChildren().add(headingItem);
                        return headingItem;
                    })
                    .getChildren().add(tabItem);
        }
        preferencesTabList.setRoot(root);
    }

    /// Remembers a group the user opened or closed, unless a search opened all groups. Opening the
    /// heading the selection is on moves the selection back to a tab: the shown one if it is in this
    /// group, else the group's first.
    private void groupToggled(TreeItem<PreferencesNavigationItem> heading, boolean expanded) {
        if (!(heading.getValue() instanceof PreferencesNavigationItem.Group groupItem)) {
            return;
        }
        PreferencesGroup group = groupItem.group();
        if (searchBox.getText().isBlank()) {
            if (expanded) {
                collapsedGroups.remove(group);
            } else {
                collapsedGroups.add(group);
            }
        }
        if (expanded && preferencesTabList.getSelectionModel().getSelectedItem() == heading && !heading.getChildren().isEmpty()) {
            TreeItem<PreferencesNavigationItem> tab = heading.getChildren().stream()
                                                             .filter(child -> shownTab != null && child.getValue().equals(shownTab))
                                                             .findFirst()
                                                             .orElse(heading.getChildren().getFirst());
            TreeItem<PreferencesNavigationItem> root = preferencesTabList.getRoot();
            Platform.runLater(() -> {
                // A search in between rebuilt the side pane and selected its own result.
                if (preferencesTabList.getRoot() == root && preferencesTabList.getSelectionModel().getSelectedItem() == heading) {
                    preferencesTabList.getSelectionModel().select(tab);
                }
            });
        }
    }

    /// Left arrow on a tab closes its group, like on the group heading itself. Without this, the tree
    /// would move the selection to the open heading, which then passes it on to the row above.
    private void collapseGroupOfSelectedTab(KeyEvent event) {
        TreeItem<PreferencesNavigationItem> selected = preferencesTabList.getSelectionModel().getSelectedItem();
        if (event.getCode() != KeyCode.LEFT || selected == null || !(selected.getValue() instanceof PreferencesNavigationItem.Tab)) {
            return;
        }
        TreeItem<PreferencesNavigationItem> parent = selected.getParent();
        if (parent == null || parent == preferencesTabList.getRoot()) {
            return;
        }
        parent.setExpanded(false);
        preferencesTabList.getSelectionModel().select(parent);
        event.consume();
    }

    private void showTab(PreferencesNavigationItem.@Nullable Tab tabItem) {
        shownTab = tabItem;
        if (tabItem == null) {
            groupTitle.setText("");
            tabTitle.setText("");
            preferencesContainer.setContent(null);
            setGroupTitleShown(false);
            return;
        }
        Optional<String> groupName = tabItem.groupName();
        groupTitle.setText(groupName.orElse(""));
        setGroupTitleShown(groupName.isPresent());
        tabTitle.setText(tabItem.tab().getTitle());
        Node content = tabItem.tab().getContent();
        preferencesContainer.setContent(content);
        content.getStyleClass().addAll("padding-4", "preferences-tab-content");
        preferencesContainer.setVvalue(0);
    }

    private void setGroupTitleShown(boolean shown) {
        for (Label label : List.of(groupTitle, groupSeparator)) {
            label.setVisible(shown);
            label.setManaged(shown);
        }
    }

    /// Selects the first tab not hidden in a closed group. If every group is closed, the first heading
    /// is selected instead, so that the groups the user closed stay closed; the tab shown before stays
    /// shown.
    private void selectFirstTab() {
        tabItems().stream()
                  .filter(item -> item.getParent() == preferencesTabList.getRoot() || item.getParent().isExpanded())
                  .findFirst()
                  .ifPresentOrElse(this::selectTab, () -> {
                      if (preferencesTabList.getRoot() != null && !preferencesTabList.getRoot().getChildren().isEmpty()) {
                          preferencesTabList.getSelectionModel().select(preferencesTabList.getRoot().getChildren().getFirst());
                      }
                  });
    }

    /// Selects a tab, opening its group if it is closed: the tree cannot select a hidden row.
    private void selectTab(TreeItem<PreferencesNavigationItem> tab) {
        if (tab.getParent() != null) {
            tab.getParent().setExpanded(true);
        }
        preferencesTabList.getSelectionModel().select(tab);
    }

    private Optional<TreeItem<PreferencesNavigationItem>> findTab(Class<? extends PreferencesTab> tabClass) {
        return tabItems().stream()
                         .filter(item -> item.getValue() instanceof PreferencesNavigationItem.Tab tab && tab.tab().getClass().equals(tabClass))
                         .findFirst();
    }

    /// The tab rows of the side pane, top to bottom.
    private List<TreeItem<PreferencesNavigationItem>> tabItems() {
        List<TreeItem<PreferencesNavigationItem>> items = new ArrayList<>();
        if (preferencesTabList.getRoot() == null) {
            return items;
        }
        for (TreeItem<PreferencesNavigationItem> child : preferencesTabList.getRoot().getChildren()) {
            if (child.getValue() instanceof PreferencesNavigationItem.Tab) {
                items.add(child);
            } else {
                items.addAll(child.getChildren());
            }
        }
        return items;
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
        int target = movingUp && row > 0 ? row - 1 : row + 1;
        TreeItem<PreferencesNavigationItem> fallback = oldItem;
        TreeItem<PreferencesNavigationItem> root = preferencesTabList.getRoot();
        // Changing the selection from within its own change notification confuses the selection model.
        Platform.runLater(() -> {
            if (preferencesTabList.getRoot() != root) {
                // A search in between rebuilt the side pane and selected its own result.
                return;
            }
            if (target < preferencesTabList.getExpandedItemCount()) {
                preferencesTabList.getSelectionModel().select(target);
            } else if (fallback != null) {
                preferencesTabList.getSelectionModel().select(fallback);
            }
        });
    }

    /// A row of the side pane: a group heading with its icon, or a tab.
    private final class NavigationCell extends TreeCell<PreferencesNavigationItem> {

        NavigationCell() {
            addEventFilter(MouseEvent.MOUSE_PRESSED, event -> {
                if (getItem() instanceof PreferencesNavigationItem.Group && getTreeItem() != null) {
                    // The whole heading opens and closes the group, not only its arrow; it is not selected.
                    // Focus moves to the side pane as on any other click into it, so that the arrow keys
                    // go on from here.
                    preferencesTabList.requestFocus();
                    getTreeItem().setExpanded(!getTreeItem().isExpanded());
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
