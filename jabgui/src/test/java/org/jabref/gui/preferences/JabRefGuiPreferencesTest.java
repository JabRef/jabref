package org.jabref.gui.preferences;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

import org.jabref.gui.entryeditor.EntryEditorTabModel;
import org.jabref.gui.preview.PreviewPreferences;
import org.jabref.logic.preview.CustomizedPreviewStyle;
import org.jabref.logic.preview.TextBasedPreviewLayout;
import org.jabref.migrations.PreferencesMigrations;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JabRefGuiPreferencesTest {

    private static final String CONSOLE_COMMAND = "consoleCommand";
    private static final String CONSOLE_COMMAND_ARGUMENTS = "consoleCommandArguments";

    private static final EntryEditorTabModel PREVIEW =
            new EntryEditorTabModel.BuiltInTab(EntryEditorTabModel.BuiltIn.PREVIEW, true);
    private static final EntryEditorTabModel MAIN =
            new EntryEditorTabModel.BuiltInTab(EntryEditorTabModel.BuiltIn.ALL_FIELDS, true);
    private static final EntryEditorTabModel SOURCE =
            new EntryEditorTabModel.BuiltInTab(EntryEditorTabModel.BuiltIn.SOURCE, true);

    @Test
    void tooltipDurationDefaultsToIndefiniteAndCanBeChanged() {
        PreviewPreferences preferences = PreviewPreferences.getDefault();
        assertEquals(0, preferences.getTooltipDuration());

        preferences.tooltipDurationProperty().set(30);
        assertEquals(30, preferences.getTooltipDuration());
    }

    @Test
    void storedTabOrderIsApplied() {
        List<EntryEditorTabModel> ordered = JabRefGuiPreferences.applyStoredTabOrder(
                List.of(PREVIEW, MAIN, SOURCE),
                List.of("SOURCE", "ALL_FIELDS"));

        assertEquals(List.of(PREVIEW, SOURCE, MAIN), ordered);
    }

    @Test
    void tabsUnknownToStoredOrderAreAppendedInDefaultOrder() {
        List<EntryEditorTabModel> ordered = JabRefGuiPreferences.applyStoredTabOrder(
                List.of(PREVIEW, MAIN, SOURCE),
                List.of("SOURCE"));

        assertEquals(List.of(PREVIEW, SOURCE, MAIN), ordered);
    }

    @Test
    void duplicateCustomTabNamesAreAllKept() {
        EntryEditorTabModel first = new EntryEditorTabModel.CustomizedFieldsTab("General", List.of("keywords"));
        EntryEditorTabModel second = new EntryEditorTabModel.CustomizedFieldsTab("General", List.of("doi"));

        List<EntryEditorTabModel> ordered = JabRefGuiPreferences.applyStoredTabOrder(
                List.of(PREVIEW, MAIN, first, second),
                List.of("custom:General", "ALL_FIELDS"));

        // The stored-order entry consumes the first duplicate; the second survives at the end.
        assertEquals(List.of(PREVIEW, first, MAIN, second), ordered);
    }

    // [utest->req~entry-editor.custom-tabs.extract-field~1]
    @Test
    void parseCustomTabsReadsPlainStringsAndExtractObjects() {
        assertEquals(
                List.of(new EntryEditorTabModel.CustomizedFieldsTab(
                        "My tab", List.of("author", "doi"), Set.of("doi"))),
                JabRefGuiPreferences.parseCustomTabs(
                        """
                                {"My tab":["author",{"pattern":"doi","extract":true}]}
                                """));
    }

    @Test
    void migrateLegacyWindowsConsoleCommandKeepsExecutableWithSpaces() {
        List<String> expected = List.of("C:\\Program Files\\ConEmu\\ConEmu64.exe", "/single", "/dir", "%DIR");

        assertEquals(expected, JabRefGuiPreferences.migrateLegacyCommand(
                "C:\\Program Files\\ConEmu\\ConEmu64.exe /single /dir \"%DIR\"", expected));
    }

    @Test
    void migrateLegacyIssueCommandKeepsDirectoryAsOneArgument() {
        assertEquals(
                List.of("/usr/bin/gnome-terminal", "--working-directory=%DIR"),
                JabRefGuiPreferences.migrateLegacyCommand(
                        "/usr/bin/gnome-terminal --working-directory='%DIR'", List.of()));
    }

    @Test
    void storedCommandArgumentsUseStringListPreference() {
        JabRefGuiPreferences preferences = mock(JabRefGuiPreferences.class);
        List<String> command = List.of("browser", "--title=a;b", "C:\\Tools\\app.exe");
        when(preferences.hasKey(CONSOLE_COMMAND_ARGUMENTS)).thenReturn(true);
        when(preferences.getStringList(CONSOLE_COMMAND_ARGUMENTS)).thenReturn(command);

        assertEquals(command, JabRefGuiPreferences.getCommandArguments(
                preferences, CONSOLE_COMMAND_ARGUMENTS, CONSOLE_COMMAND, List.of()));
        verify(preferences).getStringList(CONSOLE_COMMAND_ARGUMENTS);
    }

    @Test
    void legacyCommandArgumentsAreStoredAsStringList() {
        JabRefGuiPreferences preferences = mock(JabRefGuiPreferences.class);
        List<String> command = List.of("terminal", "--title=a;b");
        when(preferences.hasKey(CONSOLE_COMMAND)).thenReturn(true);
        when(preferences.get(CONSOLE_COMMAND, "")).thenReturn("terminal '--title=a;b'");

        assertEquals(command, JabRefGuiPreferences.getCommandArguments(
                preferences, CONSOLE_COMMAND_ARGUMENTS, CONSOLE_COMMAND, List.of()));
        verify(preferences).putStringList(CONSOLE_COMMAND_ARGUMENTS, command);
    }

    @Test
    void storeCustomizedPreviewStylePersistsData() {
        List<CustomizedPreviewStyle> styles = List.of(
                new CustomizedPreviewStyle("id1", "name1", "text1"),
                new CustomizedPreviewStyle("id2", "name2", "text2"),
                new CustomizedPreviewStyle("id3", "name3", ""),
                new CustomizedPreviewStyle("id4", "name4", ""),
                new CustomizedPreviewStyle("id5", "name5", "hello\nworld"));
        JabRefGuiPreferences jabRefGuiPreferences = new InMemoryGuiPreferences();
        jabRefGuiPreferences.storeCustomizedPreviewStyle(styles);
        List<CustomizedPreviewStyle> customizedPreviewStyleList = jabRefGuiPreferences.getCustomizedPreviewStyle(List.of());
        assertEquals(styles, customizedPreviewStyleList);
    }

    @Test
    void storedDefaultStyleEqualsTheDefault() {
        List<CustomizedPreviewStyle> defaults = PreviewPreferences.getDefault().getCustomizedPreviewStyles();
        assertEquals(TextBasedPreviewLayout.NAME, defaults.getFirst().id());

        JabRefGuiPreferences jabRefGuiPreferences = new InMemoryGuiPreferences();
        jabRefGuiPreferences.storeCustomizedPreviewStyle(defaults);

        List<CustomizedPreviewStyle> customizedPreviewStyleList = jabRefGuiPreferences.getCustomizedPreviewStyle(defaults);
        assertEquals(TextBasedPreviewLayout.NAME, customizedPreviewStyleList.getFirst().id());
        assertEquals(defaults, customizedPreviewStyleList);
    }

    @Test
    void upgradeLegacyCustomPreviewStyleMigratedStyleIsReadByLoader() {
        JabRefGuiPreferences preferences = new InMemoryGuiPreferences();
        String legacyText = "<b>\\bibtextype</b>__NEWLINE__";
        preferences.put(JabRefGuiPreferences.PREVIEW_STYLE, legacyText);
        PreferencesMigrations.upgradeLegacyCustomPreviewStyle(preferences);

        CustomizedPreviewStyle expected = new CustomizedPreviewStyle(TextBasedPreviewLayout.NAME,
                TextBasedPreviewLayout.DEFAULT_DISPLAY_NAME,
                legacyText.replace("__NEWLINE__", "\n"));
        assertEquals(List.of(expected), preferences.getCustomizedPreviewStyle(List.of()));
    }

    @Test
    void upgradeLegacyCustomPreviewStyleEmptyListIsNotRemigrated() {
        JabRefGuiPreferences preferences = new InMemoryGuiPreferences();
        preferences.put(JabRefGuiPreferences.PREVIEW_STYLE, "<b>\\bibtextype</b>__NEWLINE__");
        PreferencesMigrations.upgradeLegacyCustomPreviewStyle(preferences);   // first startup
        preferences.storeCustomizedPreviewStyle(List.of());                   // user deletes every style

        PreferencesMigrations.upgradeLegacyCustomPreviewStyle(preferences);   // next startup

        assertEquals(List.of(), preferences.getCustomizedPreviewStyle(List.of()));
    }

    @Test
    void suppliedPreferencesNodePersistsWorkspaceSettings() throws BackingStoreException {
        Preferences node = Preferences.userRoot().node("/org/jabref-gui-preferences-test-" + UUID.randomUUID());
        try {
            JabRefGuiPreferences preferences = new JabRefGuiPreferences(node);
            preferences.getWorkspacePreferences().setMainFontSize(17);
            preferences.getWorkspacePreferences().setWrapMainTableText(false);
            preferences.getWorkspacePreferences().setShowLibraryTabEntryCount(false);

            JabRefGuiPreferences reloaded = new JabRefGuiPreferences(node);
            assertEquals(17, reloaded.getWorkspacePreferences().getMainFontSize());
            assertFalse(reloaded.getWorkspacePreferences().shouldWrapMainTableText());
            assertFalse(reloaded.getWorkspacePreferences().shouldShowLibraryTabEntryCount());
        } finally {
            node.removeNode();
        }
    }
}

class InMemoryGuiPreferences extends JabRefGuiPreferences {
    // Used so tests do not persist to local preferences
    private Map<String, String> store;

    private Map<String, String> store() {
        if (store == null) {
            store = new HashMap<>();
        }
        return store;
    }

    @Override
    public boolean hasKey(String key) {
        return store().containsKey(key);
    }

    @Override
    public String get(String key, String def) {
        return store().getOrDefault(key, def);
    }

    @Override
    public void put(String key, String value) {
        store().put(key, value);
    }

    @Override
    public boolean getBoolean(String key, boolean def) {
        return store().containsKey(key) ? Boolean.parseBoolean(store().get(key)) : def;
    }

    @Override
    public void putBoolean(String key, boolean value) {
        store().put(key, String.valueOf(value));
    }

    @Override
    protected void remove(String key) {
        store().remove(key);
    }
}
