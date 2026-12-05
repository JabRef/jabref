package org.jabref.gui.preferences;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SequencedMap;
import java.util.Set;
import java.util.function.Consumer;
import java.util.prefs.Preferences;
import java.util.stream.Collectors;

import javafx.scene.control.TableColumn;

import org.jabref.gui.CoreGuiPreferences;
import org.jabref.gui.WorkspacePreferences;
import org.jabref.gui.autocompleter.AutoCompletePreferences;
import org.jabref.gui.duplicationFinder.DuplicateResolverDialog;
import org.jabref.gui.edit.CopyToPreferences;
import org.jabref.gui.entryeditor.EntryEditorPreferences;
import org.jabref.gui.entryeditor.EntryEditorTabModel;
import org.jabref.gui.externalfiles.UnlinkedFilesDialogPreferences;
import org.jabref.gui.externalfiletype.ExternalFileTypes;
import org.jabref.gui.fieldeditors.identifier.MathSciNetPreferences;
import org.jabref.gui.frame.ExternalApplicationsPreferences;
import org.jabref.gui.frame.SidePanePreferences;
import org.jabref.gui.groups.GroupViewMode;
import org.jabref.gui.groups.GroupsPreferences;
import org.jabref.gui.keyboard.KeyBindingRepository;
import org.jabref.gui.maintable.ColumnPreferences;
import org.jabref.gui.maintable.MainTableColumnModel;
import org.jabref.gui.maintable.MainTablePreferences;
import org.jabref.gui.maintable.NameDisplayPreferences;
import org.jabref.gui.mergeentries.DiffMode;
import org.jabref.gui.mergeentries.MergeDialogPreferences;
import org.jabref.gui.newentry.NewEntryDialogTab;
import org.jabref.gui.newentry.NewEntryPreferences;
import org.jabref.gui.preview.PreviewPreferences;
import org.jabref.gui.sidepane.SidePaneType;
import org.jabref.gui.specialfields.SpecialFieldsPreferences;
import org.jabref.gui.theme.StyleSheet;
import org.jabref.gui.theme.ThemeColorScheme;
import org.jabref.gui.theme.ThemePreset;
import org.jabref.gui.welcome.DonationPreferences;
import org.jabref.logic.citationstyle.CSLStyleLoader;
import org.jabref.logic.exporter.BibDatabaseWriter;
import org.jabref.logic.exporter.ExportPreferences;
import org.jabref.logic.exporter.SelfContainedSaveConfiguration;
import org.jabref.logic.externalfiles.DateRange;
import org.jabref.logic.externalfiles.ExternalFileSorter;
import org.jabref.logic.importer.fetcher.MrDlibPreferences;
import org.jabref.logic.importer.fetcher.citation.CitationCountFetcherType;
import org.jabref.logic.importer.fetcher.citation.CitationFetcherType;
import org.jabref.logic.journals.JournalAbbreviationRepository;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.os.CommandLineParser;
import org.jabref.logic.preferences.AutoCompleteFirstNameMode;
import org.jabref.logic.preferences.JabRefCliPreferences;
import org.jabref.logic.preview.BstPreviewLayout;
import org.jabref.logic.preview.CitationStylePreviewLayout;
import org.jabref.logic.preview.CustomizedPreviewStyle;
import org.jabref.logic.preview.PreviewLayout;
import org.jabref.logic.preview.TextBasedPreviewLayout;
import org.jabref.logic.util.strings.StringUtil;
import org.jabref.model.entry.BibEntryTypesManager;
import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.types.EntryType;
import org.jabref.model.entry.types.StandardEntryType;
import org.jabref.model.groups.GroupHierarchyType;
import org.jabref.model.metadata.SaveOrder;
import org.jabref.model.metadata.SelfContainedSaveOrder;

import com.airhacks.afterburner.injection.Injector;
import com.google.common.annotations.VisibleForTesting;
import com.tobiasdiez.easybind.EasyBind;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

public class JabRefGuiPreferences extends JabRefCliPreferences implements GuiPreferences {

    // Public because needed for pref migration
    public static final String AUTOCOMPLETER_COMPLETE_FIELDS = "autoCompleteFields";

    // region Preview - public for pref migrations
    public static final String PREVIEW_STYLE = "previewStyle";
    public static final String PREVIEW_STYLE_CUSTOMIZED_ID = "previewStyleCustomizedId";
    public static final String PREVIEW_STYLE_CUSTOMIZED_NAME = "previewStyleCustomizedName";
    public static final String PREVIEW_STYLE_CUSTOMIZED_TEXT = "previewStyleCustomizedText";
    public static final String PREVIEW_STYLE_CUSTOMIZED_MIGRATED = "previewStyleCustomizedMigrated";
    public static final String PREVIEW_CYCLE_POS = "cyclePreviewPos";
    public static final String PREVIEW_CYCLE = "cyclePreview";
    public static final String PREVIEW_AS_TAB = "previewAsTab";
    public static final String PREVIEW_IN_ENTRY_TABLE_TOOLTIP = "previewInEntryTableTooltip";
    public static final String ENTRY_TABLE_TOOLTIP_DURATION = "entryTableTooltipDuration";
    public static final String PREVIEW_BST_LAYOUT_PATHS = "previewBstLayoutPaths";
    public static final String PREVIEW_COVER_IMAGE_DOWNLOAD = "coverDownload";
    // endregion

    // region keybindings - public because needed for pref migration
    public static final String BIND_NAMES = "bindNames";
    public static final String BINDINGS = "bindings";
    public static final String MACOS_KEY_BINDING_DEFAULTS_MIGRATED = "macOSKeyBindingDefaultsMigrated";
    public static final String MACOS_TEXT_EDITING_KEY_BINDING_DEFAULTS_MIGRATED = "macOSTextEditingKeyBindingDefaultsMigrated";
    // endregion

    // region column names
    // public because of migration
    // Variable names have changed to ensure backward compatibility with pre 5.0 releases of JabRef
    // Pre 5.1: columnNames, columnWidths, columnSortTypes, columnSortOrder
    public static final String COLUMN_NAMES = "mainTableColumnNames";
    public static final String COLUMN_WIDTHS = "mainTableColumnWidths";
    public static final String COLUMN_SORT_TYPES = "mainTableColumnSortTypes";
    public static final String COLUMN_SORT_ORDER = "mainTableColumnSortOrder";
    // The column list spans the COLUMN_NAMES/COLUMN_WIDTHS/COLUMN_SORT_TYPES keys above; this synthetic key is never
    // written to the backing store and only serves as the binding's reporting key in getPreferences()/getDefaults().
    private static final String MAIN_TABLE_COLUMNS = "mainTableColumns";
    // endregion

    private static final Logger LOGGER = LoggerFactory.getLogger(JabRefGuiPreferences.class);

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    // region WorkspacePreferences
    private static final String OVERRIDE_DEFAULT_FONT_SIZE = "overrideDefaultFontSize";
    private static final String MAIN_FONT_SIZE = "mainFontSize";
    private static final String THEME = "theme";
    private static final String THEME_COLOR_SCHEME = "themeColorScheme";
    private static final String THEME_CUSTOM = "themeCustom";
    private static final String OPEN_LAST_EDITED = "openLastEdited";
    private static final String SHOW_ADVANCED_HINTS = "showAdvancedHints";
    private static final String CONFIRM_DELETE = "confirmDelete";
    private static final String CONFIRM_HIDE_TAB_BAR = "confirmHideTabBar";
    private static final String WRAP_MAIN_TABLE_TEXT = "wrapMainTableText";
    private static final String SHOW_LIBRARY_TAB_ENTRY_COUNT = "showLibraryTabEntryCount";
    private static final String SELECTED_SLR_CATALOGS = "selectedSlrCatalogs";
    // endregion

    // region core GUI preferences
    private static final String MAIN_WINDOW_POS_X = "mainWindowPosX";
    private static final String MAIN_WINDOW_POS_Y = "mainWindowPosY";
    private static final String MAIN_WINDOW_WIDTH = "mainWindowSizeX";
    private static final String MAIN_WINDOW_HEIGHT = "mainWindowSizeY";
    private static final String MAIN_WINDOW_MAXIMISED = "windowMaximised";
    private static final String MAIN_WINDOW_SIDEPANE_WIDTH = "sidePaneWidthFX";
    private static final String MAIN_WINDOW_EDITOR_HEIGHT = "entryEditorHeightFX";
    // endregion

    private static final String SIDE_PANE_COMPONENT_PREFERRED_POSITIONS = "sidePaneComponentPreferredPositions";
    private static final String SIDE_PANE_COMPONENT_NAMES = "sidePaneComponentNames";

    // region main table, main table columns, save columns
    private static final String AUTO_RESIZE_MODE = "autoResizeMode";
    private static final String EXTRA_FILE_COLUMNS = "extraFileColumns";

    private static final String SEARCH_DIALOG_COLUMN_WIDTHS = "searchTableColumnWidths";
    private static final String SEARCH_DIALOG_COLUMN_SORT_TYPES = "searchDialogColumnSortTypes";
    private static final String SEARCH_DIALOG_COLUMN_SORT_ORDER = "searchDalogColumnSortOrder";
    // The column list spans COLUMN_NAMES (shared with the main table) plus the SEARCH_DIALOG_COLUMN_WIDTHS/_SORT_TYPES
    // keys; this synthetic key is never written to the backing store and only serves as the binding's reporting key.
    private static final String SEARCH_DIALOG_COLUMNS = "searchDialogColumns";
    // endregion

    // region NameDisplayPreferences
    private static final String NAMES_LAST_ONLY = "namesLastOnly";
    private static final String ABBR_AUTHOR_NAMES = "abbrAuthorNames";
    private static final String NAMES_NATBIB = "namesNatbib";
    private static final String NAMES_FIRST_LAST = "namesFf";
    private static final String NAMES_AS_IS = "namesAsIs";
    // endregion

    // region ExternalApplicationsPreferences
    private static final String EXTERNAL_FILE_TYPES = "externalFileTypes";
    private static final String CONSOLE_COMMAND = "consoleCommand";
    private static final String CONSOLE_COMMAND_ARGUMENTS = "consoleCommandArguments";
    private static final String LEGACY_WINDOWS_CONSOLE_COMMAND = "C:\\Program Files\\ConEmu\\ConEmu64.exe /single /dir \"%DIR\"";
    private static final String USE_DEFAULT_CONSOLE_APPLICATION = "useDefaultConsoleApplication";
    private static final String USE_DEFAULT_FILE_BROWSER_APPLICATION = "userDefaultFileBrowserApplication";
    private static final String EMAIL_SUBJECT = "emailSubject";
    private static final String KINDLE_EMAIL = "kindleEmail";
    private static final String OPEN_FOLDERS_OF_ATTACHED_FILES = "openFoldersOfAttachedFiles";
    private static final String FILE_BROWSER_COMMAND = "fileBrowserCommand";
    private static final String FILE_BROWSER_COMMAND_ARGUMENTS = "fileBrowserCommandArguments";
    // endregion

    // region Auto completion
    private static final String AUTO_COMPLETE = "autoComplete";
    private static final String AUTOCOMPLETER_FIRSTNAME_MODE = "autoCompFirstNameMode";
    private static final String AUTOCOMPLETER_LAST_FIRST = "autoCompLF";
    private static final String AUTOCOMPLETER_FIRST_LAST = "autoCompFF";
    // endregion

    // region SidePanePreferences
    private static final String SELECTED_FETCHER_INDEX = "selectedFetcherIndex";
    private static final String WEB_SEARCH_VISIBLE = "webSearchVisible";
    private static final String OO_SHOW_PANEL = "showOOPanel";
    private static final String GROUP_SIDEPANE_VISIBLE = "groupSidepaneVisible";
    // The visible panes span the three *_VISIBLE flags above and the preferred positions span the two
    // SIDE_PANE_COMPONENT_* series; these synthetic keys are never written to the backing store and only serve as the
    // respective bindings' reporting keys in getPreferences()/getDefaults() (see bindMap/PUSH_APPLICATIONS_PATHS_KEY).
    private static final String SIDE_PANE_VISIBLE_PANES = "sidePaneVisiblePanes";
    private static final String SIDE_PANE_PREFERRED_POSITIONS = "sidePanePreferredPositions";
    // endregion

    // region GroupsPreferences
    private static final String AUTO_ASSIGN_GROUP = "autoAssignGroup";
    private static final String DISPLAY_GROUP_COUNT = "displayGroupCount";
    private static final String AUTO_INCLUDE_SELECTED_ENTRIES = "autoIncludeSelectedEntries";
    // The view mode spans the three GROUP_VIEW_* flags above; this synthetic key is never written to the backing store
    // and only serves as the binding's reporting key in getPreferences()/getDefaults() (see bindMap/PUSH_APPLICATIONS_PATHS_KEY).
    private static final String GROUP_VIEW_MODE = "groupViewMode";
    private static final String GROUP_VIEW_INTERSECTION = "groupIntersection";
    private static final String GROUP_VIEW_FILTER = "groupFilter";
    private static final String GROUP_VIEW_INVERT = "groupInvert";
    private static final String DEFAULT_HIERARCHICAL_CONTEXT = "defaultHierarchicalContext";
    private static final String GROUP_SHOW_AI_CHAT = "groupShowAiChat";
    // endregion

    // region specialFieldsPreferences
    private static final String SPECIALFIELDSENABLED = "specialFieldsEnabled";
    // endregion

    private static final String UNLINKED_FILES_SELECTED_EXTENSION = "unlinkedFilesSelectedExtension";
    private static final String UNLINKED_FILES_SELECTED_DATE_RANGE = "unlinkedFilesSelectedDateRange";
    private static final String UNLINKED_FILES_SELECTED_SORT = "unlinkedFilesSelectedSort";

    private static final String INCLUDE_CROSS_REFERENCES = "includeCrossReferences";
    private static final String ASK_FOR_INCLUDING_CROSS_REFERENCES = "askForIncludingCrossReferences";

    // region Donation preferences
    private static final String DONATION_NEVER_SHOW = "donationNeverShow";
    private static final String DONATION_NEXT_NOTIFICATION_EPOCH_DAY = "donationNextNotificationEpochDay";
    // endregion

    // region NewEntryPreferences
    private static final String CREATE_ENTRY_APPROACH = "latestApproach";
    private static final String CREATE_ENTRY_EXPAND_RECOMMENDED = "typesRecommendedExpanded";
    private static final String CREATE_ENTRY_EXPAND_OTHER = "typesOtherExpanded";
    private static final String CREATE_ENTRY_EXPAND_CUSTOM = "typesCustomExpanded";
    private static final String CREATE_ENTRY_IMMEDIATE_TYPE = "latestImmediateType";
    private static final String CREATE_ENTRY_ID_LOOKUP_GUESSING = "idLookupGuessing";
    private static final String CREATE_ENTRY_ID_FETCHER_NAME = "latestIdFetcherName";
    private static final String CREATE_ENTRY_INTERPRET_PARSER_NAME = "latestInterpretParserName";
    // endregion

    // region EntryEditorPreferences
    // The tab list is persisted across the many SHOW_* flags below; this synthetic key is never written to the
    // backing store and only serves as the tabModels binding's reporting key in getPreferences()/getDefaults()
    // (see bindMap/PUSH_APPLICATIONS_PATHS_KEY for the same pattern).
    private static final String ENTRY_EDITOR_TABS = "entryEditorTabs";
    // All custom tabs in one JSON object, `{"tab name": ["field pattern", ...], ...}`, in display order.
    // The numbered-series format of versions up to v6.0-alpha.6 is converted to this key by
    // org.jabref.migrations.PreferencesMigrations#upgradeEntryEditorCustomTabs (key name duplicated there).
    private static final String ENTRY_EDITOR_CUSTOM_TABS = "entryEditorCustomTabs";
    private static final String ENTRY_EDITOR_TAB_ORDER = "entryEditorTabOrder";
    private static final String AUTO_OPEN_FORM = "autoOpenForm";
    private static final String SHOW_ALL_FIELDS_TAB = "showAllFieldsTab";
    private static final String SHOW_RECOMMENDATIONS = "showRecommendations";
    private static final String SHOW_AI_SUMMARY = "showAiSummary";
    private static final String SHOW_AI_CHAT = "showAiChat";
    private static final String SHOW_LATEX_CITATIONS = "showLatexCitations";
    private static final String SHOW_FILE_ANNOTATIONS = "showFileAnnotations";
    private static final String DEFAULT_SHOW_SOURCE = "defaultShowSource";
    private static final String VALIDATE_IN_ENTRY_EDITOR = "validateInEntryEditor";
    private static final String ALLOW_INTEGER_EDITION_BIBTEX = "allowIntegerEditionBibtex";
    private static final String AUTOLINK_FILES_ENABLED = "autoLinkFilesEnabled";
    private static final String JOURNAL_POPUP = "journalPopup";
    private static final String SHOW_SCITE_TAB = "showSciteTab";
    private static final String SHOW_USER_COMMENTS_FIELDS = "showUserCommentsFields";
    private static final String SHOW_SOURCE_TAB = "showSourceTab";
    private static final String SHOW_FULLTEXT_SEARCH_TAB = "showFulltextSearchTab";
    private static final String ENTRY_EDITOR_PREVIEW_DIVIDER_POS = "entryEditorPreviewDividerPos";
    private static final String CITATION_FETCHER_TYPE = "citationFetcherType";
    private static final String CITATION_COUNT_FETCHER_TYPE = "citationCountFetcherType";
    // endregion

    // region MathSciNetPreferences
    private static final String MATHSCINET_SYNC_WITH_BROWSER = "mathSciNetSyncWithBrowser";
    // endregion

    // region MrDlibPreferences
    private static final String MRDLIB_ACCEPT_RECOMMENDATIONS = "acceptRecommendations";
    private static final String MRDLIB_SEND_LANGUAGE_DATA = "sendLanguageData";
    private static final String MRDLIB_SEND_OS_DATA = "sendOSData";
    private static final String MRDLIB_SEND_TIMEZONE_DATA = "sendTimezoneData";
    // endregion

    private static JabRefGuiPreferences singleton;

    private EntryEditorPreferences entryEditorPreferences;
    private MergeDialogPreferences mergeDialogPreferences;
    private AutoCompletePreferences autoCompletePreferences;
    private CoreGuiPreferences coreGuiPreferences;
    private WorkspacePreferences workspacePreferences;
    private UnlinkedFilesDialogPreferences unlinkedFilesDialogPreferences;
    private ExternalApplicationsPreferences externalApplicationsPreferences;
    private SidePanePreferences sidePanePreferences;
    private GroupsPreferences groupsPreferences;
    private SpecialFieldsPreferences specialFieldsPreferences;
    private PreviewPreferences previewPreferences;
    private NameDisplayPreferences nameDisplayPreferences;
    private MainTablePreferences mainTablePreferences;
    private ColumnPreferences mainTableColumnPreferences;
    private ColumnPreferences searchDialogColumnPreferences;
    private KeyBindingRepository keyBindingRepository;
    private CopyToPreferences copyToPreferences;
    private NewEntryPreferences newEntryPreferences;
    private DonationPreferences donationPreferences;
    private MrDlibPreferences mrDlibPreferences;
    private MathSciNetPreferences mathSciNetPreferences;

    public JabRefGuiPreferences() {
        super();
    }

    public JabRefGuiPreferences(Preferences preferencesNode) {
        super(preferencesNode);
    }

    /// @deprecated Never ever add a call to this method. There should be only one caller.
    /// All other usages should get the preferences passed (or injected).
    /// The JabRef team leaves the `@deprecated` annotation to have IntelliJ listing this method with a strike-through.
    @Deprecated
    public static JabRefGuiPreferences getInstance() {
        if (JabRefGuiPreferences.singleton == null) {
            JabRefGuiPreferences.singleton = new JabRefGuiPreferences();
        }
        return JabRefGuiPreferences.singleton;
    }

    @Override
    protected void initializeAll() {
        super.initializeAll();
        getCopyToPreferences();
        getEntryEditorPreferences();
        getMergeDialogPreferences();
        getAutoCompletePreferences();
        getGuiPreferences();
        getWorkspacePreferences();
        getUnlinkedFilesDialogPreferences();
        getSidePanePreferences();
        getExternalApplicationsPreferences();
        getGroupsPreferences();
        getSpecialFieldsPreferences();
        getPreviewPreferences();
        getNameDisplayPreferences();
        getMainTableColumnPreferences();
        getMainTablePreferences();
        getSearchDialogColumnPreferences();
        getNewEntryPreferences();
        getDonationPreferences();
        getMrDlibPreferences();
        getMathSciNetPreferences();
    }

    // region CopyToPreferences
    public CopyToPreferences getCopyToPreferences() {
        if (copyToPreferences != null) {
            return copyToPreferences;
        }

        CopyToPreferences defaultValues = CopyToPreferences.getDefault();

        copyToPreferences = new CopyToPreferences(
                getBoolean(ASK_FOR_INCLUDING_CROSS_REFERENCES, defaultValues.getShouldAskForIncludingCrossReferences()),
                getBoolean(INCLUDE_CROSS_REFERENCES, defaultValues.getShouldIncludeCrossReferences()));

        bindBoolean(copyToPreferences.shouldAskForIncludingCrossReferencesProperty(), ASK_FOR_INCLUDING_CROSS_REFERENCES, defaultValues.getShouldAskForIncludingCrossReferences());
        bindBoolean(copyToPreferences.shouldIncludeCrossReferencesProperty(), INCLUDE_CROSS_REFERENCES, defaultValues.getShouldIncludeCrossReferences());

        return copyToPreferences;
    }
    // endregion

    // region MathSciNetPreferences
    public MathSciNetPreferences getMathSciNetPreferences() {
        if (mathSciNetPreferences != null) {
            return mathSciNetPreferences;
        }

        MathSciNetPreferences defaultValues = MathSciNetPreferences.getDefault();

        mathSciNetPreferences = new MathSciNetPreferences(
                getBoolean(MATHSCINET_SYNC_WITH_BROWSER, defaultValues.getSyncWithBrowser()));

        bindBoolean(mathSciNetPreferences.syncWithBrowserProperty(), MATHSCINET_SYNC_WITH_BROWSER, defaultValues.getSyncWithBrowser());

        return mathSciNetPreferences;
    }
    // endregion

    // region EntryEditorPreferences
    public EntryEditorPreferences getEntryEditorPreferences() {
        if (entryEditorPreferences != null) {
            return entryEditorPreferences;
        }

        EntryEditorPreferences defaultValues = EntryEditorPreferences.getDefault();

        entryEditorPreferences = new EntryEditorPreferences(
                getEntryEditorTabs(defaultValues),
                getBoolean(AUTO_OPEN_FORM, defaultValues.shouldOpenOnNewEntry()),
                getBoolean(DEFAULT_SHOW_SOURCE, defaultValues.showSourceTabByDefault()),
                getBoolean(VALIDATE_IN_ENTRY_EDITOR, defaultValues.shouldEnableValidation()),
                getBoolean(ALLOW_INTEGER_EDITION_BIBTEX, defaultValues.shouldAllowIntegerEditionBibtex()),
                getBoolean(AUTOLINK_FILES_ENABLED, defaultValues.autoLinkFilesEnabled()),
                EntryEditorPreferences.JournalPopupEnabled.fromString(get(JOURNAL_POPUP, defaultValues.shouldEnableJournalPopup().name())),
                CitationFetcherType.safeValueOf(get(CITATION_FETCHER_TYPE, defaultValues.getCitationFetcherType().name())),
                CitationCountFetcherType.safeValueOf(get(CITATION_COUNT_FETCHER_TYPE, defaultValues.getCitationCountFetcherType().name())),
                getBoolean(SHOW_USER_COMMENTS_FIELDS, defaultValues.shouldShowUserCommentsFields()),
                getDouble(ENTRY_EDITOR_PREVIEW_DIVIDER_POS, defaultValues.getPreviewWidthDividerPosition())
        );

        bindCustomList(entryEditorPreferences.getTabModels(), ENTRY_EDITOR_TABS, defaultValues.getTabModels(),
                this::storeTabConfigs, () -> getEntryEditorTabs(defaultValues));
        bindBoolean(entryEditorPreferences.shouldOpenOnNewEntryProperty(), AUTO_OPEN_FORM, defaultValues.shouldOpenOnNewEntry());
        bindBoolean(entryEditorPreferences.showSourceTabByDefaultProperty(), DEFAULT_SHOW_SOURCE, defaultValues.showSourceTabByDefault());
        bindBoolean(entryEditorPreferences.enableValidationProperty(), VALIDATE_IN_ENTRY_EDITOR, defaultValues.shouldEnableValidation());
        bindBoolean(entryEditorPreferences.allowIntegerEditionBibtexProperty(), ALLOW_INTEGER_EDITION_BIBTEX, defaultValues.shouldAllowIntegerEditionBibtex());
        bindBoolean(entryEditorPreferences.autoLinkEnabledProperty(), AUTOLINK_FILES_ENABLED, defaultValues.autoLinkFilesEnabled());
        bindObject(entryEditorPreferences.enableJournalPopupProperty(), JOURNAL_POPUP, defaultValues.shouldEnableJournalPopup(),
                EntryEditorPreferences.JournalPopupEnabled::name, EntryEditorPreferences.JournalPopupEnabled::fromString);
        bindDouble(entryEditorPreferences.previewWidthDividerPositionProperty(), ENTRY_EDITOR_PREVIEW_DIVIDER_POS, defaultValues.getPreviewWidthDividerPosition());
        bindObject(entryEditorPreferences.citationFetcherTypeProperty(), CITATION_FETCHER_TYPE, defaultValues.getCitationFetcherType(),
                CitationFetcherType::name, CitationFetcherType::safeValueOf);
        bindBoolean(entryEditorPreferences.showUserCommentsFieldsProperty(), SHOW_USER_COMMENTS_FIELDS, defaultValues.shouldShowUserCommentsFields());
        bindObject(entryEditorPreferences.citationCountFetcherTypeProperty(), CITATION_COUNT_FETCHER_TYPE, defaultValues.getCitationCountFetcherType(),
                CitationCountFetcherType::name, CitationCountFetcherType::safeValueOf);

        return entryEditorPreferences;
    }

    /// The single source of truth for the entry editor's tab list: every built-in tab's visibility flag
    /// plus the user-defined custom tabs, ordered by [#ENTRY_EDITOR_TAB_ORDER] (falling back to
    /// [EntryEditorTabModel.BuiltIn] order followed by the custom tabs).
    private List<EntryEditorTabModel> getEntryEditorTabs(EntryEditorPreferences defaults) {
        List<EntryEditorTabModel> tabModels = new ArrayList<>();

        // Always-present leading tab. Its visibility is owned by PreviewPreferences (PREVIEW_AS_TAB /
        // showPreviewAsExtraTab) — the single source the factory gates on — so the model bit is a constant
        // and is not persisted separately here.
        tabModels.add(new EntryEditorTabModel.BuiltInTab(EntryEditorTabModel.BuiltIn.PREVIEW, true));

        tabModels.addAll(List.<EntryEditorTabModel>of(
                new EntryEditorTabModel.BuiltInTab(EntryEditorTabModel.BuiltIn.ALL_FIELDS,
                        getBoolean(SHOW_ALL_FIELDS_TAB, defaults.isTabVisible(EntryEditorTabModel.BuiltIn.ALL_FIELDS))),
                new EntryEditorTabModel.BuiltInTab(EntryEditorTabModel.BuiltIn.RELATED_ARTICLES,
                        getBoolean(SHOW_RECOMMENDATIONS, defaults.isTabVisible(EntryEditorTabModel.BuiltIn.RELATED_ARTICLES))),
                new EntryEditorTabModel.BuiltInTab(EntryEditorTabModel.BuiltIn.AI_SUMMARY,
                        getBoolean(SHOW_AI_SUMMARY, defaults.isTabVisible(EntryEditorTabModel.BuiltIn.AI_SUMMARY))),
                new EntryEditorTabModel.BuiltInTab(EntryEditorTabModel.BuiltIn.AI_CHAT,
                        getBoolean(SHOW_AI_CHAT, defaults.isTabVisible(EntryEditorTabModel.BuiltIn.AI_CHAT))),
                new EntryEditorTabModel.BuiltInTab(EntryEditorTabModel.BuiltIn.LATEX_CITATIONS,
                        getBoolean(SHOW_LATEX_CITATIONS, defaults.isTabVisible(EntryEditorTabModel.BuiltIn.LATEX_CITATIONS))),
                new EntryEditorTabModel.BuiltInTab(EntryEditorTabModel.BuiltIn.FILE_ANNOTATIONS,
                        getBoolean(SHOW_FILE_ANNOTATIONS, defaults.isTabVisible(EntryEditorTabModel.BuiltIn.FILE_ANNOTATIONS))),
                new EntryEditorTabModel.BuiltInTab(EntryEditorTabModel.BuiltIn.CITATION_INFORMATION,
                        getBoolean(SHOW_SCITE_TAB, defaults.isTabVisible(EntryEditorTabModel.BuiltIn.CITATION_INFORMATION))),
                new EntryEditorTabModel.BuiltInTab(EntryEditorTabModel.BuiltIn.SOURCE,
                        getBoolean(SHOW_SOURCE_TAB, defaults.isTabVisible(EntryEditorTabModel.BuiltIn.SOURCE))),
                new EntryEditorTabModel.BuiltInTab(EntryEditorTabModel.BuiltIn.FULLTEXT_SEARCH_RESULTS,
                        getBoolean(SHOW_FULLTEXT_SEARCH_TAB, defaults.isTabVisible(EntryEditorTabModel.BuiltIn.FULLTEXT_SEARCH_RESULTS)))
        ));

        String storedCustomTabs = get(ENTRY_EDITOR_CUSTOM_TABS, "");
        if (StringUtil.isNotBlank(storedCustomTabs)) {
            try {
                tabModels.addAll(parseCustomTabs(storedCustomTabs));
            } catch (JacksonException e) {
                LOGGER.warn("Could not read the custom entry editor tabs, dropping them", e);
            }
        }

        return applyStoredTabOrder(tabModels, getStringList(ENTRY_EDITOR_TAB_ORDER));
    }

    /// Parses [#ENTRY_EDITOR_CUSTOM_TABS]: a JSON object mapping tab name to a pattern list (JSON
    /// objects keep insertion order, so the tabs' display order survives the round-trip). A list item
    /// is either a plain pattern string or `{"pattern": ..., "extract": true}` for a pattern whose
    /// fields are extracted from the Main tab; plain strings keep stores written before the extract
    /// flag existed readable.
    @VisibleForTesting
    static List<EntryEditorTabModel.CustomizedFieldsTab> parseCustomTabs(String storedCustomTabs) {
        List<EntryEditorTabModel.CustomizedFieldsTab> tabs = new ArrayList<>();
        JsonNode root = OBJECT_MAPPER.readTree(storedCustomTabs);
        for (Map.Entry<String, JsonNode> tabEntry : root.properties()) {
            List<String> fieldPatterns = new ArrayList<>();
            Set<String> extractedPatterns = new HashSet<>();
            for (JsonNode item : tabEntry.getValue().values()) {
                if (item.isObject()) {
                    String pattern = item.path("pattern").asString("");
                    if (!pattern.isEmpty()) {
                        fieldPatterns.add(pattern);
                        if (item.path("extract").asBoolean(false)) {
                            extractedPatterns.add(pattern);
                        }
                    }
                } else {
                    fieldPatterns.add(item.asString());
                }
            }
            tabs.add(new EntryEditorTabModel.CustomizedFieldsTab(tabEntry.getKey(), fieldPatterns, extractedPatterns));
        }
        return tabs;
    }

    /// Reorders `tabModels` to match `storedOrder` (see [#ENTRY_EDITOR_TAB_ORDER]). The Preview tab stays
    /// first; tabs unknown to the stored order (e.g. built-ins introduced after the order was written) keep
    /// their default relative position at the end. Tabs sharing an ID (duplicate custom-tab names in
    /// persisted data — the preferences UI prevents them, but older versions and hand-edited stores may
    /// not) are kept, consumed one per matching stored-order entry.
    @VisibleForTesting
    static List<EntryEditorTabModel> applyStoredTabOrder(List<EntryEditorTabModel> tabModels, List<String> storedOrder) {
        if (storedOrder.isEmpty()) {
            return tabModels;
        }

        SequencedMap<String, ArrayDeque<EntryEditorTabModel>> remaining = new LinkedHashMap<>();
        List<EntryEditorTabModel> ordered = new ArrayList<>();
        for (EntryEditorTabModel model : tabModels) {
            if (model.isPreview()) {
                ordered.add(model);
            } else {
                remaining.computeIfAbsent(tabOrderId(model), _ -> new ArrayDeque<>()).add(model);
            }
        }
        for (String id : storedOrder) {
            ArrayDeque<EntryEditorTabModel> models = remaining.get(id);
            if (models != null) {
                ordered.add(models.removeFirst());
                if (models.isEmpty()) {
                    remaining.remove(id);
                }
            }
        }
        remaining.values().forEach(ordered::addAll);
        return ordered;
    }

    /// Stable identifier of a tab in [#ENTRY_EDITOR_TAB_ORDER]. Custom tabs are prefixed so a custom tab
    /// named like a [EntryEditorTabModel.BuiltIn] constant cannot collide with it.
    private static String tabOrderId(EntryEditorTabModel model) {
        return switch (model) {
            case EntryEditorTabModel.BuiltInTab(
                    EntryEditorTabModel.BuiltIn type,
                    boolean _
            ) ->
                    type.name();
            case EntryEditorTabModel.CustomizedFieldsTab customTab ->
                    "custom:" + customTab.name();
        };
    }

    private void storeTabConfigs(List<EntryEditorTabModel> configs) {
        List<EntryEditorTabModel.CustomizedFieldsTab> customTabs = configs.stream()
                                                                          .filter(EntryEditorTabModel.CustomizedFieldsTab.class::isInstance)
                                                                          .map(EntryEditorTabModel.CustomizedFieldsTab.class::cast)
                                                                          .toList();
        // Keyed by name, so a duplicate tab name cannot exist in the stored format (the preferences UI
        // prevents creating duplicates; legacy duplicates merge here, last one wins). Non-extracted
        // patterns stay plain strings (see parseCustomTabs), so the store only grows where the new
        // flag is actually used.
        SequencedMap<String, List<Object>> customTabsByName = new LinkedHashMap<>();
        customTabs.forEach(tab -> customTabsByName.put(tab.name(), tab.fieldPatterns().stream()
                                                                      .<Object>map(pattern -> tab.extractedFieldPatterns().contains(pattern)
                                                                                              ? Map.of("pattern", pattern, "extract", true)
                                                                                              : pattern)
                                                                      .toList()));
        put(ENTRY_EDITOR_CUSTOM_TABS, OBJECT_MAPPER.writeValueAsString(customTabsByName));

        putStringList(ENTRY_EDITOR_TAB_ORDER, configs.stream()
                                                     .filter(config -> !config.isPreview())
                                                     .map(JabRefGuiPreferences::tabOrderId)
                                                     .toList());

        for (EntryEditorTabModel config : configs) {
            if (config instanceof EntryEditorTabModel.BuiltInTab(
                    EntryEditorTabModel.BuiltIn type,
                    boolean visible
            )) {
                switch (type) {
                    case PREVIEW -> {
                        // Preview-tab visibility is stored as showPreviewAsExtraTab in PreviewPreferences; nothing to persist here.
                    }
                    case ALL_FIELDS ->
                            putBoolean(SHOW_ALL_FIELDS_TAB, visible);
                    case RELATED_ARTICLES ->
                            putBoolean(SHOW_RECOMMENDATIONS, visible);
                    case AI_SUMMARY ->
                            putBoolean(SHOW_AI_SUMMARY, visible);
                    case AI_CHAT ->
                            putBoolean(SHOW_AI_CHAT, visible);
                    case FILE_ANNOTATIONS ->
                            putBoolean(SHOW_FILE_ANNOTATIONS, visible);
                    case LATEX_CITATIONS ->
                            putBoolean(SHOW_LATEX_CITATIONS, visible);
                    case CITATION_INFORMATION ->
                            putBoolean(SHOW_SCITE_TAB, visible);
                    case SOURCE ->
                            putBoolean(SHOW_SOURCE_TAB, visible);
                    case FULLTEXT_SEARCH_RESULTS ->
                            putBoolean(SHOW_FULLTEXT_SEARCH_TAB, visible);
                }
            }
        }
    }
    // endregion

    // region MergeDialogPreferences
    @Override
    public MergeDialogPreferences getMergeDialogPreferences() {
        if (mergeDialogPreferences != null) {
            return mergeDialogPreferences;
        }

        MergeDialogPreferences defaultValues = MergeDialogPreferences.getDefault();

        mergeDialogPreferences = new MergeDialogPreferences(
                DiffMode.parse(get(MERGE_ENTRIES_DIFF_MODE, defaultValues.getMergeDiffMode().name())),
                getBoolean(MERGE_ENTRIES_SHOULD_SHOW_DIFF, defaultValues.getMergeShouldShowDiff()),
                getBoolean(MERGE_ENTRIES_SHOULD_SHOW_UNIFIED_DIFF, defaultValues.getMergeShouldShowUnifiedDiff()),
                getBoolean(MERGE_ENTRIES_HIGHLIGHT_WORDS, defaultValues.getMergeHighlightWords()),
                getBoolean(MERGE_SHOW_ONLY_CHANGED_FIELDS, defaultValues.shouldMergeShowChangedFieldsOnly()),
                getBoolean(MERGE_APPLY_TO_ALL_ENTRIES, defaultValues.shouldMergeApplyToAllEntries()),
                DuplicateResolverDialog.DuplicateResolverResult.parse(
                        get(DUPLICATE_RESOLVER_DECISION_RESULT_ALL_ENTRIES, defaultValues.getAllEntriesDuplicateResolverDecision().name()))
        );

        bindObject(mergeDialogPreferences.mergeDiffModeProperty(), MERGE_ENTRIES_DIFF_MODE, defaultValues.getMergeDiffMode(),
                DiffMode::name, DiffMode::parse);
        bindBoolean(mergeDialogPreferences.mergeShouldShowDiffProperty(), MERGE_ENTRIES_SHOULD_SHOW_DIFF, defaultValues.getMergeShouldShowDiff());
        bindBoolean(mergeDialogPreferences.mergeShouldShowUnifiedDiffProperty(), MERGE_ENTRIES_SHOULD_SHOW_UNIFIED_DIFF, defaultValues.getMergeShouldShowUnifiedDiff());
        bindBoolean(mergeDialogPreferences.mergeHighlightWordsProperty(), MERGE_ENTRIES_HIGHLIGHT_WORDS, defaultValues.getMergeHighlightWords());
        bindBoolean(mergeDialogPreferences.mergeShowChangedFieldOnlyProperty(), MERGE_SHOW_ONLY_CHANGED_FIELDS, defaultValues.shouldMergeShowChangedFieldsOnly());
        bindBoolean(mergeDialogPreferences.mergeApplyToAllEntriesProperty(), MERGE_APPLY_TO_ALL_ENTRIES, defaultValues.shouldMergeApplyToAllEntries());
        bindObject(mergeDialogPreferences.allEntriesDuplicateResolverDecisionProperty(), DUPLICATE_RESOLVER_DECISION_RESULT_ALL_ENTRIES, defaultValues.getAllEntriesDuplicateResolverDecision(),
                DuplicateResolverDialog.DuplicateResolverResult::name, DuplicateResolverDialog.DuplicateResolverResult::parse);

        return mergeDialogPreferences;
    }
    // endregion

    // region AutoCompletePreferences
    @Override
    public AutoCompletePreferences getAutoCompletePreferences() {
        if (autoCompletePreferences != null) {
            return autoCompletePreferences;
        }

        AutoCompletePreferences defaultValues = AutoCompletePreferences.getDefault();

        autoCompletePreferences = new AutoCompletePreferences(
                getBoolean(AUTO_COMPLETE, defaultValues.shouldAutoComplete()),
                AutoCompleteFirstNameMode.parse(get(AUTOCOMPLETER_FIRSTNAME_MODE, defaultValues.getFirstNameMode().name())),
                readExclusiveFlags(defaultValues.getNameFormat(), AutoCompletePreferences.NameFormat.BOTH,
                        Map.entry(AUTOCOMPLETER_LAST_FIRST, AutoCompletePreferences.NameFormat.LAST_FIRST),
                        Map.entry(AUTOCOMPLETER_FIRST_LAST, AutoCompletePreferences.NameFormat.FIRST_LAST)),
                getFieldSequencedSet(AUTOCOMPLETER_COMPLETE_FIELDS, defaultValues.getCompleteFields()));

        bindBoolean(autoCompletePreferences.autoCompleteProperty(), AUTO_COMPLETE, defaultValues.shouldAutoComplete());
        bindObject(autoCompletePreferences.firstNameModeProperty(), AUTOCOMPLETER_FIRSTNAME_MODE, defaultValues.getFirstNameMode(),
                AutoCompleteFirstNameMode::name, AutoCompleteFirstNameMode::parse);
        // NameFormat.BOTH is the implicit value (both flags stored false); LAST_FIRST wins over FIRST_LAST on the
        // non-canonical "both true" state, per readExclusiveFlags.
        bindExclusiveFlags(autoCompletePreferences.nameFormatProperty(), defaultValues.getNameFormat(), AutoCompletePreferences.NameFormat.BOTH,
                Map.entry(AUTOCOMPLETER_LAST_FIRST, AutoCompletePreferences.NameFormat.LAST_FIRST),
                Map.entry(AUTOCOMPLETER_FIRST_LAST, AutoCompletePreferences.NameFormat.FIRST_LAST));
        bindSet(autoCompletePreferences.getCompleteFields(), AUTOCOMPLETER_COMPLETE_FIELDS, defaultValues.getCompleteFields(),
                set -> putStringList(AUTOCOMPLETER_COMPLETE_FIELDS, set.stream().map(Field::getName).collect(Collectors.toList())),
                () -> getFieldSequencedSet(AUTOCOMPLETER_COMPLETE_FIELDS, defaultValues.getCompleteFields()));

        return autoCompletePreferences;
    }
    // endregion

    // region (core) GuiPreferences
    public CoreGuiPreferences getGuiPreferences() {
        if (coreGuiPreferences != null) {
            return coreGuiPreferences;
        }

        CoreGuiPreferences defaultValues = CoreGuiPreferences.getDefault();

        coreGuiPreferences = new CoreGuiPreferences(
                getDouble(MAIN_WINDOW_POS_X, defaultValues.getPositionX()),
                getDouble(MAIN_WINDOW_POS_Y, defaultValues.getPositionY()),
                getDouble(MAIN_WINDOW_WIDTH, defaultValues.getSizeX()),
                getDouble(MAIN_WINDOW_HEIGHT, defaultValues.getSizeY()),
                getBoolean(MAIN_WINDOW_MAXIMISED, defaultValues.isWindowMaximised()),
                getDouble(MAIN_WINDOW_SIDEPANE_WIDTH, defaultValues.getHorizontalDividerPosition()),
                getDouble(MAIN_WINDOW_EDITOR_HEIGHT, defaultValues.getVerticalDividerPosition()));

        bindDouble(coreGuiPreferences.positionXProperty(), MAIN_WINDOW_POS_X, defaultValues.getPositionX());
        bindDouble(coreGuiPreferences.positionYProperty(), MAIN_WINDOW_POS_Y, defaultValues.getPositionY());
        bindDouble(coreGuiPreferences.sizeXProperty(), MAIN_WINDOW_WIDTH, defaultValues.getSizeX());
        bindDouble(coreGuiPreferences.sizeYProperty(), MAIN_WINDOW_HEIGHT, defaultValues.getSizeY());
        bindBoolean(coreGuiPreferences.windowMaximisedProperty(), MAIN_WINDOW_MAXIMISED, defaultValues.isWindowMaximised());
        bindDouble(coreGuiPreferences.horizontalDividerPositionProperty(), MAIN_WINDOW_SIDEPANE_WIDTH, defaultValues.getHorizontalDividerPosition());
        bindDouble(coreGuiPreferences.getVerticalDividerPositionProperty(), MAIN_WINDOW_EDITOR_HEIGHT, defaultValues.getVerticalDividerPosition());

        return coreGuiPreferences;
    }
    // endregion

    // region WorkspacePreferences
    @Override
    public WorkspacePreferences getWorkspacePreferences() {
        if (workspacePreferences != null) {
            return workspacePreferences;
        }

        WorkspacePreferences defaultValues = WorkspacePreferences.getDefault();

        workspacePreferences = new WorkspacePreferences(
                getLanguage(),
                getBoolean(OVERRIDE_DEFAULT_FONT_SIZE, defaultValues.shouldOverrideDefaultFontSize()),
                getInt(MAIN_FONT_SIZE, defaultValues.getMainFontSize()),
                ThemePreset.of(get(THEME, defaultValues.getTheme().getPreferenceName())),
                ThemeColorScheme.of(get(THEME_COLOR_SCHEME, defaultValues.getColorScheme().getPreferenceName())),
                asStyleSheet(get(THEME_CUSTOM, "")),
                getBoolean(OPEN_LAST_EDITED, defaultValues.shouldOpenLastEdited()),
                getBoolean(SHOW_ADVANCED_HINTS, defaultValues.shouldShowAdvancedHints()),
                getBoolean(CONFIRM_DELETE, defaultValues.shouldConfirmDelete()),
                getBoolean(CONFIRM_HIDE_TAB_BAR, defaultValues.shouldHideTabBar()),
                getBoolean(WRAP_MAIN_TABLE_TEXT, defaultValues.shouldWrapMainTableText()),
                getBoolean(SHOW_LIBRARY_TAB_ENTRY_COUNT, defaultValues.shouldShowLibraryTabEntryCount()),
                getStringList(SELECTED_SLR_CATALOGS));

        bindCustom(workspacePreferences.languageProperty(), LANGUAGE, defaultValues.getLanguage(),
                (_, oldValue, newValue) -> {
                    put(LANGUAGE, newValue.getId());
                    if (oldValue != newValue) {
                        Localization.setLanguage(newValue);
                    }
                },
                () -> workspacePreferences.languageProperty().set(getLanguage()),
                () -> workspacePreferences.languageProperty().set(defaultValues.getLanguage()));
        bindBoolean(workspacePreferences.shouldOverrideDefaultFontSizeProperty(), OVERRIDE_DEFAULT_FONT_SIZE, defaultValues.shouldOverrideDefaultFontSize());
        bindInt(workspacePreferences.mainFontSizeProperty(), MAIN_FONT_SIZE, defaultValues.getMainFontSize());
        bindObject(workspacePreferences.themeProperty(), THEME, defaultValues.getTheme(),
                ThemePreset::getPreferenceName, ThemePreset::of);
        bindObject(workspacePreferences.colorSchemeProperty(), THEME_COLOR_SCHEME, defaultValues.getColorScheme(),
                ThemeColorScheme::getPreferenceName, ThemeColorScheme::of);
        bindCustom(workspacePreferences.customThemeProperty(), THEME_CUSTOM, defaultValues.getCustomTheme(),
                (_, _, newValue) -> put(THEME_CUSTOM, newValue.map(StyleSheet::getName).orElse("")),
                () -> workspacePreferences.setCustomTheme(Optional.ofNullable(asStyleSheet(get(THEME_CUSTOM, "")))),
                () -> workspacePreferences.setCustomTheme(defaultValues.getCustomTheme()));
        bindBoolean(workspacePreferences.openLastEditedProperty(), OPEN_LAST_EDITED, defaultValues.shouldOpenLastEdited());
        bindBoolean(workspacePreferences.showAdvancedHintsProperty(), SHOW_ADVANCED_HINTS, defaultValues.shouldShowAdvancedHints());
        bindBoolean(workspacePreferences.confirmDeleteProperty(), CONFIRM_DELETE, defaultValues.shouldConfirmDelete());
        bindBoolean(workspacePreferences.hideTabBarProperty(), CONFIRM_HIDE_TAB_BAR, defaultValues.shouldHideTabBar());
        bindBoolean(workspacePreferences.wrapMainTableTextProperty(), WRAP_MAIN_TABLE_TEXT, defaultValues.shouldWrapMainTableText());
        bindBoolean(workspacePreferences.showLibraryTabEntryCountProperty(), SHOW_LIBRARY_TAB_ENTRY_COUNT, defaultValues.shouldShowLibraryTabEntryCount());
        bindCustomList(workspacePreferences.getSelectedSlrCatalogs(), SELECTED_SLR_CATALOGS, defaultValues.getSelectedSlrCatalogs(),
                boundList -> putStringList(SELECTED_SLR_CATALOGS, boundList),
                () -> getStringList(SELECTED_SLR_CATALOGS));

        return workspacePreferences;
    }

    private StyleSheet asStyleSheet(String path) {
        if (StringUtil.isBlank(path)) {
            return null;
        }
        return StyleSheet.create(path).orElse(null);
    }
    // endregion

    // region UnlinkedFilesDialogPreferences
    @Override
    public UnlinkedFilesDialogPreferences getUnlinkedFilesDialogPreferences() {
        if (unlinkedFilesDialogPreferences != null) {
            return unlinkedFilesDialogPreferences;
        }

        UnlinkedFilesDialogPreferences defaultValues = UnlinkedFilesDialogPreferences.getDefault();

        unlinkedFilesDialogPreferences = new UnlinkedFilesDialogPreferences(
                get(UNLINKED_FILES_SELECTED_EXTENSION, defaultValues.getUnlinkedFilesSelectedExtension()),
                DateRange.parse(get(UNLINKED_FILES_SELECTED_DATE_RANGE, defaultValues.getUnlinkedFilesSelectedDateRange().name())),
                ExternalFileSorter.parse(get(UNLINKED_FILES_SELECTED_SORT, defaultValues.getUnlinkedFilesSelectedSort().name()))
        );

        bindString(unlinkedFilesDialogPreferences.unlinkedFilesSelectedExtensionProperty(), UNLINKED_FILES_SELECTED_EXTENSION, defaultValues.getUnlinkedFilesSelectedExtension());
        bindObject(unlinkedFilesDialogPreferences.unlinkedFilesSelectedDateRangeProperty(), UNLINKED_FILES_SELECTED_DATE_RANGE, defaultValues.getUnlinkedFilesSelectedDateRange(),
                DateRange::name, DateRange::parse);
        bindObject(unlinkedFilesDialogPreferences.unlinkedFilesSelectedSortProperty(), UNLINKED_FILES_SELECTED_SORT, defaultValues.getUnlinkedFilesSelectedSort(),
                ExternalFileSorter::name, ExternalFileSorter::parse);

        return unlinkedFilesDialogPreferences;
    }
    // endregion

    // region SidePanePreferences
    @Override
    public SidePanePreferences getSidePanePreferences() {
        if (sidePanePreferences != null) {
            return sidePanePreferences;
        }

        SidePanePreferences defaultValues = SidePanePreferences.getDefault();

        sidePanePreferences = new SidePanePreferences(
                getVisibleSidePanes(defaultValues.visiblePanes()),
                getSidePanePreferredPositions(defaultValues),
                getInt(SELECTED_FETCHER_INDEX, defaultValues.getWebSearchFetcherSelected())
        );

        bindSet(sidePanePreferences.visiblePanes(), SIDE_PANE_VISIBLE_PANES, defaultValues.visiblePanes(),
                this::storeVisibleSidePanes,
                () -> getVisibleSidePanes(defaultValues.visiblePanes()));
        bindMap(sidePanePreferences.getPreferredPositions(), SIDE_PANE_PREFERRED_POSITIONS, defaultValues.getPreferredPositions(),
                _ -> storeSidePanePreferredPositions(sidePanePreferences.getPreferredPositions()),
                _ -> getSidePanePreferredPositions(defaultValues));
        bindInt(sidePanePreferences.webSearchFetcherSelectedProperty(), SELECTED_FETCHER_INDEX, defaultValues.getWebSearchFetcherSelected());

        return sidePanePreferences;
    }

    private Set<SidePaneType> getVisibleSidePanes(Set<SidePaneType> defaults) {
        Set<SidePaneType> visiblePanes = new HashSet<>();
        if (getBoolean(WEB_SEARCH_VISIBLE, defaults.contains(SidePaneType.WEB_SEARCH))) {
            visiblePanes.add(SidePaneType.WEB_SEARCH);
        }
        if (getBoolean(GROUP_SIDEPANE_VISIBLE, defaults.contains(SidePaneType.GROUPS))) {
            visiblePanes.add(SidePaneType.GROUPS);
        }
        if (getBoolean(OO_SHOW_PANEL, defaults.contains(SidePaneType.OPEN_OFFICE))) {
            visiblePanes.add(SidePaneType.OPEN_OFFICE);
        }
        return visiblePanes;
    }

    private void storeVisibleSidePanes(Set<SidePaneType> visiblePanes) {
        putBoolean(WEB_SEARCH_VISIBLE, visiblePanes.contains(SidePaneType.WEB_SEARCH));
        putBoolean(GROUP_SIDEPANE_VISIBLE, visiblePanes.contains(SidePaneType.GROUPS));
        putBoolean(OO_SHOW_PANEL, visiblePanes.contains(SidePaneType.OPEN_OFFICE));
    }

    private Map<SidePaneType, Integer> getSidePanePreferredPositions(SidePanePreferences defaults) {
        // If either one is missing the preferences are corrupt or empty, thus fall back to default
        if (!hasKey(SIDE_PANE_COMPONENT_NAMES) || !hasKey(SIDE_PANE_COMPONENT_PREFERRED_POSITIONS)) {
            LOGGER.debug("SidePane preferred positions corrupt or empty, falling back to default");
            return defaults.getPreferredPositions();
        }

        Map<SidePaneType, Integer> preferredPositions = new HashMap<>();

        List<String> componentNames = getStringList(SIDE_PANE_COMPONENT_NAMES);
        List<String> componentPositions = getStringList(SIDE_PANE_COMPONENT_PREFERRED_POSITIONS);

        for (int i = 0; i < componentNames.size(); ++i) {
            String name = componentNames.get(i);
            try {
                SidePaneType type = Enum.valueOf(SidePaneType.class, name);
                preferredPositions.put(type, Integer.parseInt(componentPositions.get(i)));
            } catch (NumberFormatException e) {
                LOGGER.debug("Invalid number format for side pane component '{}'", name, e);
            } catch (IllegalArgumentException e) {
                LOGGER.debug("Following component is not a side pane: '{}'", name, e);
            }
        }

        return preferredPositions;
    }

    private void storeSidePanePreferredPositions(Map<SidePaneType, Integer> preferredPositions) {
        // Split the map into a pair of parallel String lists suitable for storage
        List<String> names = preferredPositions.keySet().stream()
                                               .map(Enum::toString)
                                               .collect(Collectors.toList());

        List<String> positions = preferredPositions.values().stream()
                                                   .map(integer -> Integer.toString(integer))
                                                   .collect(Collectors.toList());

        putStringList(SIDE_PANE_COMPONENT_NAMES, names);
        putStringList(SIDE_PANE_COMPONENT_PREFERRED_POSITIONS, positions);
    }
    // endregion

    // region ExternalApplicationsPreferences
    @Override
    public ExternalApplicationsPreferences getExternalApplicationsPreferences() {
        if (externalApplicationsPreferences != null) {
            return externalApplicationsPreferences;
        }

        ExternalApplicationsPreferences defaultValues = ExternalApplicationsPreferences.getDefault();

        externalApplicationsPreferences = new ExternalApplicationsPreferences(
                get(EMAIL_SUBJECT, defaultValues.getEmailSubject()),
                getBoolean(OPEN_FOLDERS_OF_ATTACHED_FILES, defaultValues.shouldAutoOpenEmailAttachmentsFolder()),
                ExternalFileTypes.fromString(get(EXTERNAL_FILE_TYPES, ExternalFileTypes.toStringList(defaultValues.getExternalFileTypes()))),
                !getBoolean(USE_DEFAULT_CONSOLE_APPLICATION, !defaultValues.useCustomTerminal()), // mind the !
                getCommandArguments(this, CONSOLE_COMMAND_ARGUMENTS, CONSOLE_COMMAND, defaultValues.getCustomTerminalCommand()),
                !getBoolean(USE_DEFAULT_FILE_BROWSER_APPLICATION, !defaultValues.useCustomFileBrowser()), // mind the !
                getCommandArguments(this, FILE_BROWSER_COMMAND_ARGUMENTS, FILE_BROWSER_COMMAND, defaultValues.getCustomFileBrowserCommand()),
                get(KINDLE_EMAIL, defaultValues.getKindleEmail())
        );

        bindString(externalApplicationsPreferences.eMailSubjectProperty(), EMAIL_SUBJECT, defaultValues.getEmailSubject());
        bindBoolean(externalApplicationsPreferences.autoOpenEmailAttachmentsFolderProperty(), OPEN_FOLDERS_OF_ATTACHED_FILES, defaultValues.shouldAutoOpenEmailAttachmentsFolder());
        bindBooleanInverted(externalApplicationsPreferences.useCustomTerminalProperty(), USE_DEFAULT_CONSOLE_APPLICATION, defaultValues.useCustomTerminal());
        bindCustom(externalApplicationsPreferences.customTerminalCommandProperty(), CONSOLE_COMMAND_ARGUMENTS, defaultValues.getCustomTerminalCommand(),
                (_, _, value) -> putStringList(CONSOLE_COMMAND_ARGUMENTS, value),
                () -> externalApplicationsPreferences.setCustomTerminalCommand(getCommandArguments(this, CONSOLE_COMMAND_ARGUMENTS, CONSOLE_COMMAND, defaultValues.getCustomTerminalCommand())),
                () -> externalApplicationsPreferences.setCustomTerminalCommand(defaultValues.getCustomTerminalCommand()));
        bindBooleanInverted(externalApplicationsPreferences.useCustomFileBrowserProperty(), USE_DEFAULT_FILE_BROWSER_APPLICATION, defaultValues.useCustomFileBrowser());
        bindCustom(externalApplicationsPreferences.customFileBrowserCommandProperty(), FILE_BROWSER_COMMAND_ARGUMENTS, defaultValues.getCustomFileBrowserCommand(),
                (_, _, value) -> putStringList(FILE_BROWSER_COMMAND_ARGUMENTS, value),
                () -> externalApplicationsPreferences.setCustomFileBrowserCommand(getCommandArguments(this, FILE_BROWSER_COMMAND_ARGUMENTS, FILE_BROWSER_COMMAND, defaultValues.getCustomFileBrowserCommand())),
                () -> externalApplicationsPreferences.setCustomFileBrowserCommand(defaultValues.getCustomFileBrowserCommand()));
        bindString(externalApplicationsPreferences.kindleEmailProperty(), KINDLE_EMAIL, defaultValues.getKindleEmail());
        bindSet(externalApplicationsPreferences.getExternalFileTypes(), EXTERNAL_FILE_TYPES, defaultValues.getExternalFileTypes(),
                set -> put(EXTERNAL_FILE_TYPES, ExternalFileTypes.toStringList(set)),
                () -> ExternalFileTypes.fromString(get(EXTERNAL_FILE_TYPES, ExternalFileTypes.toStringList(defaultValues.getExternalFileTypes()))));

        return externalApplicationsPreferences;
    }

    @VisibleForTesting
    static List<String> getCommandArguments(JabRefCliPreferences preferences, String key, String legacyKey, List<String> defaultArguments) {
        if (preferences.hasKey(key)) {
            return preferences.getStringList(key);
        }

        if (!preferences.hasKey(legacyKey)) {
            return defaultArguments;
        }

        List<String> arguments = migrateLegacyCommand(preferences.get(legacyKey, ""), defaultArguments);
        if (!arguments.isEmpty()) {
            preferences.putStringList(key, arguments);
        }
        return arguments;
    }

    @VisibleForTesting
    static List<String> migrateLegacyCommand(String command, List<String> defaultArguments) {
        if (!defaultArguments.isEmpty() && LEGACY_WINDOWS_CONSOLE_COMMAND.equals(command)) {
            return defaultArguments;
        }
        return CommandLineParser.splitLegacyCommandLine(command);
    }
    // endregion

    // region GroupsPreferences
    public GroupsPreferences getGroupsPreferences() {
        if (groupsPreferences != null) {
            return groupsPreferences;
        }

        GroupsPreferences defaultValues = GroupsPreferences.getDefault();

        groupsPreferences = new GroupsPreferences(
                getBoolean(GROUP_VIEW_INTERSECTION, defaultValues.groupViewModeProperty().contains(GroupViewMode.INTERSECTION)),
                getBoolean(GROUP_VIEW_FILTER, defaultValues.groupViewModeProperty().contains(GroupViewMode.FILTER)),
                getBoolean(GROUP_VIEW_INVERT, defaultValues.groupViewModeProperty().contains(GroupViewMode.INVERT)),
                getBoolean(AUTO_ASSIGN_GROUP, defaultValues.shouldAutoAssignGroup()),
                getBoolean(DISPLAY_GROUP_COUNT, defaultValues.shouldDisplayGroupCount()),
                getBoolean(AUTO_INCLUDE_SELECTED_ENTRIES, defaultValues.shouldAutoIncludeSelectedEntries()),
                GroupHierarchyType.safeValueOf(get(DEFAULT_HIERARCHICAL_CONTEXT, defaultValues.getDefaultHierarchicalContext().name())),
                getBoolean(GROUP_SHOW_AI_CHAT, defaultValues.showAiChatButton())
        );

        bindSet(groupsPreferences.groupViewModeProperty(), GROUP_VIEW_MODE, defaultValues.groupViewModeProperty(),
                this::storeGroupViewModes,
                () -> getGroupViewModes(defaultValues));
        bindBoolean(groupsPreferences.autoAssignGroupProperty(), AUTO_ASSIGN_GROUP, defaultValues.shouldAutoAssignGroup());
        bindBoolean(groupsPreferences.displayGroupCountProperty(), DISPLAY_GROUP_COUNT, defaultValues.shouldDisplayGroupCount());
        bindBoolean(groupsPreferences.autoIncludeSelectedEntriesProperty(), AUTO_INCLUDE_SELECTED_ENTRIES, defaultValues.shouldAutoIncludeSelectedEntries());
        bindObject(groupsPreferences.defaultHierarchicalContextProperty(), DEFAULT_HIERARCHICAL_CONTEXT, defaultValues.getDefaultHierarchicalContext(),
                GroupHierarchyType::name, GroupHierarchyType::safeValueOf);
        bindBoolean(groupsPreferences.showAiChatButtonProperty(), GROUP_SHOW_AI_CHAT, defaultValues.showAiChatButton());

        return groupsPreferences;
    }

    private Set<GroupViewMode> getGroupViewModes(GroupsPreferences defaults) {
        Set<GroupViewMode> modes = EnumSet.noneOf(GroupViewMode.class);
        if (getBoolean(GROUP_VIEW_INTERSECTION, defaults.groupViewModeProperty().contains(GroupViewMode.INTERSECTION))) {
            modes.add(GroupViewMode.INTERSECTION);
        }
        if (getBoolean(GROUP_VIEW_FILTER, defaults.groupViewModeProperty().contains(GroupViewMode.FILTER))) {
            modes.add(GroupViewMode.FILTER);
        }
        if (getBoolean(GROUP_VIEW_INVERT, defaults.groupViewModeProperty().contains(GroupViewMode.INVERT))) {
            modes.add(GroupViewMode.INVERT);
        }
        return modes;
    }

    private void storeGroupViewModes(Set<GroupViewMode> modes) {
        putBoolean(GROUP_VIEW_INTERSECTION, modes.contains(GroupViewMode.INTERSECTION));
        putBoolean(GROUP_VIEW_FILTER, modes.contains(GroupViewMode.FILTER));
        putBoolean(GROUP_VIEW_INVERT, modes.contains(GroupViewMode.INVERT));
    }
    // endregion

    // region SpecialFieldsPreferences
    public SpecialFieldsPreferences getSpecialFieldsPreferences() {
        if (specialFieldsPreferences != null) {
            return specialFieldsPreferences;
        }

        SpecialFieldsPreferences defaultValues = SpecialFieldsPreferences.getDefault();

        specialFieldsPreferences = new SpecialFieldsPreferences(
                getBoolean(SPECIALFIELDSENABLED, defaultValues.isSpecialFieldsEnabled())
        );

        bindBoolean(specialFieldsPreferences.specialFieldsEnabledProperty(), SPECIALFIELDSENABLED, defaultValues.isSpecialFieldsEnabled());

        return specialFieldsPreferences;
    }
    // endregion

    // region PreviewPreferences
    public PreviewPreferences getPreviewPreferences() {
        if (previewPreferences != null) {
            return previewPreferences;
        }

        // The layout cycle's default (and thus reset target) is the styled default; it needs the injected repositories.
        PreviewPreferences defaultValues = PreviewPreferences.getDefaultWithStyles(
                getLayoutFormatterPreferences(),
                Injector.instantiateModelOrService(JournalAbbreviationRepository.class),
                Injector.instantiateModelOrService(BibEntryTypesManager.class));

        // Mutable lists required
        List<CustomizedPreviewStyle> customizedLayouts = getCustomizedPreviewStyle(defaultValues.getCustomizedPreviewStyles());
        List<PreviewLayout> layouts = getPreviewLayouts(getStringList(PREVIEW_CYCLE), customizedLayouts);
        if (layouts.isEmpty()) {
            layouts = new ArrayList<>(defaultValues.getLayoutCycle());
        }

        List<Path> bstPaths;
        if (hasKey(PREVIEW_BST_LAYOUT_PATHS)) {
            bstPaths = getStringList(PREVIEW_BST_LAYOUT_PATHS).stream().map(Path::of).collect(Collectors.toList());
        } else {
            bstPaths = new ArrayList<>(defaultValues.getBstPreviewLayoutPaths());
        }

        this.previewPreferences = new PreviewPreferences(
                layouts,
                getPreviewCyclePosition(layouts, getInt(PREVIEW_CYCLE_POS, defaultValues.getLayoutCyclePosition())),
                customizedLayouts,
                getBoolean(PREVIEW_AS_TAB, defaultValues.shouldShowPreviewAsExtraTab()),
                getBoolean(PREVIEW_IN_ENTRY_TABLE_TOOLTIP, defaultValues.shouldShowPreviewEntryTableTooltip()),
                Math.clamp(getInt(ENTRY_TABLE_TOOLTIP_DURATION, defaultValues.getTooltipDuration()), 0, 300),
                bstPaths,
                getBoolean(PREVIEW_COVER_IMAGE_DOWNLOAD, defaultValues.shouldDownloadCovers())
        );

        // Registered before layoutCyclePosition, so its import runs first and the position can be clamped against the loaded cycle.
        bindCustomList(previewPreferences.getLayoutCycle(), PREVIEW_CYCLE, defaultValues.getLayoutCycle(),
                boundList -> putStringList(PREVIEW_CYCLE, previewLayoutsToStrings(boundList)),
                () -> {
                    List<PreviewLayout> stored = getPreviewLayouts(getStringList(PREVIEW_CYCLE), getCustomizedPreviewStyle(defaultValues.getCustomizedPreviewStyles()));
                    return stored.isEmpty() ? defaultValues.getLayoutCycle() : stored;
                });
        // layoutCyclePosition is clamped to the current cycle on load, so it needs a custom binding.
        bindCustom(previewPreferences.layoutCyclePositionProperty(), PREVIEW_CYCLE_POS, defaultValues.getLayoutCyclePosition(),
                (_, _, newValue) -> putInt(PREVIEW_CYCLE_POS, newValue.intValue()),
                () -> previewPreferences.layoutCyclePositionProperty().set(getPreviewCyclePosition(previewPreferences.getLayoutCycle(), defaultValues.getLayoutCyclePosition())),
                () -> previewPreferences.layoutCyclePositionProperty().set(defaultValues.getLayoutCyclePosition()));

        bindCustomList(previewPreferences.getCustomizedPreviewStyles(), PREVIEW_STYLE_CUSTOMIZED_ID, defaultValues.getCustomizedPreviewStyles(),
                this::storeCustomizedPreviewStyle,
                () -> getCustomizedPreviewStyle(defaultValues.getCustomizedPreviewStyles()));
        bindBoolean(previewPreferences.showPreviewAsExtraTabProperty(), PREVIEW_AS_TAB, defaultValues.shouldShowPreviewAsExtraTab());
        bindBoolean(previewPreferences.showPreviewEntryTableTooltip(), PREVIEW_IN_ENTRY_TABLE_TOOLTIP, defaultValues.shouldShowPreviewEntryTableTooltip());
        bindInt(previewPreferences.tooltipDurationProperty(), ENTRY_TABLE_TOOLTIP_DURATION, defaultValues.getTooltipDuration());
        bindCustomList(previewPreferences.getBstPreviewLayoutPaths(), PREVIEW_BST_LAYOUT_PATHS, defaultValues.getBstPreviewLayoutPaths(),
                this::storeBstPaths,
                () -> hasKey(PREVIEW_BST_LAYOUT_PATHS)
                      ? getStringList(PREVIEW_BST_LAYOUT_PATHS).stream().map(Path::of).toList()
                      : defaultValues.getBstPreviewLayoutPaths());
        bindBoolean(previewPreferences.shouldDownloadCoversProperty(), PREVIEW_COVER_IMAGE_DOWNLOAD, defaultValues.shouldDownloadCovers());

        return this.previewPreferences;
    }

    private void storeBstPaths(List<Path> bstPaths) {
        putStringList(PREVIEW_BST_LAYOUT_PATHS, bstPaths.stream().map(Path::toAbsolutePath).map(Path::toString).toList());
    }

    private List<PreviewLayout> getPreviewLayouts(List<String> cycle, List<CustomizedPreviewStyle> customizedLayouts) {
        // For backwards compatibility always add at least the default preview to the cycle
        if (cycle.isEmpty()) {
            if (customizedLayouts.isEmpty()) {
                customizedLayouts.add(PreviewPreferences.DEFAULT_STYLE);
                cycle.add(PreviewPreferences.DEFAULT_STYLE.id());
            } else {
                cycle.add(customizedLayouts.getFirst().id());
            }
            cycle.add(CSLStyleLoader.DEFAULT_STYLE);
        }

        return cycle.stream()
                    .map(layout -> PreviewLayout.of(layout, customizedLayouts,
                            getStringList(PREVIEW_BST_LAYOUT_PATHS).stream().map(Path::of).toList(),
                            getLayoutFormatterPreferences(),
                            Injector.instantiateModelOrService(JournalAbbreviationRepository.class),
                            Injector.instantiateModelOrService(BibEntryTypesManager.class)))
                    .flatMap(Optional::stream)
                    .collect(Collectors.toList());
    }

    private List<String> previewLayoutsToStrings(List<PreviewLayout> previewList) {
        return previewList.stream()
                          .map(layout -> switch (layout) {
                              case CitationStylePreviewLayout csl ->
                                      csl.getFilePath();
                              case TextBasedPreviewLayout text ->
                                      text.getId();
                              case BstPreviewLayout bst ->
                                      bst.getName();
                          }).toList();
    }

    private int getPreviewCyclePosition(List<PreviewLayout> layouts, int defaultPosition) {
        int storedCyclePos = getInt(PREVIEW_CYCLE_POS, defaultPosition);
        if (storedCyclePos < layouts.size()) {
            return storedCyclePos;
        } else {
            return 0; // fallback if stored position is no longer valid
        }
    }

    public List<CustomizedPreviewStyle> getCustomizedPreviewStyle(List<CustomizedPreviewStyle> defaults) {
        List<CustomizedPreviewStyle> result = new ArrayList<>();
        for (int i = 0; hasKey(PREVIEW_STYLE_CUSTOMIZED_ID + i); i++) {
            result.add(new CustomizedPreviewStyle(
                    get(PREVIEW_STYLE_CUSTOMIZED_ID + i, ""),
                    get(PREVIEW_STYLE_CUSTOMIZED_NAME + i, ""),
                    get(PREVIEW_STYLE_CUSTOMIZED_TEXT + i, "").replace("__NEWLINE__", "\n")));
        }
        return result.isEmpty() ? defaults : result;
    }

    public void storeCustomizedPreviewStyle(List<CustomizedPreviewStyle> layouts) {
        if (layouts.isEmpty()) {
            purgeSeries(PREVIEW_STYLE_CUSTOMIZED_ID, 0);
            purgeSeries(PREVIEW_STYLE_CUSTOMIZED_NAME, 0);
            purgeSeries(PREVIEW_STYLE_CUSTOMIZED_TEXT, 0);
        } else {
            for (int i = 0; i < layouts.size(); i++) {
                // On store, we must replace \n with __NEWLINE__ to correctly store text
                CustomizedPreviewStyle layout = layouts.get(i);
                put(PREVIEW_STYLE_CUSTOMIZED_ID + i, layout.id());
                put(PREVIEW_STYLE_CUSTOMIZED_NAME + i, layout.name());
                put(PREVIEW_STYLE_CUSTOMIZED_TEXT + i, layout.text().replace("\n", "__NEWLINE__"));
            }
            purgeSeries(PREVIEW_STYLE_CUSTOMIZED_ID, layouts.size());
            purgeSeries(PREVIEW_STYLE_CUSTOMIZED_NAME, layouts.size());
            purgeSeries(PREVIEW_STYLE_CUSTOMIZED_TEXT, layouts.size());
        }
    }
    // endregion

    // region NameDisplayPreferences
    @Override
    public NameDisplayPreferences getNameDisplayPreferences() {
        if (nameDisplayPreferences != null) {
            return nameDisplayPreferences;
        }

        NameDisplayPreferences defaultValues = NameDisplayPreferences.getDefault();

        nameDisplayPreferences = new NameDisplayPreferences(
                readExclusiveFlags(defaultValues.getDisplayStyle(), NameDisplayPreferences.DisplayStyle.LASTNAME_FIRSTNAME,
                        Map.entry(NAMES_NATBIB, NameDisplayPreferences.DisplayStyle.NATBIB),
                        Map.entry(NAMES_AS_IS, NameDisplayPreferences.DisplayStyle.AS_IS),
                        Map.entry(NAMES_FIRST_LAST, NameDisplayPreferences.DisplayStyle.FIRSTNAME_LASTNAME)),
                readExclusiveFlags(defaultValues.getAbbreviationStyle(), NameDisplayPreferences.AbbreviationStyle.NONE,
                        Map.entry(ABBR_AUTHOR_NAMES, NameDisplayPreferences.AbbreviationStyle.FULL),
                        Map.entry(NAMES_LAST_ONLY, NameDisplayPreferences.AbbreviationStyle.LASTNAME_ONLY)));

        // displayStyle: LASTNAME_FIRSTNAME is the implicit value (all flags stored false).
        bindExclusiveFlags(nameDisplayPreferences.displayStyleProperty(), defaultValues.getDisplayStyle(), NameDisplayPreferences.DisplayStyle.LASTNAME_FIRSTNAME,
                Map.entry(NAMES_NATBIB, NameDisplayPreferences.DisplayStyle.NATBIB),
                Map.entry(NAMES_AS_IS, NameDisplayPreferences.DisplayStyle.AS_IS),
                Map.entry(NAMES_FIRST_LAST, NameDisplayPreferences.DisplayStyle.FIRSTNAME_LASTNAME));
        // abbreviationStyle: NONE is the implicit value (all flags stored false).
        bindExclusiveFlags(nameDisplayPreferences.abbreviationStyleProperty(), defaultValues.getAbbreviationStyle(), NameDisplayPreferences.AbbreviationStyle.NONE,
                Map.entry(ABBR_AUTHOR_NAMES, NameDisplayPreferences.AbbreviationStyle.FULL),
                Map.entry(NAMES_LAST_ONLY, NameDisplayPreferences.AbbreviationStyle.LASTNAME_ONLY));

        return nameDisplayPreferences;
    }
    // endregion

    // region MainTablePreferences
    public MainTablePreferences getMainTablePreferences() {
        if (mainTablePreferences != null) {
            return mainTablePreferences;
        }

        MainTablePreferences defaultValues = MainTablePreferences.getDefault();

        mainTablePreferences = new MainTablePreferences(
                getMainTableColumnPreferences(),
                getBoolean(AUTO_RESIZE_MODE, defaultValues.getResizeColumnsToFit()),
                getBoolean(EXTRA_FILE_COLUMNS, defaultValues.getExtraFileColumnsEnabled())
        );

        bindBoolean(mainTablePreferences.resizeColumnsToFitProperty(), AUTO_RESIZE_MODE, defaultValues.getResizeColumnsToFit());
        bindBoolean(mainTablePreferences.extraFileColumnsEnabledProperty(), EXTRA_FILE_COLUMNS, defaultValues.getExtraFileColumnsEnabled());

        return mainTablePreferences;
    }

    public ColumnPreferences getMainTableColumnPreferences() {
        if (mainTableColumnPreferences != null) {
            return mainTableColumnPreferences;
        }

        ColumnPreferences defaultValues = ColumnPreferences.getDefault();

        List<MainTableColumnModel> columns = getColumns(COLUMN_NAMES, COLUMN_WIDTHS, COLUMN_SORT_TYPES, ColumnPreferences.DEFAULT_COLUMN_WIDTH);
        List<MainTableColumnModel> columnSortOrder = getColumnSortOrder(COLUMN_SORT_ORDER, columns);
        mainTableColumnPreferences = new ColumnPreferences(
                columns.isEmpty() ? defaultValues.getColumns() : columns,
                columnSortOrder.isEmpty() ? defaultValues.getColumnSortOrder() : columnSortOrder
        );

        // The columns list is persisted across COLUMN_NAMES/COLUMN_WIDTHS/COLUMN_SORT_TYPES.
        bindColumnPreferences(mainTableColumnPreferences, MAIN_TABLE_COLUMNS, COLUMN_NAMES, COLUMN_WIDTHS, COLUMN_SORT_TYPES, COLUMN_SORT_ORDER,
                columnPreferences -> {
                    putStringList(COLUMN_NAMES, getColumnNamesAsStringList(columnPreferences));
                    putStringList(COLUMN_WIDTHS, getColumnWidthsAsStringList(columnPreferences));
                    putStringList(COLUMN_SORT_TYPES, getColumnSortTypesAsStringList(columnPreferences));
                });

        return mainTableColumnPreferences;
    }
    // endregion

    // region SearchDialogColumnPreferences
    public ColumnPreferences getSearchDialogColumnPreferences() {
        if (searchDialogColumnPreferences != null) {
            return searchDialogColumnPreferences;
        }

        ColumnPreferences defaultValues = ColumnPreferences.getDefault();

        List<MainTableColumnModel> columns = getColumns(COLUMN_NAMES, SEARCH_DIALOG_COLUMN_WIDTHS, SEARCH_DIALOG_COLUMN_SORT_TYPES, ColumnPreferences.DEFAULT_COLUMN_WIDTH);
        List<MainTableColumnModel> columnSortOrder = getColumnSortOrder(SEARCH_DIALOG_COLUMN_SORT_ORDER, columns);
        searchDialogColumnPreferences = new ColumnPreferences(
                columns.isEmpty() ? defaultValues.getColumns() : columns,
                columnSortOrder.isEmpty() ? defaultValues.getColumnSortOrder() : columnSortOrder
        );

        // Column names are shared with the main table (COLUMN_NAMES) and owned there, so only widths and sort types are persisted here.
        bindColumnPreferences(searchDialogColumnPreferences, SEARCH_DIALOG_COLUMNS, COLUMN_NAMES, SEARCH_DIALOG_COLUMN_WIDTHS, SEARCH_DIALOG_COLUMN_SORT_TYPES, SEARCH_DIALOG_COLUMN_SORT_ORDER,
                columnPreferences -> {
                    putStringList(SEARCH_DIALOG_COLUMN_WIDTHS, getColumnWidthsAsStringList(columnPreferences));
                    putStringList(SEARCH_DIALOG_COLUMN_SORT_TYPES, getColumnSortTypesAsStringList(columnPreferences));
                });

        return searchDialogColumnPreferences;
    }

    private void bindColumnPreferences(ColumnPreferences columnPreferences,
                                       String columnsReportKey,
                                       String namesKey,
                                       String widthsKey,
                                       String sortTypesKey,
                                       String sortOrderKey,
                                       Consumer<ColumnPreferences> persistColumns) {
        ColumnPreferences defaultValues = ColumnPreferences.getDefault();

        bindCustomList(columnPreferences.getColumns(), columnsReportKey, defaultValues.getColumns(),
                _ -> persistColumns.accept(columnPreferences),
                () -> {
                    List<MainTableColumnModel> stored = getColumns(namesKey, widthsKey, sortTypesKey, ColumnPreferences.DEFAULT_COLUMN_WIDTH);
                    return stored.isEmpty() ? defaultValues.getColumns() : stored;
                });
        bindCustomList(columnPreferences.getColumnSortOrder(), sortOrderKey, defaultValues.getColumnSortOrder(),
                _ -> putStringList(sortOrderKey, getColumnSortOrderAsStringList(columnPreferences)),
                () -> {
                    List<MainTableColumnModel> stored = getColumnSortOrder(sortOrderKey, columnPreferences.getColumns());
                    return stored.isEmpty() ? defaultValues.getColumnSortOrder() : stored;
                });
    }
    // endregion

    // region generic column handling
    @SuppressWarnings("SameParameterValue")
    private List<MainTableColumnModel> getColumns(String columnNamesList, String columnWidthList, String sortTypeList, double defaultWidth) {
        List<String> columnNames = getStringList(columnNamesList);
        List<Double> columnWidths = getStringList(columnWidthList)
                .stream()
                .map(string -> {
                    try {
                        return Double.parseDouble(string);
                    } catch (NumberFormatException e) {
                        LOGGER.error("Exception while parsing column widths. Choosing default.", e);
                        return defaultWidth;
                    }
                }).toList();

        List<TableColumn.SortType> columnSortTypes = getStringList(sortTypeList)
                .stream()
                .map(sortType -> {
                    // TableColumn.SortType is a JavaFX enum and has no safe parser; fall back to
                    // ASCENDING on unknown/corrupted values so recovery operations (reset/import) do not fail.
                    try {
                        return TableColumn.SortType.valueOf(sortType);
                    } catch (IllegalArgumentException _) {
                        return TableColumn.SortType.ASCENDING;
                    }
                }).toList();

        List<MainTableColumnModel> columns = new ArrayList<>();
        for (int i = 0; i < columnNames.size(); i++) {
            MainTableColumnModel columnModel = MainTableColumnModel.parse(columnNames.get(i));

            if (i < columnWidths.size()) {
                columnModel.widthProperty().setValue(columnWidths.get(i));
            }

            if (i < columnSortTypes.size()) {
                columnModel.sortTypeProperty().setValue(columnSortTypes.get(i));
            }

            columns.add(columnModel);
        }
        return columns;
    }

    private List<MainTableColumnModel> getColumnSortOrder(String sortOrderList, List<MainTableColumnModel> tableColumns) {
        List<MainTableColumnModel> columnsOrdered = new ArrayList<>();
        getStringList(sortOrderList).forEach(columnName -> tableColumns.stream().filter(column -> column.getName().equals(columnName))
                                                                       .findFirst()
                                                                       .ifPresent(columnsOrdered::add));

        return columnsOrdered;
    }

    private static List<String> getColumnNamesAsStringList(ColumnPreferences columnPreferences) {
        return columnPreferences.getColumns().stream()
                                .map(MainTableColumnModel::getName)
                                .toList();
    }

    private static List<String> getColumnWidthsAsStringList(ColumnPreferences columnPreferences) {
        return columnPreferences.getColumns().stream()
                                .map(column -> column.widthProperty().getValue().toString())
                                .toList();
    }

    private static List<String> getColumnSortTypesAsStringList(ColumnPreferences columnPreferences) {
        return columnPreferences.getColumns().stream()
                                .map(column -> column.sortTypeProperty().getValue().toString())
                                .toList();
    }

    private static List<String> getColumnSortOrderAsStringList(ColumnPreferences columnPreferences) {
        return columnPreferences.getColumnSortOrder().stream()
                                .map(MainTableColumnModel::getName)
                                .collect(Collectors.toList());
    }
    // endregion

    // region NewEntryPreferences
    @Override
    public NewEntryPreferences getNewEntryPreferences() {
        if (newEntryPreferences != null) {
            return newEntryPreferences;
        }

        NewEntryPreferences defaultValues = NewEntryPreferences.getDefault();

        newEntryPreferences = new NewEntryPreferences(
                readNewEntryApproach(defaultValues.getLatestApproach()),
                getBoolean(CREATE_ENTRY_EXPAND_RECOMMENDED, defaultValues.getTypesRecommendedExpanded()),
                getBoolean(CREATE_ENTRY_EXPAND_OTHER, defaultValues.getTypesOtherExpanded()),
                getBoolean(CREATE_ENTRY_EXPAND_CUSTOM, defaultValues.getTypesCustomExpanded()),
                parseNewEntryImmediateType(get(CREATE_ENTRY_IMMEDIATE_TYPE, defaultValues.getLatestImmediateType().getDisplayName())),
                getBoolean(CREATE_ENTRY_ID_LOOKUP_GUESSING, defaultValues.getIdLookupGuessing()),
                get(CREATE_ENTRY_ID_FETCHER_NAME, defaultValues.getLatestIdFetcher()),
                get(CREATE_ENTRY_INTERPRET_PARSER_NAME, defaultValues.getLatestInterpretParser())
        );

        // latestApproach is persisted as the index into NewEntryDialogTab.values(), so it needs a custom binding.
        bindCustom(newEntryPreferences.latestApproachProperty(), CREATE_ENTRY_APPROACH, defaultValues.getLatestApproach(),
                (_, _, newValue) -> putInt(CREATE_ENTRY_APPROACH, List.of(NewEntryDialogTab.values()).indexOf(newValue)),
                () -> newEntryPreferences.latestApproachProperty().set(readNewEntryApproach(defaultValues.getLatestApproach())),
                () -> newEntryPreferences.latestApproachProperty().set(defaultValues.getLatestApproach()));
        bindBoolean(newEntryPreferences.typesRecommendedExpandedProperty(), CREATE_ENTRY_EXPAND_RECOMMENDED, defaultValues.getTypesRecommendedExpanded());
        bindBoolean(newEntryPreferences.typesOtherExpandedProperty(), CREATE_ENTRY_EXPAND_OTHER, defaultValues.getTypesOtherExpanded());
        bindBoolean(newEntryPreferences.typesCustomExpandedProperty(), CREATE_ENTRY_EXPAND_CUSTOM, defaultValues.getTypesCustomExpanded());
        // latestImmediateType is persisted by its display name.
        bindObject(newEntryPreferences.latestImmediateTypeProperty(), CREATE_ENTRY_IMMEDIATE_TYPE, defaultValues.getLatestImmediateType(),
                EntryType::getDisplayName, this::parseNewEntryImmediateType);
        bindBoolean(newEntryPreferences.idLookupGuessingProperty(), CREATE_ENTRY_ID_LOOKUP_GUESSING, defaultValues.getIdLookupGuessing());
        bindString(newEntryPreferences.latestIdFetcherProperty(), CREATE_ENTRY_ID_FETCHER_NAME, defaultValues.getLatestIdFetcher());
        bindString(newEntryPreferences.latestInterpretParserProperty(), CREATE_ENTRY_INTERPRET_PARSER_NAME, defaultValues.getLatestInterpretParser());

        return newEntryPreferences;
    }

    private NewEntryDialogTab readNewEntryApproach(NewEntryDialogTab defaultValue) {
        int approachIndex = getInt(CREATE_ENTRY_APPROACH, List.of(NewEntryDialogTab.values()).indexOf(defaultValue));
        return NewEntryDialogTab.values().length > approachIndex
               ? NewEntryDialogTab.values()[approachIndex]
               : NewEntryDialogTab.values()[0];
    }

    /// Resolves a [StandardEntryType] from its display name, falling back to [StandardEntryType#Article].
    private EntryType parseNewEntryImmediateType(String displayName) {
        for (StandardEntryType type : StandardEntryType.values()) {
            if (type.getDisplayName().equals(displayName)) {
                return type;
            }
        }
        return StandardEntryType.Article;
    }
    // endregion

    // region DonationPreferences
    public DonationPreferences getDonationPreferences() {
        if (donationPreferences != null) {
            return donationPreferences;
        }

        DonationPreferences defaultValues = DonationPreferences.getDefault();

        donationPreferences = new DonationPreferences(
                getBoolean(DONATION_NEVER_SHOW, defaultValues.isNeverShowAgain()),
                getInt(DONATION_NEXT_NOTIFICATION_EPOCH_DAY, defaultValues.getNextNotificationEpochDay()));

        bindBoolean(donationPreferences.neverShowAgainProperty(), DONATION_NEVER_SHOW, defaultValues.isNeverShowAgain());
        bindInt(donationPreferences.nextNotificationEpochDayProperty(), DONATION_NEXT_NOTIFICATION_EPOCH_DAY, defaultValues.getNextNotificationEpochDay());

        return donationPreferences;
    }
    // endregion

    // region MrDlibPreferences
    @Override
    public MrDlibPreferences getMrDlibPreferences() {
        if (mrDlibPreferences != null) {
            return mrDlibPreferences;
        }

        MrDlibPreferences defaultValues = MrDlibPreferences.getDefault();

        mrDlibPreferences = new MrDlibPreferences(
                getBoolean(MRDLIB_ACCEPT_RECOMMENDATIONS, defaultValues.shouldAcceptRecommendations()),
                getBoolean(MRDLIB_SEND_LANGUAGE_DATA, defaultValues.shouldSendLanguage()),
                getBoolean(MRDLIB_SEND_OS_DATA, defaultValues.shouldSendOs()),
                getBoolean(MRDLIB_SEND_TIMEZONE_DATA, defaultValues.shouldSendTimezone()));

        bindBoolean(mrDlibPreferences.acceptRecommendationsProperty(), MRDLIB_ACCEPT_RECOMMENDATIONS, defaultValues.shouldAcceptRecommendations());
        bindBoolean(mrDlibPreferences.sendLanguageProperty(), MRDLIB_SEND_LANGUAGE_DATA, defaultValues.shouldSendLanguage());
        bindBoolean(mrDlibPreferences.sendOsProperty(), MRDLIB_SEND_OS_DATA, defaultValues.shouldSendOs());
        bindBoolean(mrDlibPreferences.sendTimezoneProperty(), MRDLIB_SEND_TIMEZONE_DATA, defaultValues.shouldSendTimezone());

        return mrDlibPreferences;
    }
    // endregion

    @Override
    public SelfContainedSaveConfiguration getSelfContainedExportConfiguration() {
        SaveOrder exportSaveOrder = getExportSaveOrder(ExportPreferences.getDefault().getExportSaveOrder());
        SelfContainedSaveOrder saveOrder = switch (exportSaveOrder.getOrderType()) {
            case TABLE ->
                    this.getSelfContainedTableSaveOrder();
            case SPECIFIED ->
                    SelfContainedSaveOrder.of(exportSaveOrder);
            case ORIGINAL ->
                    SaveOrder.getDefaultSaveOrder();
        };

        return new SelfContainedSaveConfiguration(
                saveOrder, false, BibDatabaseWriter.SaveType.WITH_JABREF_META_DATA, getLibraryPreferences()
                .shouldAlwaysReformatOnSave());
    }

    /// For the export configuration, generates the SelfContainedSaveOrder having the reference to TABLE resolved.
    private SelfContainedSaveOrder getSelfContainedTableSaveOrder() {
        List<MainTableColumnModel> sortOrder = getMainTableColumnPreferences().getColumnSortOrder();
        return new SelfContainedSaveOrder(
                SaveOrder.OrderType.SPECIFIED,
                sortOrder.stream().flatMap(model -> model.getSortCriteria().stream()).toList());
    }

    @Override
    public KeyBindingRepository getKeyBindingRepository() {
        if (keyBindingRepository != null) {
            return keyBindingRepository;
        }

        keyBindingRepository = new KeyBindingRepository(getStringList(BIND_NAMES), getStringList(BINDINGS));

        EasyBind.listen(keyBindingRepository.getBindingsProperty(), (_, _, _) -> {
            putStringList(BIND_NAMES, keyBindingRepository.getBindNames());
            putStringList(BINDINGS, keyBindingRepository.getBindings());
        });

        return keyBindingRepository;
    }
}
