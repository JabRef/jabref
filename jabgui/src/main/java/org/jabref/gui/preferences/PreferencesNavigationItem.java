package org.jabref.gui.preferences;

import java.util.Optional;

import org.jabref.gui.icon.JabRefIcon;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/// A row of the preferences dialog's side pane: a group heading or a tab under it. Only a tab shows
/// content; a group opens and closes.
@NullMarked
sealed interface PreferencesNavigationItem {

    String displayName();

    /// Group headings carry an icon; tabs under a heading do not.
    Optional<JabRefIcon> icon();

    record Group(PreferencesGroup group) implements PreferencesNavigationItem {

        @Override
        public String displayName() {
            return group.getDisplayName();
        }

        @Override
        public Optional<JabRefIcon> icon() {
            return Optional.of(group.getIcon());
        }
    }

    /// A tab, under the heading of its group; a tab of no group sits at the top level.
    record Tab(PreferencesTab tab, @Nullable PreferencesGroup group) implements PreferencesNavigationItem {

        @Override
        public String displayName() {
            return tab.getTabName();
        }

        @Override
        public Optional<JabRefIcon> icon() {
            return Optional.empty();
        }

        /// The heading above the tab's content: the group first, if the tab has one.
        Optional<String> groupName() {
            return Optional.ofNullable(group).map(PreferencesGroup::getDisplayName);
        }
    }
}
