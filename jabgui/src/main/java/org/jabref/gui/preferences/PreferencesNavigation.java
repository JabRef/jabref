package org.jabref.gui.preferences;

import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.SequencedMap;
import java.util.Set;
import java.util.function.BooleanSupplier;

import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.value.ObservableValue;
import javafx.css.PseudoClass;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;

import org.jabref.gui.icon.JabRefIcon;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/// The side pane of the preferences dialog: the tabs listed under the headings of their groups.
///
/// A heading is no page of its own. A click on it opens or closes its group, the arrow keys pass over
/// an open heading, and the left arrow on a tab closes the tab's group. The groups the user closed are
/// remembered while a search opens all groups. Which tab is to be shown is offered as
/// [#shownTabProperty()]; showing it is up to the dialog.
@NullMarked
final class PreferencesNavigation {

    private static final PseudoClass GROUP = PseudoClass.getPseudoClass("group");

    private final TreeView<PreferencesNavigationItem> tree;
    private final SequencedMap<PreferencesGroup, List<PreferencesTab>> groupedTabs;
    /// The groups the user closed. A search opens all groups for its results; once it is cleared,
    /// these are closed again.
    private final Set<PreferencesGroup> collapsedGroups = EnumSet.noneOf(PreferencesGroup.class);
    /// The tab whose content is to be shown, `null` while no tab is listed. It stays while the selection
    /// is on a closed group heading.
    private final ReadOnlyObjectWrapper<PreferencesNavigationItem.@Nullable Tab> shownTab = new ReadOnlyObjectWrapper<>();
    /// The hidden root of the tree; replaced whenever other tabs are listed.
    private TreeItem<PreferencesNavigationItem> root = new TreeItem<>();
    /// Whether all groups are open for a search, so that opening or closing one is not remembered.
    private boolean allGroupsOpen;
    /// Whether the tree is being refilled: the selection it loses meanwhile does not hide the shown tab.
    private boolean refilling;

    PreferencesNavigation(TreeView<PreferencesNavigationItem> tree, SequencedMap<PreferencesGroup, List<PreferencesTab>> groupedTabs) {
        this.tree = tree;
        this.groupedTabs = groupedTabs;

        tree.setCellFactory(_ -> new NavigationCell());
        tree.getSelectionModel().selectedItemProperty().addListener((_, _, selected) -> {
            if (selected == null) {
                if (!refilling) {
                    shownTab.set(null);
                }
            } else if (selected.getValue() instanceof PreferencesNavigationItem.Tab tab) {
                shownTab.set(tab);
            }
            // A selected heading is no page: the tab shown before stays shown.
        });
        tree.getSelectionModel().selectedItemProperty().addListener(this::skipGroupHeading);
        tree.addEventFilter(KeyEvent.KEY_PRESSED, this::closeGroupOfSelectedTab);
    }

    ReadOnlyObjectProperty<PreferencesNavigationItem.@Nullable Tab> shownTabProperty() {
        return shownTab.getReadOnlyProperty();
    }

    /// Lists `tabs`, each under the heading of its group; nothing is selected afterwards. A group is
    /// open unless the user closed it; `openAllGroups` opens every group, so that no search result is
    /// hidden.
    // [impl->req~ux.preferences.grouped-navigation~1]
    void showTabs(List<PreferencesTab> tabs, boolean openAllGroups) {
        refilling = true;
        tree.getSelectionModel().clearSelection();
        allGroupsOpen = openAllGroups;
        root = new TreeItem<>();
        // The root row is hidden, but its children are listed only while it is open.
        root.setExpanded(true);
        groupedTabs.forEach((group, groupTabs) -> {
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
        tree.setRoot(root);
        refilling = false;
        // The shown tab stays shown unless it is no longer listed, e.g. when every group is closed and
        // only a heading gets selected.
        PreferencesNavigationItem.Tab shown = shownTab.get();
        if (shown != null && !tabs.contains(shown.tab())) {
            shownTab.set(null);
        }
    }

    /// Selects the tab of class `tabClass`, opening its group; if no such tab is listed, the first tab.
    void select(@Nullable Class<? extends PreferencesTab> tabClass) {
        Optional.ofNullable(tabClass)
                .flatMap(this::findTab)
                .ifPresentOrElse(this::selectTab, this::selectFirstTab);
    }

    /// Selects the first tab not hidden in a closed group. If every group is closed, the first heading
    /// is selected instead, so that the groups the user closed stay closed; the tab shown before stays
    /// shown.
    void selectFirstTab() {
        root.getChildren().stream()
            .filter(TreeItem::isExpanded)
            .flatMap(heading -> heading.getChildren().stream())
            .findFirst()
            .or(() -> root.getChildren().stream().findFirst())
            .ifPresent(tree.getSelectionModel()::select);
    }

    /// Selects a tab, opening its group if it is closed: the tree cannot select a hidden row.
    private void selectTab(TreeItem<PreferencesNavigationItem> tab) {
        tab.getParent().setExpanded(true);
        tree.getSelectionModel().select(tab);
    }

    private Optional<TreeItem<PreferencesNavigationItem>> findTab(Class<? extends PreferencesTab> tabClass) {
        return root.getChildren().stream()
                   .flatMap(heading -> heading.getChildren().stream())
                   .filter(item -> item.getValue() instanceof PreferencesNavigationItem.Tab tab && tab.tab().getClass().equals(tabClass))
                   .findFirst();
    }

    /// Remembers a group the user opened or closed, unless a search opened all groups. Opening the
    /// heading the selection is on moves the selection back to a tab: the shown one if it is in this
    /// group, else the group's first. However a group is opened (click, right arrow, a tab selected in
    /// it), this is where it is handled.
    private void groupToggled(TreeItem<PreferencesNavigationItem> heading, PreferencesGroup group, boolean expanded) {
        if (!allGroupsOpen) {
            if (expanded) {
                collapsedGroups.remove(group);
            } else {
                collapsedGroups.add(group);
            }
        }
        if (expanded && isSelected(heading) && !heading.getChildren().isEmpty()) {
            TreeItem<PreferencesNavigationItem> tab = heading.getChildren().stream()
                                                             .filter(child -> child.getValue().equals(shownTab.get()))
                                                             .findFirst()
                                                             .orElse(heading.getChildren().getFirst());
            selectLater(tab, () -> isSelected(heading));
        }
    }

    /// Closes a group, by a click on its heading or the left arrow on one of its tabs. If the selection
    /// is in the group, it moves to the heading, which stays selected while closed; the shown tab stays
    /// shown.
    private void closeGroup(TreeItem<PreferencesNavigationItem> heading) {
        TreeItem<PreferencesNavigationItem> selected = tree.getSelectionModel().getSelectedItem();
        boolean holdsSelection = selected != null && selected.getParent() == heading;
        heading.setExpanded(false);
        if (holdsSelection) {
            tree.getSelectionModel().select(heading);
        }
    }

    /// Left arrow on a tab closes its group, as it does on the group heading itself. Without this, the
    /// tree would move the selection to the open heading, which then passes it on to the row above.
    private void closeGroupOfSelectedTab(KeyEvent event) {
        TreeItem<PreferencesNavigationItem> selected = tree.getSelectionModel().getSelectedItem();
        if (event.getCode() == KeyCode.LEFT && selected != null && selected.getValue() instanceof PreferencesNavigationItem.Tab) {
            closeGroup(selected.getParent());
            event.consume();
        }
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
        int row = tree.getRow(newItem);
        boolean movingUp = oldItem != null && tree.getRow(oldItem) > row;
        TreeItem<PreferencesNavigationItem> next = tree.getTreeItem(movingUp && row > 0 ? row - 1 : row + 1);
        Optional.ofNullable(next != null ? next : oldItem)
                .ifPresent(item -> selectLater(item, () -> true));
    }

    private boolean isSelected(TreeItem<PreferencesNavigationItem> item) {
        return tree.getSelectionModel().getSelectedItem() == item;
    }

    /// Selects `item` once the current event is handled: changing the selection from within its own
    /// change notification confuses the selection model. The selection is dropped if other tabs were
    /// listed in between (a search selected its own result), or if `stillWanted` no longer holds.
    private void selectLater(TreeItem<PreferencesNavigationItem> item, BooleanSupplier stillWanted) {
        TreeItem<PreferencesNavigationItem> queuedRoot = root;
        Platform.runLater(() -> {
            if (root == queuedRoot && stillWanted.getAsBoolean()) {
                tree.getSelectionModel().select(item);
            }
        });
    }

    /// A row of the side pane: a group heading with its icon, or a tab.
    private final class NavigationCell extends TreeCell<PreferencesNavigationItem> {

        NavigationCell() {
            addEventFilter(MouseEvent.MOUSE_PRESSED, event -> {
                TreeItem<PreferencesNavigationItem> heading = getTreeItem();
                if (event.getButton() == MouseButton.PRIMARY && getItem() instanceof PreferencesNavigationItem.Group && heading != null) {
                    // The whole heading opens and closes the group, not only its arrow; it is not selected.
                    // Focus moves to the side pane as on any other click into it, so that the arrow keys
                    // go on from here.
                    tree.requestFocus();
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
}
