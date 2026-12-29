package org.jabref.gui.preferences;

import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.SequencedMap;
import java.util.Set;

import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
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
/// A heading is no page of its own. A click on it, or Enter or space while it is selected, opens or
/// closes its group, and the left arrow on a tab closes the tab's group. The groups the user closed are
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
        tree.addEventFilter(KeyEvent.KEY_PRESSED, this::handleGroupKeys);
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
            heading.expandedProperty().addListener((_, _, expanded) -> groupToggled(group, expanded));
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

    /// Remembers a group the user opened or closed, unless a search opened all groups. However a group
    /// is opened or closed (click, keys, a tab selected in it), this is where it is handled.
    private void groupToggled(PreferencesGroup group, boolean expanded) {
        if (allGroupsOpen) {
            return;
        }
        if (expanded) {
            collapsedGroups.remove(group);
        } else {
            collapsedGroups.add(group);
        }
    }

    /// Opens a closed group and closes an open one.
    private void toggleGroup(TreeItem<PreferencesNavigationItem> heading) {
        if (heading.isExpanded()) {
            closeGroup(heading);
        } else {
            heading.setExpanded(true);
        }
    }

    /// Closes a group, by a click on its heading or a key. If the selection is in the group, it moves
    /// to the heading; the shown tab stays shown.
    private void closeGroup(TreeItem<PreferencesNavigationItem> heading) {
        TreeItem<PreferencesNavigationItem> selected = tree.getSelectionModel().getSelectedItem();
        boolean holdsSelection = selected != null && selected.getParent() == heading;
        heading.setExpanded(false);
        if (holdsSelection) {
            tree.getSelectionModel().select(heading);
        }
    }

    /// Up and down walk through headings and tabs alike; a selected heading leaves the shown tab shown.
    /// Enter and space open or close the group of a selected heading; Enter must not reach the dialog,
    /// which would save. Left on a tab closes its group, as it does on the heading itself.
    private void handleGroupKeys(KeyEvent event) {
        TreeItem<PreferencesNavigationItem> selected = tree.getSelectionModel().getSelectedItem();
        if (selected == null) {
            return;
        }
        boolean onHeading = selected.getValue() instanceof PreferencesNavigationItem.Group;
        if (onHeading && (event.getCode() == KeyCode.ENTER || event.getCode() == KeyCode.SPACE)) {
            toggleGroup(selected);
            event.consume();
        } else if (!onHeading && event.getCode() == KeyCode.LEFT) {
            closeGroup(selected.getParent());
            event.consume();
        }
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
                    toggleGroup(heading);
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
