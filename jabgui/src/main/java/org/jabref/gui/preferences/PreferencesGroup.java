package org.jabref.gui.preferences;

import org.jabref.gui.icon.IconTheme;
import org.jabref.gui.icon.JabRefIcon;
import org.jabref.logic.l10n.Localization;

import org.jspecify.annotations.NullMarked;

/// A heading of the preferences dialog's side pane, under which related tabs are listed. Which tab
/// belongs to which group is declared in [PreferencesDialogViewModel], where the tabs are created, so
/// that the grouping can be read in one place.
@NullMarked
public enum PreferencesGroup {

    GENERAL(Localization.lang("General"), IconTheme.JabRefIcons.PREFERENCES_GENERAL),
    ENTRIES(Localization.lang("Entries"), IconTheme.JabRefIcons.PREFERENCES_ENTRIES),
    MAIN_WINDOW(Localization.lang("Main window"), IconTheme.JabRefIcons.PREFERENCES_MAIN_WINDOW),
    FILES(Localization.lang("Files"), IconTheme.JabRefIcons.PREFERENCES_FILES),
    IMPORT_AND_EXPORT(Localization.lang("Import and export"), IconTheme.JabRefIcons.PREFERENCES_IMPORT_EXPORT),
    SYNC_AND_STORAGE(Localization.lang("Sync and storage"), IconTheme.JabRefIcons.PREFERENCES_SYNC_STORAGE);

    private final String displayName;
    private final JabRefIcon icon;

    PreferencesGroup(String displayName, JabRefIcon icon) {
        this.displayName = displayName;
        this.icon = icon;
    }

    public String getDisplayName() {
        return displayName;
    }

    public JabRefIcon getIcon() {
        return icon;
    }
}
