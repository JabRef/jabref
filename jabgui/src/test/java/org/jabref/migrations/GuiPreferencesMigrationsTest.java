package org.jabref.migrations;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import org.jabref.gui.WorkspacePreferences;
import org.jabref.gui.keyboard.KeyBinding;
import org.jabref.gui.keyboard.KeyBindingCategory;
import org.jabref.gui.keyboard.KeyBindingRepository;
import org.jabref.gui.preferences.JabRefGuiPreferences;
import org.jabref.gui.theme.ThemeColorScheme;
import org.jabref.logic.FilePreferences;
import org.jabref.logic.preferences.CliPreferences;
import org.jabref.logic.preferences.JabRefCliPreferences;
import org.jabref.logic.preview.TextBasedPreviewLayout;

import com.airhacks.afterburner.injection.Injector;
import com.github.javakeyring.Keyring;
import com.github.javakeyring.PasswordAccessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Answers;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GuiPreferencesMigrationsTest {

    private JabRefGuiPreferences preferences;

    private JabRefCliPreferences jabRefCliPreferences;

    private final String[] oldStylePatterns = new String[] {"\\bibtexkey",
            "\\bibtexkey\\begin{title} - \\format[RemoveBrackets]{\\title}\\end{title}"};
    private final String[] newStylePatterns = new String[] {"[citationkey]",
            "[citationkey] - [title]"};

    @BeforeEach
    void setUp() {
        preferences = mock(JabRefGuiPreferences.class, Answers.RETURNS_DEEP_STUBS);
        Injector.setModelOrService(CliPreferences.class, preferences);
        jabRefCliPreferences = mock(JabRefCliPreferences.class);
    }

    @Test
    void oldStyleBibtexkeyPattern0() {
        when(preferences.get(eq(PreferencesMigrations.V4_0_IMPORT_FILENAME_PATTERN), any())).thenReturn(oldStylePatterns[0]);
        when(preferences.hasKey(PreferencesMigrations.V4_0_IMPORT_FILENAME_PATTERN)).thenReturn(true);

        PreferencesMigrations.upgradeImportFileAndDirePatterns(preferences);

        verify(preferences).put(PreferencesMigrations.V4_0_IMPORT_FILENAME_PATTERN, newStylePatterns[0]);
    }

    @Test
    void oldStyleBibtexkeyPattern1() {
        when(preferences.get(eq(PreferencesMigrations.V4_0_IMPORT_FILENAME_PATTERN), any())).thenReturn(oldStylePatterns[1]);
        when(preferences.hasKey(PreferencesMigrations.V4_0_IMPORT_FILENAME_PATTERN)).thenReturn(true);

        PreferencesMigrations.upgradeImportFileAndDirePatterns(preferences);

        verify(preferences).put(PreferencesMigrations.V4_0_IMPORT_FILENAME_PATTERN, newStylePatterns[1]);
    }

    @Test
    void arbitraryBibtexkeyPattern() {
        String arbitraryPattern = "[anyUserProvidedString]";

        when(preferences.get(eq(PreferencesMigrations.V4_0_IMPORT_FILENAME_PATTERN), any())).thenReturn(arbitraryPattern);

        PreferencesMigrations.upgradeImportFileAndDirePatterns(preferences);

        verify(preferences, never()).put(PreferencesMigrations.V4_0_IMPORT_FILENAME_PATTERN, arbitraryPattern);
    }

    @Test
    void upgradeMacKeyBindingDefaultsMigratesOldFullSnapshotWithoutOverwritingCustomizedBinding() {
        List<String> bindNames = Arrays.stream(KeyBinding.values()).map(KeyBinding::getConstant).toList();
        List<String> bindings = new ArrayList<>(Arrays.stream(KeyBinding.values()).map(KeyBinding::getDefaultKeyBinding).toList());
        bindings.set(bindNames.indexOf(KeyBinding.FOCUS_GROUP_LIST.getConstant()), "alt+s");
        bindings.set(bindNames.indexOf(KeyBinding.LOOKUP_DOC_IDENTIFIER.getConstant()), "alt+F");
        bindings.set(bindNames.indexOf(KeyBinding.CLEANUP.getConstant()), "shortcut+shift+9");

        when(preferences.getStringList(JabRefGuiPreferences.BIND_NAMES)).thenReturn(bindNames);
        when(preferences.getStringList(JabRefGuiPreferences.BINDINGS)).thenReturn(bindings);

        PreferencesMigrations.upgradeMacKeyBindingDefaults(preferences, true);

        List<String> expectedBindings = new ArrayList<>(bindings);
        expectedBindings.set(bindNames.indexOf(KeyBinding.FOCUS_GROUP_LIST.getConstant()), "shortcut+alt+G");
        expectedBindings.set(bindNames.indexOf(KeyBinding.LOOKUP_DOC_IDENTIFIER.getConstant()), "shortcut+alt+F");
        verify(preferences).putStringList(JabRefGuiPreferences.BINDINGS, expectedBindings);
        verify(preferences).putBoolean(JabRefGuiPreferences.MACOS_KEY_BINDING_DEFAULTS_MIGRATED, true);
    }

    /// Simulates a snapshot persisted before the macOS text-editing defaults existed: all editor bindings are empty.
    private static List<String> snapshotWithoutTextEditingDefaults(List<String> bindNames) {
        List<String> bindings = new ArrayList<>(Arrays.stream(KeyBinding.values()).map(KeyBinding::getDefaultKeyBinding).toList());
        Arrays.stream(KeyBinding.values())
              .filter(keyBinding -> keyBinding.getCategory() == KeyBindingCategory.EDITOR)
              .forEach(keyBinding -> bindings.set(bindNames.indexOf(keyBinding.getConstant()), ""));
        return bindings;
    }

    @Test
        // [utest->req~macos.text-editing-shortcuts~1]
    void upgradeMacTextEditingKeyBindingDefaultsAssignsDefaultsToEmptyEditorBindings() {
        List<String> bindNames = Arrays.stream(KeyBinding.values()).map(KeyBinding::getConstant).toList();
        List<String> bindings = snapshotWithoutTextEditingDefaults(bindNames);
        bindings.set(bindNames.indexOf(KeyBinding.EDITOR_END.getConstant()), "shortcut+shift+E");

        when(preferences.getStringList(JabRefGuiPreferences.BIND_NAMES)).thenReturn(bindNames);
        when(preferences.getStringList(JabRefGuiPreferences.BINDINGS)).thenReturn(bindings);

        PreferencesMigrations.upgradeMacTextEditingKeyBindingDefaults(preferences, true);

        List<String> expectedBindings = new ArrayList<>(bindings);
        expectedBindings.set(bindNames.indexOf(KeyBinding.EDITOR_BEGINNING.getConstant()), "ctrl+A");
        expectedBindings.set(bindNames.indexOf(KeyBinding.EDITOR_DELETE.getConstant()), "ctrl+D");
        expectedBindings.set(bindNames.indexOf(KeyBinding.EDITOR_BACKWARD.getConstant()), "ctrl+B");
        expectedBindings.set(bindNames.indexOf(KeyBinding.EDITOR_FORWARD.getConstant()), "ctrl+F");
        expectedBindings.set(bindNames.indexOf(KeyBinding.EDITOR_UP.getConstant()), "ctrl+P");
        expectedBindings.set(bindNames.indexOf(KeyBinding.EDITOR_DOWN.getConstant()), "ctrl+N");
        expectedBindings.set(bindNames.indexOf(KeyBinding.EDITOR_KILL_LINE.getConstant()), "ctrl+K");
        expectedBindings.set(bindNames.indexOf(KeyBinding.EDITOR_CENTER_CARET.getConstant()), "ctrl+L");
        expectedBindings.set(bindNames.indexOf(KeyBinding.EDITOR_INSERT_LINE_AFTER.getConstant()), "ctrl+O");
        expectedBindings.set(bindNames.indexOf(KeyBinding.EDITOR_TRANSPOSE_CHARACTERS.getConstant()), "ctrl+T");
        verify(preferences).putStringList(JabRefGuiPreferences.BINDINGS, expectedBindings);
        verify(preferences).putBoolean(JabRefGuiPreferences.MACOS_TEXT_EDITING_KEY_BINDING_DEFAULTS_MIGRATED, true);
    }

    @Test
        // [utest->req~macos.text-editing-shortcuts~1]
    void upgradeMacTextEditingKeyBindingDefaultsKeepsBindingEmptyIfKeyCombinationIsUsedByOtherAction() {
        List<String> bindNames = Arrays.stream(KeyBinding.values()).map(KeyBinding::getConstant).toList();
        List<String> bindings = snapshotWithoutTextEditingDefaults(bindNames);
        bindings.set(bindNames.indexOf(KeyBinding.CLEANUP.getConstant()), "Ctrl+T");

        when(preferences.getStringList(JabRefGuiPreferences.BIND_NAMES)).thenReturn(bindNames);
        when(preferences.getStringList(JabRefGuiPreferences.BINDINGS)).thenReturn(bindings);

        PreferencesMigrations.upgradeMacTextEditingKeyBindingDefaults(preferences, true);

        ArgumentCaptor<List<String>> migratedBindings = ArgumentCaptor.captor();
        verify(preferences).putStringList(eq(JabRefGuiPreferences.BINDINGS), migratedBindings.capture());
        assertEquals("", migratedBindings.getValue().get(bindNames.indexOf(KeyBinding.EDITOR_TRANSPOSE_CHARACTERS.getConstant())));
        assertEquals("Ctrl+T", migratedBindings.getValue().get(bindNames.indexOf(KeyBinding.CLEANUP.getConstant())));
        assertEquals("ctrl+A", migratedBindings.getValue().get(bindNames.indexOf(KeyBinding.EDITOR_BEGINNING.getConstant())));
    }

    @Test
        // [utest->req~macos.text-editing-shortcuts~1]
    void upgradeMacTextEditingKeyBindingDefaultsStoresMissingEditorBindingAsUnassignedIfKeyCombinationIsUsed() {
        List<String> bindNames = List.of(KeyBinding.CLEANUP.getConstant());
        List<String> bindings = List.of("ctrl+O");

        when(preferences.getStringList(JabRefGuiPreferences.BIND_NAMES)).thenReturn(bindNames);
        when(preferences.getStringList(JabRefGuiPreferences.BINDINGS)).thenReturn(bindings);

        PreferencesMigrations.upgradeMacTextEditingKeyBindingDefaults(preferences, true);

        ArgumentCaptor<List<String>> migratedNames = ArgumentCaptor.captor();
        ArgumentCaptor<List<String>> migratedBindings = ArgumentCaptor.captor();
        verify(preferences).putStringList(eq(JabRefGuiPreferences.BIND_NAMES), migratedNames.capture());
        verify(preferences).putStringList(eq(JabRefGuiPreferences.BINDINGS), migratedBindings.capture());
        KeyBindingRepository repository = new KeyBindingRepository(migratedNames.getValue(), migratedBindings.getValue());
        assertEquals(Optional.of(""), repository.get(KeyBinding.EDITOR_INSERT_LINE_AFTER));
        assertEquals(Optional.of("ctrl+T"), repository.get(KeyBinding.EDITOR_TRANSPOSE_CHARACTERS));
        assertEquals(Optional.of("ctrl+O"), repository.get(KeyBinding.CLEANUP));
    }

    @Test
    void upgradeMacTextEditingKeyBindingDefaultsMarksFreshPreferencesAsMigrated() {
        when(preferences.getStringList(JabRefGuiPreferences.BIND_NAMES)).thenReturn(List.of());
        when(preferences.getStringList(JabRefGuiPreferences.BINDINGS)).thenReturn(List.of());

        PreferencesMigrations.upgradeMacTextEditingKeyBindingDefaults(preferences, true);

        verify(preferences, never()).putStringList(eq(JabRefGuiPreferences.BINDINGS), any());
        verify(preferences).putBoolean(JabRefGuiPreferences.MACOS_TEXT_EDITING_KEY_BINDING_DEFAULTS_MIGRATED, true);
    }

    @Test
    void upgradeMacTextEditingKeyBindingDefaultsRunsOnlyOnce() {
        when(preferences.getBoolean(JabRefGuiPreferences.MACOS_TEXT_EDITING_KEY_BINDING_DEFAULTS_MIGRATED, false)).thenReturn(true);

        PreferencesMigrations.upgradeMacTextEditingKeyBindingDefaults(preferences, true);

        verify(preferences, never()).putStringList(any(), any());
        verify(preferences, never()).putBoolean(eq(JabRefGuiPreferences.MACOS_TEXT_EDITING_KEY_BINDING_DEFAULTS_MIGRATED), anyBoolean());
    }

    @Test
    void upgradeMacTextEditingKeyBindingDefaultsLeavesOtherPlatformsUnchanged() {
        PreferencesMigrations.upgradeMacTextEditingKeyBindingDefaults(preferences, false);

        verify(preferences, never()).putStringList(any(), any());
        verify(preferences, never()).putBoolean(eq(JabRefGuiPreferences.MACOS_TEXT_EDITING_KEY_BINDING_DEFAULTS_MIGRATED), anyBoolean());
    }

    @Test
    void upgradeMacKeyBindingDefaultsLeavesEditorBindingsToTextEditingMigration() {
        List<String> bindNames = Arrays.stream(KeyBinding.values()).map(KeyBinding::getConstant).toList();
        List<String> bindings = snapshotWithoutTextEditingDefaults(bindNames);
        bindings.set(bindNames.indexOf(KeyBinding.FOCUS_GROUP_LIST.getConstant()), "alt+s");
        bindings.set(bindNames.indexOf(KeyBinding.LOOKUP_DOC_IDENTIFIER.getConstant()), "alt+F");

        when(preferences.getStringList(JabRefGuiPreferences.BIND_NAMES)).thenReturn(bindNames);
        when(preferences.getStringList(JabRefGuiPreferences.BINDINGS)).thenReturn(bindings);

        PreferencesMigrations.upgradeMacKeyBindingDefaults(preferences, true);

        List<String> expectedBindings = new ArrayList<>(bindings);
        expectedBindings.set(bindNames.indexOf(KeyBinding.FOCUS_GROUP_LIST.getConstant()), "shortcut+alt+G");
        expectedBindings.set(bindNames.indexOf(KeyBinding.LOOKUP_DOC_IDENTIFIER.getConstant()), "shortcut+alt+F");
        verify(preferences).putStringList(JabRefGuiPreferences.BINDINGS, expectedBindings);
    }

    @Test
    void upgradeMacRedoKeyBindingDefaultMigratesUnchangedRedoBinding() {
        List<String> bindNames = Arrays.stream(KeyBinding.values()).map(KeyBinding::getConstant).toList();
        List<String> bindings = new ArrayList<>(Arrays.stream(KeyBinding.values()).map(KeyBinding::getDefaultKeyBinding).toList());
        bindings.set(bindNames.indexOf(KeyBinding.REDO.getConstant()), "shortcut+Y");

        when(preferences.getStringList(JabRefGuiPreferences.BIND_NAMES)).thenReturn(bindNames);
        when(preferences.getStringList(JabRefGuiPreferences.BINDINGS)).thenReturn(bindings);

        PreferencesMigrations.upgradeMacRedoKeyBindingDefault(preferences, true);

        List<String> expectedBindings = new ArrayList<>(bindings);
        expectedBindings.set(bindNames.indexOf(KeyBinding.REDO.getConstant()), "shortcut+shift+Z");
        verify(preferences).putStringList(JabRefGuiPreferences.BINDINGS, expectedBindings);
        verify(preferences).putBoolean(JabRefGuiPreferences.MACOS_REDO_KEY_BINDING_DEFAULT_MIGRATED, true);
    }

    @Test
    void upgradeMacRedoKeyBindingDefaultPreservesCustomizedRedoBinding() {
        List<String> bindNames = List.of(KeyBinding.REDO.getConstant());
        List<String> bindings = List.of("shortcut+alt+Y");

        when(preferences.getStringList(JabRefGuiPreferences.BIND_NAMES)).thenReturn(bindNames);
        when(preferences.getStringList(JabRefGuiPreferences.BINDINGS)).thenReturn(bindings);

        PreferencesMigrations.upgradeMacRedoKeyBindingDefault(preferences, true);

        verify(preferences, never()).putStringList(eq(JabRefGuiPreferences.BINDINGS), any());
        verify(preferences).putBoolean(JabRefGuiPreferences.MACOS_REDO_KEY_BINDING_DEFAULT_MIGRATED, true);
    }

    @Test
    void upgradeMacRedoKeyBindingDefaultKeepsRedoWhenShortcutShiftZIsInUse() {
        List<String> bindNames = List.of(KeyBinding.REDO.getConstant(), KeyBinding.CLEANUP.getConstant());
        List<String> bindings = List.of("shortcut+Y", "Shortcut+Shift+Z");

        when(preferences.getStringList(JabRefGuiPreferences.BIND_NAMES)).thenReturn(bindNames);
        when(preferences.getStringList(JabRefGuiPreferences.BINDINGS)).thenReturn(bindings);

        PreferencesMigrations.upgradeMacRedoKeyBindingDefault(preferences, true);

        verify(preferences, never()).putStringList(eq(JabRefGuiPreferences.BINDINGS), any());
        verify(preferences).putBoolean(JabRefGuiPreferences.MACOS_REDO_KEY_BINDING_DEFAULT_MIGRATED, true);
    }

    @Test
    void upgradeMacRedoKeyBindingDefaultKeepsRedoWhenMetaShiftZIsInUse() {
        List<String> bindNames = List.of(KeyBinding.REDO.getConstant(), KeyBinding.CLEANUP.getConstant());
        List<String> bindings = List.of("shortcut+Y", "meta+shift+Z");

        when(preferences.getStringList(JabRefGuiPreferences.BIND_NAMES)).thenReturn(bindNames);
        when(preferences.getStringList(JabRefGuiPreferences.BINDINGS)).thenReturn(bindings);

        PreferencesMigrations.upgradeMacRedoKeyBindingDefault(preferences, true);

        verify(preferences, never()).putStringList(eq(JabRefGuiPreferences.BINDINGS), any());
        verify(preferences).putBoolean(JabRefGuiPreferences.MACOS_REDO_KEY_BINDING_DEFAULT_MIGRATED, true);
    }

    @Test
    void upgradeMacRedoKeyBindingDefaultStoresMissingRedoAsUnassignedIfShortcutIsInUse() {
        List<String> bindNames = List.of(KeyBinding.CLEANUP.getConstant());
        List<String> bindings = List.of("shortcut+shift+Z");

        when(preferences.getStringList(JabRefGuiPreferences.BIND_NAMES)).thenReturn(bindNames);
        when(preferences.getStringList(JabRefGuiPreferences.BINDINGS)).thenReturn(bindings);

        PreferencesMigrations.upgradeMacRedoKeyBindingDefault(preferences, true);

        ArgumentCaptor<List<String>> migratedNames = ArgumentCaptor.captor();
        ArgumentCaptor<List<String>> migratedBindings = ArgumentCaptor.captor();
        verify(preferences).putStringList(eq(JabRefGuiPreferences.BIND_NAMES), migratedNames.capture());
        verify(preferences).putStringList(eq(JabRefGuiPreferences.BINDINGS), migratedBindings.capture());
        KeyBindingRepository repository = new KeyBindingRepository(migratedNames.getValue(), migratedBindings.getValue());
        assertEquals(Optional.of(""), repository.get(KeyBinding.REDO));
        assertEquals(Optional.of("shortcut+shift+Z"), repository.get(KeyBinding.CLEANUP));
        verify(preferences).putBoolean(JabRefGuiPreferences.MACOS_REDO_KEY_BINDING_DEFAULT_MIGRATED, true);
    }

    @Test
    void upgradeMacRedoKeyBindingDefaultLeavesMissingRedoUnchangedIfShortcutIsUnused() {
        List<String> bindNames = List.of(KeyBinding.CLEANUP.getConstant());
        List<String> bindings = List.of("alt+F8");

        when(preferences.getStringList(JabRefGuiPreferences.BIND_NAMES)).thenReturn(bindNames);
        when(preferences.getStringList(JabRefGuiPreferences.BINDINGS)).thenReturn(bindings);

        PreferencesMigrations.upgradeMacRedoKeyBindingDefault(preferences, true);

        verify(preferences, never()).putStringList(any(), any());
        verify(preferences).putBoolean(JabRefGuiPreferences.MACOS_REDO_KEY_BINDING_DEFAULT_MIGRATED, true);
    }

    @Test
    void upgradeMacRedoKeyBindingDefaultMarksFreshPreferencesAsMigrated() {
        when(preferences.getStringList(JabRefGuiPreferences.BIND_NAMES)).thenReturn(List.of());
        when(preferences.getStringList(JabRefGuiPreferences.BINDINGS)).thenReturn(List.of());

        PreferencesMigrations.upgradeMacRedoKeyBindingDefault(preferences, true);

        verify(preferences, never()).putStringList(eq(JabRefGuiPreferences.BINDINGS), any());
        verify(preferences).putBoolean(JabRefGuiPreferences.MACOS_REDO_KEY_BINDING_DEFAULT_MIGRATED, true);
    }

    @Test
    void upgradeMacRedoKeyBindingDefaultRunsOnlyOnce() {
        when(preferences.getBoolean(JabRefGuiPreferences.MACOS_REDO_KEY_BINDING_DEFAULT_MIGRATED, false)).thenReturn(true);

        PreferencesMigrations.upgradeMacRedoKeyBindingDefault(preferences, true);

        verify(preferences, never()).putStringList(any(), any());
        verify(preferences, never()).putBoolean(eq(JabRefGuiPreferences.MACOS_REDO_KEY_BINDING_DEFAULT_MIGRATED), anyBoolean());
    }

    @Test
    void upgradeMacRedoKeyBindingDefaultLeavesOtherPlatformsUnchanged() {
        PreferencesMigrations.upgradeMacRedoKeyBindingDefault(preferences, false);

        verify(preferences, never()).putStringList(any(), any());
        verify(preferences, never()).putBoolean(eq(JabRefGuiPreferences.MACOS_REDO_KEY_BINDING_DEFAULT_MIGRATED), anyBoolean());
    }

    @Test
    void previewStyleReviewToComment() {
        String oldPreviewStyle = """
                <font face="sans-serif">__NEWLINE__\
                Customized preview style using reviews and comments:__NEWLINE__\
                \\begin{review}<BR><BR><b>Review: </b> \\format[HTMLChars]{\\review} \\end{review}__NEWLINE__\
                \\begin{comment} Something: \\format[HTMLChars]{\\comment} special \\end{comment}__NEWLINE__\
                </font>__NEWLINE__\
                \\begin{pages}<BR> p. \\format[FormatPagesForHTML]{\\pages}\\end{pages}__NEWLINE__\
                \\begin{abstract}<BR><BR><b>Abstract: </b>\\format[HTMLChars]{\\abstract} \\end{abstract}__NEWLINE__""";

        String newPreviewStyle = """
                <font face="sans-serif">__NEWLINE__\
                Customized preview style using reviews and comments:__NEWLINE__\
                \\begin{comment}<BR><BR><b>Comment: </b> \\format[Markdown,HTMLChars(keepCurlyBraces)]{\\comment} \\end{comment}__NEWLINE__\
                \\begin{comment} Something: \\format[Markdown,HTMLChars(keepCurlyBraces)]{\\comment} special \\end{comment}__NEWLINE__\
                </font>__NEWLINE__\
                \\begin{pages}<BR> p. \\format[FormatPagesForHTML]{\\pages}\\end{pages}__NEWLINE__\
                \\begin{doi}<BR>doi <a href="https://doi.org/\\format[DOIStrip]{\\doi}">\\format[DOIStrip]{\\doi}</a>\\end{doi}__NEWLINE__\
                \\begin{url}<BR>URL <a href="\\url">\\url</a>\\end{url}__NEWLINE__\
                \\begin{abstract}<BR><BR><b>Abstract: </b>\\format[LatexToUnicode,HTMLChars]{\\abstract} \\end{abstract}__NEWLINE__""";

        when(preferences.get(eq(JabRefGuiPreferences.PREVIEW_STYLE), anyString())).thenReturn(oldPreviewStyle);

        PreferencesMigrations.upgradePreviewStyle(preferences);

        verify(preferences).put(JabRefGuiPreferences.PREVIEW_STYLE, newPreviewStyle);
    }

    @Test
    void previewStyleAbstractFormatterMigratesWhenOtherPatternsAreMissing() {
        String oldPreviewStyle = """
                <font face="sans-serif">__NEWLINE__\
                Custom preview style with no migration patterns.__NEWLINE__\
                \\begin{title}<BR><b>\\format[HTMLChars]{\\title}</b>\\end{title}__NEWLINE__\
                \\begin{pages}<BR> p. \\format[FormatPagesForHTML]{\\pages}\\end{pages}__NEWLINE__\
                \\begin{note}<BR>\\format[HTMLChars]{\\note}\\end{note}__NEWLINE__\
                \\begin{abstract}<BR><BR><b>Abstract: </b>\\format[HTMLChars]{\\abstract} \\end{abstract}__NEWLINE__\
                </font>__NEWLINE__""";

        String migratedPreviewStyle = """
                <font face="sans-serif">__NEWLINE__\
                Custom preview style with no migration patterns.__NEWLINE__\
                \\begin{title}<BR><b>\\format[HTMLChars]{\\title}</b>\\end{title}__NEWLINE__\
                \\begin{pages}<BR> p. \\format[FormatPagesForHTML]{\\pages}\\end{pages}__NEWLINE__\
                \\begin{note}<BR>\\format[HTMLChars]{\\note}\\end{note}__NEWLINE__\
                \\begin{abstract}<BR><BR><b>Abstract: </b>\\format[LatexToUnicode,HTMLChars]{\\abstract} \\end{abstract}__NEWLINE__\
                </font>__NEWLINE__""";

        when(preferences.get(eq(JabRefGuiPreferences.PREVIEW_STYLE), anyString())).thenReturn(oldPreviewStyle);

        PreferencesMigrations.upgradePreviewStyle(preferences);

        verify(preferences).put(JabRefGuiPreferences.PREVIEW_STYLE, migratedPreviewStyle);
    }

    @Test
    void previewStyleNameChanged() {
        String oldCycle = "Customized preview style;ieee.csl";
        when(preferences.get(eq(JabRefGuiPreferences.PREVIEW_CYCLE), anyString())).thenReturn(oldCycle);

        PreferencesMigrations.upgradeBuiltinPreviewName(preferences);

        verify(preferences).put(JabRefGuiPreferences.PREVIEW_CYCLE, "PREVIEW;ieee.csl");
    }

    @Test
    void upgradeColumnPreferencesAlreadyMigrated() {
        List<String> columnNames = Arrays.asList("entrytype", "author/editor", "title", "year", "journal/booktitle", "citationkey", "printed");
        List<String> columnWidths = Arrays.asList("75", "300", "470", "60", "130", "100", "30");

        when(preferences.getStringList(JabRefGuiPreferences.COLUMN_NAMES)).thenReturn(columnNames);
        when(preferences.getStringList(JabRefGuiPreferences.COLUMN_WIDTHS)).thenReturn(columnWidths);

        PreferencesMigrations.upgradeColumnPreferences(preferences);

        verify(preferences, never()).put(JabRefGuiPreferences.COLUMN_NAMES, "anyString");
        verify(preferences, never()).put(JabRefGuiPreferences.COLUMN_WIDTHS, "anyString");
    }

    @Test
    void upgradeColumnPreferencesFromWithoutTypes() {
        List<String> columnNames = Arrays.asList("entrytype", "author/editor", "title", "year", "journal/booktitle", "citationkey", "printed");
        List<String> columnWidths = Arrays.asList("75", "300", "470", "60", "130", "100", "30");
        List<String> updatedNames = Arrays.asList("groups", "files", "linked_id", "field:entrytype", "field:author/editor", "field:title", "field:year", "field:journal/booktitle", "field:citationkey", "special:printed");
        List<String> updatedWidths = Arrays.asList("28", "28", "28", "75", "300", "470", "60", "130", "100", "30");
        List<String> newSortTypes = Arrays.asList("ASCENDING", "ASCENDING", "ASCENDING", "ASCENDING", "ASCENDING", "ASCENDING", "ASCENDING", "ASCENDING", "ASCENDING", "ASCENDING");

        when(preferences.getStringList(JabRefGuiPreferences.COLUMN_NAMES)).thenReturn(columnNames);
        when(preferences.getStringList(JabRefGuiPreferences.COLUMN_WIDTHS)).thenReturn(columnWidths);

        PreferencesMigrations.upgradeColumnPreferences(preferences);

        verify(preferences).putStringList(JabRefGuiPreferences.COLUMN_NAMES, updatedNames);
        verify(preferences).putStringList(JabRefGuiPreferences.COLUMN_WIDTHS, updatedWidths);
        verify(preferences).putStringList(JabRefGuiPreferences.COLUMN_SORT_TYPES, newSortTypes);
    }

    @Test
    void changeColumnPreferencesVariableNamesFor51() {
        List<String> columnNames = Arrays.asList("entrytype", "author/editor", "title", "year", "journal/booktitle", "citationkey", "printed");
        List<String> columnWidths = Arrays.asList("75", "300", "470", "60", "130", "100", "30");

        // The variable names have to be hardcoded, because they have changed between 5.0 and 5.1
        when(preferences.getStringList("columnNames")).thenReturn(columnNames);
        when(preferences.getStringList("columnWidths")).thenReturn(columnWidths);
        when(preferences.getStringList("mainTableColumnSortTypes")).thenReturn(columnNames);
        when(preferences.getStringList("mainTableColumnSortOrder")).thenReturn(columnWidths);

        when(preferences.getStringList(JabRefGuiPreferences.COLUMN_NAMES)).thenReturn(List.of());
        when(preferences.getStringList(JabRefGuiPreferences.COLUMN_WIDTHS)).thenReturn(List.of());
        when(preferences.getStringList(JabRefGuiPreferences.COLUMN_SORT_TYPES)).thenReturn(List.of());
        when(preferences.getStringList(JabRefGuiPreferences.COLUMN_SORT_ORDER)).thenReturn(List.of());

        PreferencesMigrations.changeColumnVariableNamesFor51(preferences);

        verify(preferences).putStringList(JabRefGuiPreferences.COLUMN_NAMES, columnNames);
        verify(preferences).putStringList(JabRefGuiPreferences.COLUMN_WIDTHS, columnWidths);
        verify(preferences).putStringList(JabRefGuiPreferences.COLUMN_NAMES, columnNames);
        verify(preferences).putStringList(JabRefGuiPreferences.COLUMN_WIDTHS, columnWidths);
    }

    @Test
    void changeColumnPreferencesVariableNamesBackwardsCompatibility() {
        List<String> columnNames = Arrays.asList("entrytype", "author/editor", "title", "year", "journal/booktitle", "citationkey", "printed");
        List<String> columnWidths = Arrays.asList("75", "300", "470", "60", "130", "100", "30");

        // The variable names have to be hardcoded, because they have changed between 5.0 and 5.1
        when(preferences.getStringList("columnNames")).thenReturn(columnNames);
        when(preferences.getStringList("columnWidths")).thenReturn(columnWidths);
        when(preferences.getStringList("mainTableColumnSortTypes")).thenReturn(columnNames);
        when(preferences.getStringList("mainTableColumnSortOrder")).thenReturn(columnWidths);

        when(preferences.getStringList(JabRefGuiPreferences.COLUMN_NAMES)).thenReturn(List.of());
        when(preferences.getStringList(JabRefGuiPreferences.COLUMN_WIDTHS)).thenReturn(List.of());
        when(preferences.getStringList(JabRefGuiPreferences.COLUMN_SORT_TYPES)).thenReturn(List.of());
        when(preferences.getStringList(JabRefGuiPreferences.COLUMN_SORT_ORDER)).thenReturn(List.of());

        PreferencesMigrations.upgradeColumnPreferences(preferences);

        verify(preferences, never()).put("columnNames", "anyString");
        verify(preferences, never()).put("columnWidths", "anyString");
        verify(preferences, never()).put("mainTableColumnSortTypes", "anyString");
        verify(preferences, never()).put("mainTableColumnSortOrder", "anyString");
    }

    @Test
    void restoreColumnVariablesForBackwardCompatibility() {
        List<String> updatedNames = Arrays.asList("groups", "files", "linked_id", "field:entrytype", "field:author/editor", "field:title", "field:year", "field:journal/booktitle", "field:citationkey", "special:printed");
        List<String> columnNames = Arrays.asList("entrytype", "author/editor", "title", "year", "journal/booktitle", "citationkey", "printed");
        List<String> columnWidths = Arrays.asList("100", "100", "100", "100", "100", "100", "100");

        when(preferences.getStringList("columnNames")).thenReturn(updatedNames);

        when(preferences.get(eq("mainFontSize"), any())).thenReturn("11.2");

        PreferencesMigrations.restoreVariablesForBackwardCompatibility(preferences);

        verify(preferences).putStringList("columnNames", columnNames);
        verify(preferences).putStringList("columnWidths", columnWidths);
        verify(preferences).put("columnSortTypes", "");
        verify(preferences).put("columnSortOrder", "");

        verify(preferences).putInt("mainFontSize", 11);
    }

    @Test
    void moveApiKeysToKeyRing() throws PasswordAccessException {
        final String fetcherCustomKeyNames = "fetcherCustomKeyNames";
        final String fetcherCustomKeys = "fetcherCustomKeys";
        final Keyring keyring = mock(Keyring.class);

        when(preferences.getStringList(fetcherCustomKeyNames)).thenReturn(List.of("FetcherA", "FetcherB", "FetcherC"));
        when(preferences.getStringList(fetcherCustomKeys)).thenReturn(List.of("KeyA", "KeyB", "KeyC"));

        when(keyring.getPassword("org.jabref.apikeys", "FetcherA")).thenThrow(new PasswordAccessException("No entry stored"));
        when(keyring.getPassword("org.jabref.apikeys", "FetcherB")).thenThrow(new PasswordAccessException("No entry stored"));
        when(keyring.getPassword("org.jabref.apikeys", "FetcherC")).thenThrow(new PasswordAccessException("No entry stored"));

        try (MockedStatic<Keyring> keyringFactory = Mockito.mockStatic(Keyring.class, Answers.RETURNS_DEEP_STUBS)) {
            keyringFactory.when(Keyring::create).thenReturn(keyring);

            PreferencesMigrations.moveApiKeysToKeyring(preferences);

            verify(keyring).setPassword(eq("org.jabref.apikeys"), eq("FetcherA"), eq("KeyA"));
            verify(keyring).setPassword(eq("org.jabref.apikeys"), eq("FetcherB"), eq("KeyB"));
            verify(keyring).setPassword(eq("org.jabref.apikeys"), eq("FetcherC"), eq("KeyC"));
            verify(preferences).deleteKey(fetcherCustomKeys);
        }
    }

    @Test
    void moveApiKeysToKeyRingKeepsExistingKey() throws PasswordAccessException {
        final String fetcherCustomKeyNames = "fetcherCustomKeyNames";
        final String fetcherCustomKeys = "fetcherCustomKeys";
        final Keyring keyring = mock(Keyring.class);

        when(preferences.getStringList(fetcherCustomKeyNames)).thenReturn(List.of("FetcherA", "FetcherB"));
        when(preferences.getStringList(fetcherCustomKeys)).thenReturn(List.of("StaleA", "KeyB"));
        when(keyring.getPassword("org.jabref.apikeys", "FetcherA")).thenReturn("CurrentA");
        when(keyring.getPassword("org.jabref.apikeys", "FetcherB")).thenThrow(new PasswordAccessException("No entry stored"));

        try (MockedStatic<Keyring> keyringFactory = Mockito.mockStatic(Keyring.class, Answers.RETURNS_DEEP_STUBS)) {
            keyringFactory.when(Keyring::create).thenReturn(keyring);
            PreferencesMigrations.moveApiKeysToKeyring(preferences);

            verify(keyring, never()).setPassword(eq("org.jabref.apikeys"), eq("FetcherA"), any());
            verify(keyring).setPassword(eq("org.jabref.apikeys"), eq("FetcherB"), eq("KeyB"));
            verify(keyring).deletePassword(eq("org.jabref.customapikeys"), eq("FetcherA"));
            verify(keyring).deletePassword(eq("org.jabref.customapikeys"), eq("FetcherB"));
            verify(preferences).deleteKey(fetcherCustomKeys);
        }
    }

    @Test
    void moveApiKeysToKeyRingKeepsLegacyEntryWithoutNewValue() throws PasswordAccessException {
        final String fetcherCustomKeyNames = "fetcherCustomKeyNames";
        final String fetcherCustomKeys = "fetcherCustomKeys";
        final Keyring keyring = mock(Keyring.class);

        when(preferences.getStringList(fetcherCustomKeyNames)).thenReturn(List.of("FetcherA"));
        when(preferences.getStringList(fetcherCustomKeys)).thenReturn(List.of(""));
        when(keyring.getPassword("org.jabref.apikeys", "FetcherA")).thenThrow(new PasswordAccessException("No entry stored"));

        try (MockedStatic<Keyring> keyringFactory = Mockito.mockStatic(Keyring.class, Answers.RETURNS_DEEP_STUBS)) {
            keyringFactory.when(Keyring::create).thenReturn(keyring);
            PreferencesMigrations.moveApiKeysToKeyring(preferences);

            verify(keyring, never()).setPassword(anyString(), anyString(), anyString());
            verify(keyring, never()).deletePassword(anyString(), anyString());
            verify(preferences).deleteKey(fetcherCustomKeys);
        }
    }

    @Test
    void upgradeCleanupsRemovesRemovedIssnCleanupJob() {
        when(preferences.hasKey(JabRefCliPreferences.CLEANUP_JOBS)).thenReturn(true);
        when(preferences.getStringList(JabRefCliPreferences.CLEANUP_JOBS)).thenReturn(List.of("CLEAN_UP_DOI", "CLEAN_UP_ISSN", "RENAME_PDF"));
        when(preferences.get(anyString(), anyString())).thenReturn("");

        PreferencesMigrations.upgradeCleanups(preferences);

        verify(preferences).putStringList(JabRefCliPreferences.CLEANUP_JOBS, List.of("CLEAN_UP_DOI", "RENAME_PDF"));
    }

    @Test
    void resolveBibTexStringsFields() {
        String oldPrefsValue = "author;booktitle;editor;editora;editorb;editorc;institution;issuetitle;journal;journalsubtitle;journaltitle;mainsubtitle;month;publisher;shortauthor;shorteditor;subtitle;titleaddon";
        String expectedValue = "author;booktitle;editor;editora;editorb;editorc;institution;issuetitle;journal;journalsubtitle;journaltitle;mainsubtitle;month;publisher;shortauthor;shorteditor;subtitle;titleaddon;monthfiled";
        when(preferences.get(eq(JabRefCliPreferences.RESOLVE_STRINGS_FOR_FIELDS), any())).thenReturn(oldPrefsValue);

        PreferencesMigrations.upgradeResolveBibTeXStringsFields(preferences);
        verify(preferences).put(JabRefCliPreferences.RESOLVE_STRINGS_FOR_FIELDS, expectedValue);
    }

    @Test
    void upgradeThemeMigratesOldDarkCssToDarkTheme() {
        WorkspacePreferences workspacePreferences = mock(WorkspacePreferences.class);
        when(preferences.get("fxTheme", null)).thenReturn("Dark.css");
        when(preferences.getWorkspacePreferences()).thenReturn(workspacePreferences);

        PreferencesMigrations.upgradeTheme(preferences);

        verify(workspacePreferences).setColorScheme(ThemeColorScheme.DARK);
        verify(preferences).deleteKey("fxTheme");
    }

    @Test
    void upgradeThemeMigratesEmptyThemeToLightWhenThemeSyncOsIsDisabled() {
        WorkspacePreferences workspacePreferences = mock(WorkspacePreferences.class);
        when(preferences.get("fxTheme", null)).thenReturn("");
        when(preferences.getBoolean("themeSyncOs", true)).thenReturn(false);
        when(preferences.getWorkspacePreferences()).thenReturn(workspacePreferences);

        PreferencesMigrations.upgradeTheme(preferences);

        verify(workspacePreferences).setColorScheme(ThemeColorScheme.LIGHT);
    }

    @Test
    void upgradeThemeKeepsDefaultsWhenThemeSyncOsWasEnabled() {
        WorkspacePreferences workspacePreferences = mock(WorkspacePreferences.class);
        when(preferences.get("fxTheme", null)).thenReturn("");
        when(preferences.getBoolean("themeSyncOs", true)).thenReturn(true);
        when(preferences.getWorkspacePreferences()).thenReturn(workspacePreferences);

        PreferencesMigrations.upgradeTheme(preferences);

        verify(workspacePreferences, never()).setTheme(any());
        verify(workspacePreferences, never()).setColorScheme(any());
    }

    @Test
    void upgradeThemeDoesNothingWhenOldPreferenceIsAbsent() {
        WorkspacePreferences workspacePreferences = mock(WorkspacePreferences.class);
        when(preferences.get("fxTheme", null)).thenReturn(null);
        when(preferences.getWorkspacePreferences()).thenReturn(workspacePreferences);

        PreferencesMigrations.upgradeTheme(preferences);

        verify(preferences, never()).deleteKey(anyString());
        verify(workspacePreferences, never()).setTheme(any());
        verify(workspacePreferences, never()).setColorScheme(any());
        verify(workspacePreferences, never()).setCustomTheme(any());
    }

    @Test
    void upgradeEntryEditorCustomTabsConvertsSeriesToJson() {
        when(preferences.get(eq("entryEditorCustomTabs"), any())).thenReturn(null);
        when(preferences.get(eq("customTabName_0"), any())).thenReturn("General");
        when(preferences.getStringList("customTabFields_0")).thenReturn(List.of("keywords", "doi"));
        when(preferences.get(eq("customTabName_1"), any())).thenReturn("Abstract");
        when(preferences.getStringList("customTabFields_1")).thenReturn(List.of("abstract"));
        when(preferences.get(eq("customTabName_2"), any())).thenReturn(null);

        PreferencesMigrations.upgradeEntryEditorCustomTabs(preferences);

        // "Abstract" with its stock field is a former default tab and is dropped
        verify(preferences).put("entryEditorCustomTabs", "{\"General\":[\"keywords\",\"doi\"]}");
    }

    @Test
    void upgradeEntryEditorCustomTabsDropsFormerDefaultGeneralTab() {
        when(preferences.get(eq("entryEditorCustomTabs"), any())).thenReturn(null);
        when(preferences.get(eq("customTabName_0"), any())).thenReturn("Allgemein");
        // the v6.0-alpha.3 default set (stored unordered)
        when(preferences.getStringList("customTabFields_0")).thenReturn(List.of(
                "printed", "priority", "qualityassured", "ranking", "readstatus", "relevance",
                "doi", "icore", "crossref", "keywords", "eprint", "url", "file", "groups", "owner", "timestamp"));
        when(preferences.get(eq("customTabName_1"), any())).thenReturn("Mine");
        when(preferences.getStringList("customTabFields_1")).thenReturn(List.of("keywords", "comment-.*"));
        when(preferences.get(eq("customTabName_2"), any())).thenReturn(null);

        PreferencesMigrations.upgradeEntryEditorCustomTabs(preferences);

        verify(preferences).put("entryEditorCustomTabs", "{\"Mine\":[\"keywords\",\"comment-.*\"]}");
    }

    @Test
    void upgradeEntryEditorCustomTabsKeepsCustomizedTabsResemblingDefaults() {
        when(preferences.get(eq("entryEditorCustomTabs"), any())).thenReturn(null);
        // stock field set, but user-defined name
        when(preferences.get(eq("customTabName_0"), any())).thenReturn("My summary");
        when(preferences.getStringList("customTabFields_0")).thenReturn(List.of("abstract"));
        // stock name, but a field removed from the v5 default set
        when(preferences.get(eq("customTabName_1"), any())).thenReturn("General");
        when(preferences.getStringList("customTabFields_1")).thenReturn(List.of(
                "printed", "priority", "qualityassured", "ranking", "readstatus", "relevance",
                "crossref", "keywords", "eprint", "url", "file", "groups", "owner", "timestamp"));
        // cross-match: a stock "Abstract" name (German) paired with a shipped General field set
        when(preferences.get(eq("customTabName_2"), any())).thenReturn("Zusammenfassung");
        when(preferences.getStringList("customTabFields_2")).thenReturn(List.of(
                "printed", "priority", "qualityassured", "ranking", "readstatus", "relevance",
                "doi", "crossref", "keywords", "eprint", "url", "file", "groups", "owner", "timestamp"));
        when(preferences.get(eq("customTabName_3"), any())).thenReturn(null);

        PreferencesMigrations.upgradeEntryEditorCustomTabs(preferences);

        verify(preferences).put(eq("entryEditorCustomTabs"), eq(
                "{\"My summary\":[\"abstract\"],\"General\":[\"printed\",\"priority\",\"qualityassured\",\"ranking\",\"readstatus\",\"relevance\",\"crossref\",\"keywords\",\"eprint\",\"url\",\"file\",\"groups\",\"owner\",\"timestamp\"],"
                        + "\"Zusammenfassung\":[\"printed\",\"priority\",\"qualityassured\",\"ranking\",\"readstatus\",\"relevance\",\"doi\",\"crossref\",\"keywords\",\"eprint\",\"url\",\"file\",\"groups\",\"owner\",\"timestamp\"]}"));
    }

    @Test
    void upgradeEntryEditorCustomTabsDropsJabRef3DefaultTabs() {
        when(preferences.get(eq("entryEditorCustomTabs"), any())).thenReturn(null);
        // the JabRef 3.8.2 defaults, stored under a German UI ("Review" localized "Überprüfung")
        when(preferences.get(eq("customTabName_0"), any())).thenReturn("Allgemein");
        when(preferences.getStringList("customTabFields_0")).thenReturn(List.of(
                "crossref", "keywords", "file", "doi", "url", "comment", "owner", "timestamp"));
        when(preferences.get(eq("customTabName_1"), any())).thenReturn("Zusammenfassung");
        when(preferences.getStringList("customTabFields_1")).thenReturn(List.of("abstract"));
        when(preferences.get(eq("customTabName_2"), any())).thenReturn("Überprüfung");
        when(preferences.getStringList("customTabFields_2")).thenReturn(List.of("review"));
        when(preferences.get(eq("customTabName_3"), any())).thenReturn(null);

        PreferencesMigrations.upgradeEntryEditorCustomTabs(preferences);

        verify(preferences).put("entryEditorCustomTabs", "{}");
    }

    @Test
    void upgradeEntryEditorCustomTabsDropsJabRef5DefaultCommentsTab() {
        when(preferences.get(eq("entryEditorCustomTabs"), any())).thenReturn(null);
        when(preferences.get(eq("customTabName_0"), any())).thenReturn("Comments");
        when(preferences.getStringList("customTabFields_0")).thenReturn(List.of("comment"));
        when(preferences.get(eq("customTabName_1"), any())).thenReturn(null);

        PreferencesMigrations.upgradeEntryEditorCustomTabs(preferences);

        verify(preferences).put("entryEditorCustomTabs", "{}");
    }

    @Test
    void upgradeEntryEditorCustomTabsStoresEmptyMapWhenOnlyDefaultsWereStored() {
        when(preferences.get(eq("entryEditorCustomTabs"), any())).thenReturn(null);
        when(preferences.get(eq("customTabName_0"), any())).thenReturn("Abstract");
        when(preferences.getStringList("customTabFields_0")).thenReturn(List.of("abstract"));
        when(preferences.get(eq("customTabName_1"), any())).thenReturn(null);

        PreferencesMigrations.upgradeEntryEditorCustomTabs(preferences);

        verify(preferences).put("entryEditorCustomTabs", "{}");
    }

    @Test
    void upgradeEntryEditorCustomTabsKeepsExistingJson() {
        when(preferences.get(eq("entryEditorCustomTabs"), any())).thenReturn("{\"General\":[\"keywords\"]}");

        PreferencesMigrations.upgradeEntryEditorCustomTabs(preferences);

        verify(preferences, never()).put(eq("entryEditorCustomTabs"), anyString());
    }

    @Test
    void upgradeKeyBindingsToJavaFXConvertsLegacySpaceFormat() {
        when(preferences.getStringList(JabRefGuiPreferences.BINDINGS)).thenReturn(List.of("ctrl A", "shift B"));

        PreferencesMigrations.upgradeKeyBindingsToJavaFX(preferences);

        verify(preferences).putStringList(JabRefGuiPreferences.BINDINGS, List.of("shortcut+A", "shift+B"));
    }

    @Test
    void upgradeKeyBindingsToJavaFXDoesNotRewriteExistingCtrlBinding() {
        when(preferences.getStringList(JabRefGuiPreferences.BINDINGS)).thenReturn(List.of("ctrl+A"));

        PreferencesMigrations.upgradeKeyBindingsToJavaFX(preferences);

        verify(preferences).putStringList(JabRefGuiPreferences.BINDINGS, List.of("ctrl+A"));
    }

    @Test
    void upgradeLegacyCustomPreviewStyleLegacyMigrationIsVerified() {
        when(jabRefCliPreferences.get(JabRefGuiPreferences.PREVIEW_STYLE, "")).thenReturn("\\myText__NEWLINE__");

        PreferencesMigrations.upgradeLegacyCustomPreviewStyle(jabRefCliPreferences);

        verify(jabRefCliPreferences).put(JabRefGuiPreferences.PREVIEW_STYLE_CUSTOMIZED_ID + "0", TextBasedPreviewLayout.NAME);
        verify(jabRefCliPreferences).put(JabRefGuiPreferences.PREVIEW_STYLE_CUSTOMIZED_NAME + "0", TextBasedPreviewLayout.defaultName());
        verify(jabRefCliPreferences).put(JabRefGuiPreferences.PREVIEW_STYLE_CUSTOMIZED_TEXT + "0", "\\myText__NEWLINE__");
        verify(jabRefCliPreferences).putBoolean(JabRefGuiPreferences.PREVIEW_STYLE_CUSTOMIZED_MIGRATED, true);
    }

    @Test
    void upgradeLegacyCustomPreviewStyleNewlinesInTheLegacyStyleAreStoredEncoded() {
        when(jabRefCliPreferences.get(JabRefGuiPreferences.PREVIEW_STYLE, "")).thenReturn("someLegacyText\n");

        PreferencesMigrations.upgradeLegacyCustomPreviewStyle(jabRefCliPreferences);
        verify(jabRefCliPreferences).put(JabRefGuiPreferences.PREVIEW_STYLE_CUSTOMIZED_TEXT + "0", "someLegacyText__NEWLINE__");
    }

    @Test
    void upgradeLegacyCustomPreviewStyleIsDefault() {
        when(jabRefCliPreferences.get(JabRefGuiPreferences.PREVIEW_STYLE, "")).thenReturn(TextBasedPreviewLayout.DEFAULT);

        PreferencesMigrations.upgradeLegacyCustomPreviewStyle(jabRefCliPreferences);
        verify(jabRefCliPreferences).putBoolean(JabRefGuiPreferences.PREVIEW_STYLE_CUSTOMIZED_MIGRATED, true);
        verify(jabRefCliPreferences, never()).put(anyString(), anyString());
    }

    @Test
    void upgradeLegacyCustomPreviewStyleLegacyTextIsBlank() {
        PreferencesMigrations.upgradeLegacyCustomPreviewStyle(jabRefCliPreferences);
        verify(jabRefCliPreferences).putBoolean(JabRefGuiPreferences.PREVIEW_STYLE_CUSTOMIZED_MIGRATED, true);
        verify(jabRefCliPreferences, never()).put(anyString(), anyString());
    }

    @Test
    void upgradeLegacyCustomPreviewStyleExistingStyleEarlyExit() {
        when(jabRefCliPreferences.hasKey(JabRefGuiPreferences.PREVIEW_STYLE_CUSTOMIZED_ID + "0")).thenReturn(true);

        PreferencesMigrations.upgradeLegacyCustomPreviewStyle(jabRefCliPreferences);
        verify(jabRefCliPreferences, never()).put(anyString(), anyString());
        verify(jabRefCliPreferences, never()).putBoolean(anyString(), anyBoolean());
    }

    @Test
    void upgradeLegacyCustomPreviewStyleAlreadyMigratedEarlyExit() {
        when(jabRefCliPreferences.getBoolean(JabRefGuiPreferences.PREVIEW_STYLE_CUSTOMIZED_MIGRATED, false)).thenReturn(true);

        PreferencesMigrations.upgradeLegacyCustomPreviewStyle(jabRefCliPreferences);
        verify(jabRefCliPreferences, never()).put(anyString(), anyString());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void upgradeImportDialogDownloadLinkedFilesCopiesWebSearchChoice(boolean webSearchChoice) {
        // [utest->req~import.dialog.download-linked-files~1]
        FilePreferences filePreferences = mock(FilePreferences.class);
        when(preferences.getFilePreferences()).thenReturn(filePreferences);
        when(preferences.hasKey("importDialogDownloadLinkedFiles")).thenReturn(false);
        when(preferences.hasKey("downloadLinkedFiles")).thenReturn(true);
        when(preferences.getBoolean(eq("downloadLinkedFiles"), anyBoolean())).thenReturn(webSearchChoice);

        PreferencesMigrations.upgradeImportDialogDownloadLinkedFiles(preferences);

        verify(filePreferences).setImportDialogDownloadLinkedFiles(webSearchChoice);
        verify(preferences).putBoolean("importDialogDownloadLinkedFiles", webSearchChoice);
        verify(filePreferences, never()).setDownloadLinkedFiles(anyBoolean());
    }

    @Test
    void upgradeImportDialogDownloadLinkedFilesKeepsStoredDialogChoice() {
        FilePreferences filePreferences = mock(FilePreferences.class);
        when(preferences.getFilePreferences()).thenReturn(filePreferences);
        when(preferences.hasKey("importDialogDownloadLinkedFiles")).thenReturn(true);
        when(preferences.hasKey("downloadLinkedFiles")).thenReturn(true);

        PreferencesMigrations.upgradeImportDialogDownloadLinkedFiles(preferences);

        verify(filePreferences, never()).setImportDialogDownloadLinkedFiles(anyBoolean());
        verify(preferences, never()).putBoolean(eq("importDialogDownloadLinkedFiles"), anyBoolean());
    }

    @Test
    void upgradeImportDialogDownloadLinkedFilesKeepsDefaultForNewUsers() {
        FilePreferences filePreferences = mock(FilePreferences.class);
        when(preferences.getFilePreferences()).thenReturn(filePreferences);
        when(preferences.hasKey("importDialogDownloadLinkedFiles")).thenReturn(false);
        when(preferences.getBoolean("downloadLinkedFiles", true)).thenReturn(true);

        PreferencesMigrations.upgradeImportDialogDownloadLinkedFiles(preferences);

        verify(filePreferences).setImportDialogDownloadLinkedFiles(true);
        verify(preferences).putBoolean("importDialogDownloadLinkedFiles", true);
    }
}
