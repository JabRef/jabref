package org.jabref.gui.preferences;

import java.util.Optional;

import org.jabref.gui.icon.JabRefIcon;

import org.jspecify.annotations.NullMarked;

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

        /// The text of the row, by which a walkthrough finds it.
        @Override
        public String toString() {
            return displayName();
        }

        @Override
        public Optional<JabRefIcon> icon() {
            return Optional.of(group.getIcon());
        }
    }

    /// A tab, under the heading of its group.
    record Tab(PreferencesTab tab, PreferencesGroup group) implements PreferencesNavigationItem {

        @Override
        public String displayName() {
            return tab.getTabName();
        }

        /// The text of the row, by which a walkthrough finds it.
        @Override
        public String toString() {
            return displayName();
        }

        @Override
        public Optional<JabRefIcon> icon() {
            return Optional.empty();
        }
    }
}
