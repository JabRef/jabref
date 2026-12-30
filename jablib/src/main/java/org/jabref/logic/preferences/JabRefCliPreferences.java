package org.jabref.logic.preferences;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.SequencedSet;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.prefs.BackingStoreException;
import java.util.prefs.InvalidPreferencesFormatException;
import java.util.prefs.Preferences;
import java.util.stream.Collectors;

import javafx.beans.InvalidationListener;
import javafx.beans.Observable;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.Property;
import javafx.beans.property.StringProperty;
import javafx.beans.value.ChangeListener;
import javafx.collections.ListChangeListener;
import javafx.collections.MapChangeListener;
import javafx.collections.ObservableList;
import javafx.collections.ObservableMap;
import javafx.collections.ObservableSet;

import org.jabref.logic.FilePreferences;
import org.jabref.logic.InternalPreferences;
import org.jabref.logic.JabRefException;
import org.jabref.logic.LibraryPreferences;
import org.jabref.logic.ai.preferences.AiPreferences;
import org.jabref.logic.ai.preferences.AiPreferencesMigration;
import org.jabref.logic.ai.preferences.StoredAiAgent;
import org.jabref.logic.ai.preferences.StoredLlmProvider;
import org.jabref.logic.bibtex.FieldPreferences;
import org.jabref.logic.citationkeypattern.CitationKeyPattern;
import org.jabref.logic.citationkeypattern.CitationKeyPatternPreferences;
import org.jabref.logic.citationkeypattern.GlobalCitationKeyPatterns;
import org.jabref.logic.citationstyle.CSLStyleLoader;
import org.jabref.logic.citationstyle.CSLStyleUtils;
import org.jabref.logic.cleanup.CleanupPreferences;
import org.jabref.logic.cleanup.FieldFormatterCleanupActions;
import org.jabref.logic.cleanup.FieldFormatterCleanupMapper;
import org.jabref.logic.exporter.BibDatabaseWriter;
import org.jabref.logic.exporter.ExportPreferences;
import org.jabref.logic.exporter.MetaDataSerializer;
import org.jabref.logic.exporter.SelfContainedSaveConfiguration;
import org.jabref.logic.exporter.TemplateExporter;
import org.jabref.logic.git.preferences.GitPreferences;
import org.jabref.logic.importer.ImportException;
import org.jabref.logic.importer.ImporterPreferences;
import org.jabref.logic.importer.fileformat.CustomImporter;
import org.jabref.logic.importer.plaincitation.PlainCitationParserChoice;
import org.jabref.logic.importer.util.GrobidPreferences;
import org.jabref.logic.importer.util.MetaDataParser;
import org.jabref.logic.journals.AbbreviationPreferences;
import org.jabref.logic.journals.JournalAbbreviationLoader;
import org.jabref.logic.journals.JournalAbbreviationRepository;
import org.jabref.logic.l10n.Language;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.layout.LayoutFormatterPreferences;
import org.jabref.logic.layout.format.NameFormatterPreferences;
import org.jabref.logic.net.CiteDrivePreferences;
import org.jabref.logic.net.ProxyPreferences;
import org.jabref.logic.net.ssl.SSLPreferences;
import org.jabref.logic.net.ssl.TrustStoreManager;
import org.jabref.logic.ocr.EngineSelection;
import org.jabref.logic.ocr.OcrLanguage;
import org.jabref.logic.ocr.OcrPreferences;
import org.jabref.logic.ocr.PagesWithTextHandling;
import org.jabref.logic.openoffice.OpenOfficePreferences;
import org.jabref.logic.openoffice.bst.BstCitationFormat;
import org.jabref.logic.openoffice.bst.BstStyle;
import org.jabref.logic.openoffice.jstyle.JStyle;
import org.jabref.logic.openoffice.style.OOStyle;
import org.jabref.logic.os.OS;
import org.jabref.logic.preferences.KeyringUtil.KeyringSlot;
import org.jabref.logic.protectedterms.ProtectedTermsPreferences;
import org.jabref.logic.push.CitationCommandString;
import org.jabref.logic.push.PushApplications;
import org.jabref.logic.push.PushToApplicationPreferences;
import org.jabref.logic.remote.RemotePreferences;
import org.jabref.logic.search.SearchPreferences;
import org.jabref.logic.shared.prefs.SharedDatabasePreferences;
import org.jabref.logic.util.Version;
import org.jabref.logic.util.io.AutoLinkPreferences;
import org.jabref.logic.util.io.FileHistory;
import org.jabref.logic.util.strings.StringUtil;
import org.jabref.logic.xmp.XmpPreferences;
import org.jabref.model.ai.embeddings.EmbeddingProviderType;
import org.jabref.model.ai.llm.LlmProviderType;
import org.jabref.model.ai.pipeline.DocumentSplitterKind;
import org.jabref.model.ai.pipeline.ResponseEngineKind;
import org.jabref.model.ai.summarization.SummarizatorKind;
import org.jabref.model.ai.tokenization.TokenEstimatorKind;
import org.jabref.model.database.BibDatabaseMode;
import org.jabref.model.entry.BibEntryPreferences;
import org.jabref.model.entry.BibEntryType;
import org.jabref.model.entry.BibEntryTypesManager;
import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.field.FieldFactory;
import org.jabref.model.entry.types.EntryType;
import org.jabref.model.entry.types.EntryTypeFactory;
import org.jabref.model.metadata.SaveOrder;
import org.jabref.model.metadata.SelfContainedSaveOrder;
import org.jabref.model.openoffice.style.CitationType;
import org.jabref.model.search.SearchDisplayMode;
import org.jabref.model.search.SearchFlags;

import com.github.javakeyring.PasswordAccessException;
import com.google.common.annotations.VisibleForTesting;
import com.nimbusds.oauth2.sdk.ParseException;
import com.nimbusds.oauth2.sdk.token.RefreshToken;
import com.tobiasdiez.easybind.EasyBind;
import jakarta.inject.Singleton;
import net.minidev.json.JSONObject;
import net.minidev.json.parser.JSONParser;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/// The `JabRefPreferences` class provides the preferences and their defaults using
/// the JDK `java.util.prefs` class.
///
/// Internally it defines symbols used to pick a value from the `java.util.prefs`
/// interface and keeps a hashmap with all the default values.
///
/// There are still some similar preferences classes ([OpenOfficePreferences] and
/// [SharedDatabasePreferences]) which also use the `java.util.prefs` API.
///
/// contents of the defaults HashMap that are defined in this class.
/// There are more default parameters in this map which belong to separate preference classes.
///
/// This class is injected into formatter using reflection to avoid tight coupling and
/// is easier than injecting via constructor due to amount of refactoring
@Singleton
public class JabRefCliPreferences implements CliPreferences {
    public static final String LANGUAGE = "language";

    // region LibraryPreferences
    public static final String LIBRARY_BIBLATEX_DEFAULT_MODE = "biblatexMode";
    public static final String LIBRARY_REFORMAT_ON_SAVE_AND_EXPORT = "reformatFileOnSaveAndExport";
    public static final String LIBRARY_AUTO_SAVE = "localAutoSave";
    public static final String LIBRARY_SYNCHRONIZE_WITH_FILE = "synchronizeWithFile";
    public static final String LIBRARY_MERGE_CONFLICTED_COPIES = "mergeConflictedCopies";
    public static final String LIBRARY_ADD_IMPORTED_ENTRIES = "addImportedEntries";
    public static final String LIBRARY_ADD_IMPORTED_ENTRIES_GROUP_NAME = "addImportedEntriesGroupName";
    // endregion

    // region ExportPreferences
    public static final String LAST_USED_EXPORT = "lastUsedExport";
    public static final String EXPORT_WORKING_DIRECTORY = "exportWorkingDirectory";
    public static final String EXPORT_PRIMARY_SORT_FIELD = "exportPriSort";
    public static final String EXPORT_PRIMARY_SORT_DESCENDING = "exportPriDescending";
    public static final String EXPORT_SECONDARY_SORT_FIELD = "exportSecSort";
    public static final String EXPORT_SECONDARY_SORT_DESCENDING = "exportSecDescending";
    public static final String EXPORT_TERTIARY_SORT_FIELD = "exportTerSort";
    public static final String EXPORT_TERTIARY_SORT_DESCENDING = "exportTerDescending";
    public static final String EXPORT_IN_ORIGINAL_ORDER = "exportInOriginalOrder";
    public static final String EXPORT_IN_SPECIFIED_ORDER = "exportInSpecifiedOrder";
    // endregion

    // region XmpPreferences
    public static final String XMP_USE_PRIVACY_FILTER = "useXmpPrivacyFilter";
    public static final String XMP_PRIVACY_FILTERS = "xmpPrivacyFilters";
    // endregion

    public static final String KEYWORD_SEPARATOR = "groupKeywordSeparator";
    public static final String IMPORT_KEYWORD_DELIMITERS = "importKeywordDelimiters";
    public static final String IMPORT_KEYWORD_DELIMITER_PARSING_STRATEGY = "importKeywordDelimiterParsingStrategy";

    public static final String MEMORY_STICK_MODE = "memoryStickMode";

    // region DOIPreferences
    public static final String DOI_BASE_URI = "baseDOIURI";
    public static final String DOI_USE_CUSTOM_URI = "useCustomDOIURI";
    // endregion

    // region OwnerPreferences
    public static final String OWNER_ENABLE = "useOwner";
    public static final String OWNER_DEFAULT = "defaultOwner";
    public static final String OWNER_OVERWRITE = "overwriteOwner";
    // endregion

    // region TimestampPreferences
    public static final String TIMESTAMP_ADD_CREATION_DATE = "addCreationDate";
    public static final String TIMESTAMP_ADD_MODIFICATION_DATE = "addModificationDate";
    // legacy pre-5.3 fields for library cleanups
    public static final String TIMESTAMP_DEPRECATED_UPDATE = "updateTimestamp";
    public static final String TIMESTAMP_DEPRECATED_FIELD = "timeStampField";
    public static final String TIMESTAMP_DEPRECATED_FORMAT = "timeStampFormat";
    // endregion

    public static final String NON_WRAPPABLE_FIELDS = "nonWrappableFields";
    public static final String RESOLVE_STRINGS_FOR_FIELDS = "resolveStringsForFields";
    public static final String DO_NOT_RESOLVE_STRINGS = "doNotResolveStrings";

    // merge related
    public static final String MERGE_ENTRIES_DIFF_MODE = "mergeEntriesDiffMode";
    public static final String MERGE_ENTRIES_SHOULD_SHOW_DIFF = "mergeEntriesShouldShowDiff";
    public static final String MERGE_ENTRIES_SHOULD_SHOW_UNIFIED_DIFF = "mergeEntriesShouldShowUnifiedDiff";
    public static final String MERGE_ENTRIES_HIGHLIGHT_WORDS = "mergeEntriesHighlightWords";

    public static final String MERGE_SHOW_ONLY_CHANGED_FIELDS = "mergeShowOnlyChangedFields";

    public static final String MERGE_APPLY_TO_ALL_ENTRIES = "mergeApplyToAllEntries";

    public static final String DUPLICATE_RESOLVER_DECISION_RESULT_ALL_ENTRIES = "duplicateResolverDecisionResult";

    public static final String CUSTOM_EXPORT_FORMAT = "customExportFormat";

    public static final String SEARCH_DISPLAY_MODE = "searchDisplayMode";
    public static final String SEARCH_CASE_SENSITIVE = "caseSensitiveSearch";
    public static final String SEARCH_REG_EXP = "regExpSearch";
    public static final String SEARCH_FULLTEXT = "fulltextSearch";
    public static final String SEARCH_USE_POSTGRES = "searchUsePostgres";
    public static final String SEARCH_KEEP_SEARCH_STRING = "keepSearchString";
    public static final String SEARCH_KEEP_GLOBAL_WINDOW_ON_TOP = "keepOnTop";
    public static final String SEARCH_WINDOW_HEIGHT = "searchWindowHeight";
    public static final String SEARCH_WINDOW_WIDTH = "searchWindowWidth";
    public static final String SEARCH_WINDOW_DIVIDER_POS = "searchWindowDividerPos";
    public static final String GROBID_ENABLED = "grobidEnabled";
    public static final String GROBID_PREFERENCE = "grobidPreference";
    public static final String GROBID_URL = "grobidURL";

    // region CitationKeyPreferences
    public static final String CITATION_KEY_TRANSLITERATE_FIELDS = "transliterateFields";
    public static final String CITATION_KEY_AVOID_OVERWRITING = "avoidOverwritingKey";
    public static final String CITATION_KEY_WARN_BEFORE_OVERWRITE = "warnBeforeOverwritingKey";
    public static final String CITATION_KEY_GENERATE_BEFORE_SAVING = "generateKeysBeforeSaving";
    public static final String CITATION_KEY_GEN_ALWAYS_ADD_LETTER = "keyGenAlwaysAddLetter";
    public static final String CITATION_KEY_GEN_FIRST_LETTER_A = "keyGenFirstLetterA";
    public static final String CITATION_KEY_PATTERN_REGEX = "KeyPatternRegex";
    public static final String CITATION_KEY_PATTERN_REPLACEMENT = "KeyPatternReplacement";
    public static final String CITATION_KEY_UNWANTED_CHARACTERS = "defaultUnwantedBibtexKeyCharacters";
    public static final String CITATION_KEY_DEFAULT_PATTERN = "defaultBibtexKeyPattern";
    // endregion

    public static final String AUTOLINK_EXACT_KEY_ONLY = "autolinkExactKeyOnly";
    public static final String AUTOLINK_REG_EXP_SEARCH_EXPRESSION_KEY = "regExpSearchExpression";
    public static final String AUTOLINK_USE_REG_EXP_SEARCH_KEY = "useRegExpSearch";
    // bibLocAsPrimaryDir is a misleading antique variable name, we keep it for reason of compatibility

    public static final String ASK_AUTO_NAMING_PDFS_AGAIN = "AskAutoNamingPDFsAgain";
    public static final String CLEANUP_JOBS = "CleanUpJobs";
    public static final String CLEANUP_FIELD_FORMATTERS_ENABLED = "CleanUpFormattersEnabled";
    public static final String CLEANUP_FIELD_FORMATTERS = "CleanUpFormatters";
    public static final String NAME_FORMATTER_VALUE = "nameFormatterFormats";
    public static final String NAME_FORMATTER_KEY = "nameFormatterNames";

    /// The OpenOffice/LibreOffice connection preferences are: OO_PATH main directory for
    /// OO/LO installation, used to detect location on Win/macOS when using manual
    /// connect OO_EXECUTABLE_PATH path to soffice-file OO_JARS_PATH directory that
    /// contains juh.jar, jurt.jar, ridl.jar, unoil.jar OO_SYNC_WHEN_CITING true if the
    /// reference list is updated when adding a new citation OO_SHOW_PANEL true if the OO
    /// panel is shown on startup OO_USE_ALL_OPEN_DATABASES true if all databases should
    /// be used when citing OO_CURRENT_STYLE path to the selected CSL, JStyle, or BST style file
    /// OO_EXTERNAL_STYLE_FILES list with paths to external style files STYLES_*_* size
    /// and position of "Select style" dialog
    public static final String OO_EXECUTABLE_PATH = "ooExecutablePath";
    public static final String OO_SYNC_WHEN_CITING = "syncOOWhenCiting";
    public static final String OO_USE_ALL_OPEN_BASES = "useAllOpenBases";
    public static final String OO_EXTERNAL_STYLE_FILES = "ooExternalStyleFiles";
    public static final String OO_EXTERNAL_CSL_STYLES = "externalCslStyles";
    public static final String OO_CURRENT_STYLE = "ooCurrentStyle";
    public static final String OO_ALWAYS_ADD_CITED_ON_PAGES = "ooAlwaysAddCitedOnPages";
    public static final String OO_CSL_BIBLIOGRAPHY_TITLE = "cslBibliographyTitle";
    public static final String OO_CSL_BIBLIOGRAPHY_HEADER_FORMAT = "cslBibliographyHeaderFormat";
    public static final String OO_CSL_BIBLIOGRAPHY_BODY_FORMAT = "cslBibliographyBodyFormat";
    public static final String OO_ADD_SPACE_BEFORE = "ooAddSpaceBefore";
    public static final String OO_ADD_SPACE_AFTER = "ooAddSpaceAfter";
    public static final String OO_ZOTERO_COMPATIBILITY_MODE = "ooZoteroCompatibilityMode";
    public static final String OO_INFER_CSL_STYLE_FROM_DOCUMENT = "ooInferCslStyleFromDocument";
    public static final String OO_EXTERNAL_BST_STYLES = "externalBstStyles";
    public static final String OO_PANDOC_PATH = "ooPandocPath";
    public static final String OO_BST_CITATION_FORMAT = "ooBstCitationFormat";
    public static final String OO_CITE_SPECIAL_CITATION_TYPE = "ooCiteSpecialCitationType";

    // Prefs node for CitationKeyPatterns
    public static final String CITATION_KEY_PATTERNS_NODE = "bibtexkeypatterns";
    // Prefs node for customized entry types
    public static final String CUSTOMIZED_BIBTEX_TYPES = "customizedBibtexTypes";
    public static final String CUSTOMIZED_BIBLATEX_TYPES = "customizedBiblatexTypes";
    public static final String CUSTOMIZED_BIBTEX_TYPES_V2 = "customizedBibtexTypesV2";
    public static final String CUSTOMIZED_BIBLATEX_TYPES_V2 = "customizedBiblatexTypesV2";
    // Version
    public static final String VERSION_IGNORED_UPDATE = "versionIgnoreUpdate";
    public static final String VERSION_CHECK_ENABLED = "versionCheck";

    // String delimiter
    public static final Character STRINGLIST_DELIMITER = ';';

    // AI profiles
    public static final String AI_PROVIDER_ID = "aiProviderId";
    public static final String AI_AGENT_ID = "aiAgentId";
    public static final String AI_DEFAULT_AGENT_ID = "aiDefaultAgentId";

    private static final String DECLINED_CUSTOM_ENTRY_TYPES = "declinedCustomEntryTypes";

    // region (Linked)FilePreferences
    private static final String FILES_MAIN_DIRECTORY = "fileDirectory";
    private static final String FILES_STORE_RELATIVE_TO_BIB = "bibLocAsPrimaryDir";
    private static final String FILES_AUTO_RENAME_ON_CHANGE = "autoRenameFilesOnChange";
    private static final String FILES_IMPORT_NAMEPATTERN = "importFileNamePattern";
    private static final String FILES_IMPORT_DIRPATTERN = "importFileDirPattern";
    private static final String FILES_DOWNLOAD_LINKED = "downloadLinkedFiles";
    private static final String IMPORT_DIALOG_DOWNLOAD_LINKED_FILES = "importDialogDownloadLinkedFiles";
    private static final String FILES_FULLTEXT_INDEX = "fulltextIndexLinkedFiles";
    private static final String FILES_WORKING_DIRECTORY = "workingDirectory";

    // FixMe: Misplaced
    private static final String BACKUP_ENABLED = "createBackup";
    private static final String BACKUP_DIRECTORY = "backupDirectory";

    private static final String FILES_CONFIRM_DELETE_LINKED = "confirmLinkedFileDelete";
    private static final String FILES_TRASH_INSTEAD_OF_DELETE = "trashInsteadOfDelete";
    private static final String FILES_ADJUST_FILE_LINKS_ON_TRANSFER = "adjustFileLinksOnTransfer";
    private static final String FILES_COPY_LINKED_FILES_ON_TRANSFER = "copyLinkedFilesOnTransfer";
    private static final String FILES_MOVE_LINKED_FILES_ON_TRANSFER = "moveLinkedFilesOnTransfer";
    private static final String FILES_KEEP_DOWNLOAD_URL = "keepDownloadUrl";
    private static final String FILES_LAST_USED_DIRECTORY = "lastUsedDirectory";
    private static final String FILES_OPEN_FILE_EXPLORER_IN_FILE_DIRECTORY = "openFileExplorerInFileDirectory";
    private static final String FILES_OPEN_FILE_EXPLORER_IN_LAST_USED_DIRECTORY = "openFileExplorerInLastUsedDirectory";
    // endregion

    // region last files opened
    private static final String LAST_EDITED = "lastEdited";
    private static final String LAST_FOCUSED = "lastFocused";
    private static final String LAST_SHARED_DATABASES = "lastSharedDatabases";
    private static final String RECENT_DATABASES = "recentDatabases";
    // endregion

    // region ProxyPreferences
    private static final String PROXY_PORT = "proxyPort";
    private static final String PROXY_HOSTNAME = "proxyHostname";
    private static final String PROXY_USE = "useProxy";
    private static final String PROXY_USE_AUTHENTICATION = "useProxyAuthentication";
    private static final String PROXY_USERNAME = "proxyUsername";
    // PROXY_PASSWORD = "proxyPassword" handled by KeyRing
    private static final String PROXY_PERSIST_PASSWORD = "persistPassword";
    // endregion

    // CiteDrive
    // RefreshToken
    private static final String CITE_DRIVE_ENABLED = "citeDriveEnabled";
    private static final String CITE_DRIVE_PERSIST_TOKEN = "citeDrivePersistToken";
    private static final String CITE_DRIVE_API_BASE_URL = "citeDriveApiBaseUrl";
    private static final String CITE_DRIVE_APP_BASE_URL = "citeDriveAppBaseUrl";

    // SSL
    private static final String SSL_TRUSTSTORE_PATH = "truststorePath";

    // Abbreviation preferences
    private static final String DISABLED_EXTERNAL_JOURNAL_LISTS = "disabledExternalJournalLists";
    private static final String USE_BUILT_IN_JOURNAL_LIST = "useBuiltInJournalList";
    private static final String EXTERNAL_JOURNAL_LISTS = "externalJournalLists";
    private static final String USE_AMS_FJOURNAL = "useAMSFJournal";
    private static final String ENABLE_MSC_KEYWORD_DESCRIPTIONS = "enableMscKeywordDescriptions";

    // Protected terms
    private static final String PROTECTED_TERMS_ENABLED_EXTERNAL = "protectedTermsEnabledExternal";
    private static final String PROTECTED_TERMS_DISABLED_EXTERNAL = "protectedTermsDisabledExternal";
    private static final String PROTECTED_TERMS_ENABLED_INTERNAL = "protectedTermsEnabledInternal";
    private static final String PROTECTED_TERMS_DISABLED_INTERNAL = "protectedTermsDisabledInternal";

    // Dialog states
    private static final String PREFS_EXPORT_PATH = "prefsExportPath";

    // Indexes for Strings within stored custom export entries
    private static final int EXPORTER_NAME_INDEX = 0;
    private static final int EXPORTER_FILENAME_INDEX = 1;
    private static final int EXPORTER_EXTENSION_INDEX = 2;

    // region RemotePreferences
    private static final String SERVER_REMOTE_ENABLE = "useRemoteServer";
    private static final String SERVER_REMOTE_PORT = "remoteServerPort";
    private static final String SERVER_HTTP_ENABLE = "enableHttpServer";
    private static final String SERVER_HTTP_PORT = "httpServerPort";
    private static final String SERVER_LANGUAGE_ENABLE = "enableLanguageServer";
    private static final String SERVER_LANGUAGE_PORT = "languageServerPort";
    private static final String SERVER_DIRECT_HTTP_IMPORT = "directHttpImport";
    // endregion

    // region AiPreferences
    private static final String AI_PROVIDERS = "aiProviders";
    private static final String AI_PROVIDER_LABEL = "aiProviderLabel";
    private static final String AI_PROVIDER_TYPE = "aiProviderType";
    private static final String AI_PROVIDER_API_BASE_URL = "aiProviderApiBaseUrl";

    private static final String AI_AGENTS = "aiAgents";
    private static final String AI_AGENT_NAME = "aiAgentName";
    private static final String AI_AGENT_PROVIDER_ID = "aiAgentProviderId";
    private static final String AI_AGENT_CHAT_MODEL = "aiAgentChatModel";
    private static final String AI_AGENT_SYSTEM_PROMPT = "aiAgentSystemPrompt";
    private static final String AI_AGENT_TEMPERATURE = "aiAgentTemperature";
    private static final String AI_AGENT_CONTEXT_WINDOW_SIZE = "aiAgentContextWindowSize";
    private static final String AI_AGENT_RAG_MAX_RESULTS_COUNT = "aiAgentRagMaxResultsCount";
    private static final String AI_AGENT_RAG_MIN_SCORE = "aiAgentRagMinScore";

    private static final String AI_SAVED_API_KEY_IDS = "aiSavedApiKeyIds";

    private static final String AI_ENABLED = "aiEnabled";
    private static final String AI_AUTO_GENERATE_EMBEDDINGS = "aiAutoGenerateEmbeddings";
    private static final String AI_AUTO_GENERATE_SUMMARIES = "aiAutoGenerateSummaries";
    private static final String AI_GENERATE_FOLLOW_UP_QUESTIONS = "aiGenerateFollowUpQuestions";
    private static final String AI_FOLLOW_UP_QUESTIONS_COUNT = "aiFollowUpQuestionsCount";
    private static final String AI_FOLLOW_UP_QUESTIONS_TEMPLATE = "aiFollowUpQuestionsTemplate";

    private static final String AI_EMBEDDING_PROVIDER_TYPE = "aiEmbeddingProviderType";
    private static final String AI_EMBEDDING_MODEL = "aiEmbeddingModel";
    private static final String AI_EMBEDDING_MAX_CHUNK_SIZE = "aiEmbeddingMaxChunkSize";
    private static final String AI_EMBEDDING_API_BASE_URL = "aiEmbeddingApiBaseUrl";

    private static final String AI_SUMMARIZATOR_KIND = "aiSummarizatorKind";
    private static final String AI_TOKEN_ESTIMATOR_KIND = "aiTokenEstimatorKind";
    private static final String AI_DOCUMENT_SPLITTER_KIND = "aiDocumentSplitterKind";
    private static final String AI_DOCUMENT_SPLITTER_CHUNK_SIZE = "aiDocumentSplitterChunkSize";
    private static final String AI_DOCUMENT_SPLITTER_OVERLAP_SIZE = "aiDocumentSplitterOverlapSize";
    private static final String AI_ANSWER_ENGINE_KIND = "aiAnswerEngineKind";
    private static final String AI_RESPONSE_ENGINE_KIND = "aiResponseEngineKind";

    private static final String AI_CHATTING_SYSTEM_MESSAGE_TEMPLATE = "aiChattingSystemMessageTemplate";
    private static final String AI_CHATTING_USER_MESSAGE_TEMPLATE = "aiChattingUserMessageTemplate";
    private static final String AI_SUMMARIZATION_CHUNK_SYSTEM_MESSAGE_TEMPLATE = "aiSummarizationChunkSystemMessageTemplate";
    private static final String AI_SUMMARIZATION_COMBINE_SYSTEM_MESSAGE_TEMPLATE = "aiSummarizationCombineSystemMessageTemplate";
    private static final String AI_CITATION_PARSING_SYSTEM_MESSAGE_TEMPLATE = "aiCitationParsingSystemMessageTemplate";
    private static final String AI_SUMMARIZATION_FULL_DOCUMENT_SYSTEM_MESSAGE_TEMPLATE = "aiSummarizationFullDocumentSystemMessageTemplate";
    private static final String AI_MARKDOWN_CHAT_EXPORT_TEMPLATE = "aiMarkdownChatExportTemplate";
    // endregion

    // region OCR preferences
    private static final String OCR_ENGINE_SELECTION = "ocrEngineSelection";
    private static final String OCR_ENGINE_PATH = "ocrEnginePath";
    private static final String PAGES_WITH_TEXT = "pagesHaveText";
    private static final String OCR_LANGUAGES = "ocrLanguages";
    // endregion

    // region Push to application preferences
    private static final String PUSH_TO_APPLICATION = "pushToApplication";
    private static final String PUSH_EMACS_ADDITIONAL_PARAMETERS = "emacsParameters";
    private static final String PUSH_VIM_SERVER = "vimServer";
    private static final String PUSH_CITE_COMMAND = "citeCommand";
    /// Synthetic registry key: command paths are persisted under per-application keys (see PUSH_APPLICATIONS_PATHS), not under this key
    private static final String PUSH_APPLICATIONS_PATHS_KEY = "pushApplicationsCommandPaths";

    private static final Map<PushApplications, String> PUSH_APPLICATIONS_PATHS = Map.of(
            PushApplications.EMACS, "emacsPath",
            PushApplications.LYX, "lyxpipe",
            PushApplications.TEXMAKER, "texmakerPath",
            PushApplications.TEXSTUDIO, "TeXstudioPath",
            PushApplications.TEXWORKS, "TeXworksPath",
            PushApplications.VIM, "vim",
            PushApplications.WIN_EDT, "winEdtPath",
            PushApplications.SUBLIME_TEXT, "sublimeTextPath",
            PushApplications.VSCODE, "VScodePath"
    );
    // endregion

    // region ImporterPreferences
    private static final String IMPORTER_ENABLED = "importersEnabled";
    private static final String IMPORTER_GENERATE_KEY_ON_IMPORT = "generateKeyOnImport";
    private static final String IMPORTER_WORKING_DIRECTORY = "importWorkingDirectory";
    private static final String IMPORTER_WARN_ABOUT_DUPLICATES = "warnAboutDuplicatesInInspection";
    private static final String IMPORTER_CUSTOM_FORMAT = "customImportFormat";
    private static final String FETCHER_CUSTOM_KEY_BUNDLE_NAMES = "fetcherCustomKeyBundleNames";
    private static final String FETCHER_CUSTOM_KEY_NAMES = "fetcherCustomKeyNames";
    private static final String FETCHER_CUSTOM_KEY_USES = "fetcherCustomKeyUses";
    private static final String FETCHER_CUSTOM_KEY_PERSIST = "fetcherCustomKeyPersist";
    private static final String IMPORTER_CATALOGS = "searchCatalogs";
    private static final String IMPORTER_DEFAULT_PLAIN_CITATION_PARSER = "defaultPlainCitationParser";
    private static final String IMPORTER_CITATIONS_RELATIONS_STORE_TTL = "citationsRelationsStoreTTL";
    // endregion

    // region Git
    private static final String GITHUB_PAT_KEY = "githubPersonalAccessToken";
    private static final String GITHUB_USERNAME_KEY = "githubUsername";
    private static final String GITHUB_REMOTE_URL_KEY = "githubRemoteUrl";
    private static final String GITHUB_REMEMBER_PAT_KEY = "githubRememberPat";
    private static final String GIT_PULL_INTERVAL_KEY = "gitPullInterval";
    // endregion

    private static final Logger LOGGER = LoggerFactory.getLogger(JabRefCliPreferences.class);

    // The only instance of this class:
    private static JabRefCliPreferences singleton;

    private final Preferences preferencesNode;
    private final boolean resetsGlobalStores;
    private boolean replayingImportedPreferences;
    private boolean resettingIsolatedNode;
    private final Set<KeyringSlot> pendingCredentialSaves = new HashSet<>();
    private final ThreadLocal<Boolean> publishingCredentials = ThreadLocal.withInitial(() -> false);

    /// Cache variables
    private LibraryPreferences libraryPreferences;
    private DOIPreferences doiPreferences;
    private OwnerPreferences ownerPreferences;
    private TimestampPreferences timestampPreferences;
    private OpenOfficePreferences openOfficePreferences;
    private ImporterPreferences importerPreferences;
    private Map<String, String> loadedFetcherKeyBundle = Map.of();
    private GrobidPreferences grobidPreferences;
    private ProtectedTermsPreferences protectedTermsPreferences;
    private FilePreferences filePreferences;
    private RemotePreferences remotePreferences;
    private ProxyPreferences proxyPreferences;
    private CiteDrivePreferences citeDrivePreferences;
    private SSLPreferences sslPreferences;
    private SearchPreferences searchPreferences;
    private AutoLinkPreferences autoLinkPreferences;
    private ExportPreferences exportPreferences;
    private NameFormatterPreferences nameFormatterPreferences;
    private BibEntryPreferences bibEntryPreferences;
    private InternalPreferences internalPreferences;
    private XmpPreferences xmpPreferences;
    private CleanupPreferences cleanupPreferences;
    private CitationKeyPatternPreferences citationKeyPatternPreferences;
    private AbbreviationPreferences abbreviationPreferences;
    private FieldPreferences fieldPreferences;
    private AiPreferences aiPreferences;
    private OcrPreferences ocrPreferences;
    private LastFilesOpenedPreferences lastFilesOpenedPreferences;
    private @Nullable SharedDatabasePreferences sharedDatabasePreferences;
    private PushToApplicationPreferences pushToApplicationPreferences;
    private GitPreferences gitPreferences;

    private final List<PreferenceBinding> allBindings = new ArrayList<>();

    private record PreferenceBinding(Observable property, Object defaultValue, String preferencesKey, Runnable importFromStore, Runnable resetToDefaults) {
    }

    public JabRefCliPreferences() {
        this(Preferences.userRoot().node("/org/jabref"), true);
    }

    public JabRefCliPreferences(Preferences preferencesNode) {
        this(preferencesNode, false);
    }

    private JabRefCliPreferences(Preferences preferencesNode, boolean resetsGlobalStores) {
        this.preferencesNode = preferencesNode;
        this.resetsGlobalStores = resetsGlobalStores;
        try {
            Path preferencesPath = Path.of("jabref.xml");
            if (Files.exists(preferencesPath)) {
                // This overwrites the configured values, which might be undesired by users
                importPreferencesToBackingStore(preferencesPath);
                LOGGER.info("Preferences imported from jabref.xml");
            }
        } catch (JabRefException e) {
            LOGGER.warn("Could not import preferences from jabref.xml", e);
        }

        // Since some of the preference settings themselves use localized strings, we cannot set the language after
        // the initialization of the preferences in main
        // Otherwise that language framework will be instantiated and more importantly, statically initialized preferences
        // will never be translated.
        Localization.setLanguage(getLanguage());
    }

    /// @deprecated Never ever add a call to this method. There should be only one
    /// caller. All other usages should get the preferences passed (or injected). The
    /// JabRef team leaves the `@deprecated` annotation to have IntelliJ listing
    /// this method with a strike-through.
    @Deprecated
    public static JabRefCliPreferences getInstance() {
        if (JabRefCliPreferences.singleton == null) {
            JabRefCliPreferences.singleton = new JabRefCliPreferences();
        }
        return JabRefCliPreferences.singleton;
    }

    // region Common serializer logic

    @VisibleForTesting
    static String convertListToString(List<String> value) {
        return value.stream().map(val -> StringUtil.quote(val, STRINGLIST_DELIMITER.toString(), '\\')).collect(Collectors.joining(STRINGLIST_DELIMITER.toString()));
    }

    @VisibleForTesting
    static List<String> convertStringToList(String toConvert) {
        if (StringUtil.isBlank(toConvert)) {
            // list needs to be mutable in observable preferences
            return new ArrayList<>();
        }

        List<String> result = new ArrayList<>();
        StringBuilder element = new StringBuilder();
        for (int i = 0; i < toConvert.length(); i++) {
            char character = toConvert.charAt(i);
            if (character == '\\' && i + 1 < toConvert.length()) {
                char next = toConvert.charAt(i + 1);
                if (next == '\\' || next == STRINGLIST_DELIMITER) {
                    element.append(next);
                    i++;
                    continue;
                }
            }
            if (character == STRINGLIST_DELIMITER) {
                result.add(element.toString());
                element.setLength(0);
            } else {
                element.append(character);
            }
        }
        result.add(element.toString());
        return result;
    }
    // endregion

    // region Backingstore access logic

    /// Check whether a key is set (differently from null).
    ///
    /// @param key The key to check.
    /// @return true if the key is set, false otherwise.
    public boolean hasKey(String key) {
        return preferencesNode.get(key, null) != null;
    }

    public String get(String key, String def) {
        return preferencesNode.get(key, def);
    }

    public boolean getBoolean(String key, boolean def) {
        return preferencesNode.getBoolean(key, def);
    }

    public int getInt(String key, int def) {
        return preferencesNode.getInt(key, def);
    }

    public double getDouble(String key, double def) {
        return preferencesNode.getDouble(key, def);
    }

    public void put(String key, String value) {
        preferencesNode.put(key, value);
    }

    public void putBoolean(String key, boolean value) {
        preferencesNode.putBoolean(key, value);
    }

    public void putInt(String key, int value) {
        preferencesNode.putInt(key, value);
    }

    public void putInt(String key, Number value) {
        preferencesNode.putInt(key, value.intValue());
    }

    public void putDouble(String key, double value) {
        preferencesNode.putDouble(key, value);
    }

    protected void remove(String key) {
        preferencesNode.remove(key);
    }

    /// Puts a list of strings into the Preferences, by linking its elements with a
    /// STRINGLIST_DELIMITER into a single string. Escape characters make the process
    /// transparent even if strings contains a STRINGLIST_DELIMITER.
    public void putStringList(String key, List<String> value) {
        if (value == null) {
            remove(key);
            return;
        }

        put(key, convertListToString(value));
    }

    /// Returns a List of Strings containing the chosen columns.
    public List<String> getStringList(String key) {
        return convertStringToList(get(key, ""));
    }

    /// Returns a Sequenced Set of Fields.
    public SequencedSet<Field> getFieldSequencedSet(String key, ObservableSet<Field> def) {
        return FieldFactory.parseFieldList(get(key, FieldFactory.serializeFieldsList(def)));
    }

    /// Returns a Path
    private Path getPath(String key, Path defaultValue) {
        String rawPath = get(key, "");
        return StringUtil.isNotBlank(rawPath) ? Path.of(rawPath) : defaultValue;
    }

    private void clearTruststoreFromCustomCertificates() {
        TrustStoreManager trustStoreManager = new TrustStoreManager(SSLPreferences.getDefault().getTruststorePath());
        trustStoreManager.clearCustomCertificates();
    }

    /// Removes the given key from the preferences.
    ///
    /// @throws IllegalArgumentException if the key does not exist
    @Override
    public void deleteKey(String key) throws IllegalArgumentException {
        String keyTrimmed = key.trim();
        if (hasKey(keyTrimmed)) {
            remove(keyTrimmed);
        } else {
            throw new IllegalArgumentException("Unknown preference key");
        }
    }

    /// Calling this method will write all preferences into the preference store.
    @Override
    public void flush() {
        prepareFlush().run();
    }

    @Override
    public Runnable prepareFlush() {
        boolean memoryStickMode = getInternalPreferences().isMemoryStickMode();
        return () -> flush(memoryStickMode);
    }

    private void flush(boolean memoryStickMode) {
        if (memoryStickMode) {
            try {
                exportPreferences(Path.of("jabref.xml"));
            } catch (JabRefException e) {
                LOGGER.warn("Could not export preferences for memory stick mode: {}", e.getMessage(), e);
            }
        }
        flushBackingStore();
    }

    private void flushBackingStore() {
        try {
            preferencesNode.flush();
        } catch (BackingStoreException ex) {
            LOGGER.warn("Cannot communicate with backing store", ex);
        }
    }

    /// General binding primitive that all scalar `bind*` helpers delegate to. Registers the property in [#allBindings]
    /// and starts persisting its changes.
    ///
    /// @param persistListener writes value changes to the backing store
    /// @param importFromStore loads the stored value (or the default) into the property
    /// @param resetToDefaults restores the property to its default value
    protected <T> void bindCustom(Property<T> property,
                                  String key,
                                  T defaultValue,
                                  ChangeListener<? super T> persistListener,
                                  Runnable importFromStore,
                                  Runnable resetToDefaults) {
        EasyBind.listen(property, persistListener);
        allBindings.add(new PreferenceBinding(
                property,
                defaultValue,
                key,
                importFromStore,
                resetToDefaults));
    }

    protected void bindBoolean(BooleanProperty property, String key, boolean defaultValue) {
        bindCustom(property, key, defaultValue,
                (_, _, v) -> putBoolean(key, v),
                () -> property.set(getBoolean(key, defaultValue)),
                () -> property.set(defaultValue));
    }

    /// Binds a boolean persisted inverted: the backing store holds `!property`. Useful for legacy keys whose stored
    /// meaning is the negation of the property (e.g. a `useDefault…` key backing a `useCustom…` property). The property
    /// (not its stored form) is the binding's reporting value in [#getPreferences()] and [#getDefaults()]. Should not
    /// be used for new preference options.
    protected void bindBooleanInverted(BooleanProperty property, String key, boolean defaultValue) {
        bindCustom(property, key, defaultValue,
                (_, _, v) -> putBoolean(key, !v),
                () -> property.set(!getBoolean(key, !defaultValue)),
                () -> property.set(defaultValue));
    }

    protected void bindInt(IntegerProperty property, String key, int defaultValue) {
        bindCustom(property, key, defaultValue,
                (_, _, v) -> putInt(key, v),
                () -> property.set(getInt(key, defaultValue)),
                () -> property.set(defaultValue));
    }

    protected void bindDouble(DoubleProperty property, String key, double defaultValue) {
        bindCustom(property, key, defaultValue,
                (_, _, v) -> putDouble(key, v.doubleValue()),
                () -> property.set(getDouble(key, defaultValue)),
                () -> property.set(defaultValue));
    }

    protected void bindString(StringProperty property, String key, String defaultValue) {
        bindCustom(property, key, defaultValue,
                (_, _, v) -> put(key, v),
                () -> property.set(get(key, defaultValue)),
                () -> property.set(defaultValue));
    }

    /// Binds an object-valued property persisted as a String.
    ///
    /// @param serializer   converts a value to its stored String form
    /// @param deserializer reconstructs a value from its stored String form
    protected <T> void bindObject(ObjectProperty<T> property,
                                  String key,
                                  T defaultValue,
                                  Function<T, String> serializer,
                                  Function<String, T> deserializer) {
        bindCustom(property, key, defaultValue,
                (_, _, v) -> put(key, serializer.apply(v)),
                () -> property.set(deserializer.apply(get(key, serializer.apply(defaultValue)))),
                () -> property.set(defaultValue));
    }

    /// Binds a path-valued property persisted as a String (null as ""). A blank stored value falls back to the default
    /// (see [#getPath]).
    private void bindPath(ObjectProperty<@Nullable Path> property, String key, @Nullable Path defaultValue) {
        bindCustom(property, key, defaultValue,
                (_, _, newValue) -> put(key, newValue != null ? newValue.toString() : ""),
                () -> property.set(getPath(key, defaultValue)),
                () -> property.set(defaultValue));
    }

    /// Binds an enum-valued property persisted as a set of mutually exclusive boolean keys, one per `flag`. On change,
    /// each flag is stored `true` only for the selected value, so selecting `implicitValue` stores all flags `false`.
    /// Loading and resetting delegate to [#readExclusiveFlags]; the first flag's key is the binding's reporting key
    /// in [#getPreferences()] and [#getDefaults()].
    ///
    /// @param defaultValue  reported as the default, restored on reset, and returned on load when no flag was ever stored
    /// @param implicitValue the value owning no key, encoded as all flags `false`
    /// @param flags         the backing-store key for each non-implicit value, in load lookup order (first match wins)
    @SafeVarargs
    protected final <T> void bindExclusiveFlags(ObjectProperty<T> property, T defaultValue, T implicitValue, Map.Entry<String, T>... flags) {
        bindCustom(property, flags[0].getKey(), defaultValue,
                (_, _, newValue) -> {
                    for (Map.Entry<String, T> flag : flags) {
                        putBoolean(flag.getKey(), newValue == flag.getValue());
                    }
                },
                () -> property.set(readExclusiveFlags(defaultValue, implicitValue, flags)),
                () -> property.set(defaultValue));
    }

    /// Reads an enum persisted as mutually exclusive boolean keys (see [#bindExclusiveFlags]). Returns `defaultValue`
    /// when no flag key was ever stored; otherwise the first flag stored `true` (in `flags` order), or `implicitValue`
    /// when all are `false`. An earlier `true` flag wins, so the non-canonical "multiple true" state resolves to the
    /// first match rather than failing.
    ///
    /// @param defaultValue  returned when none of the flag keys exist
    /// @param implicitValue returned when all flag keys are stored `false`
    /// @param flags         the backing-store key for each non-implicit value, in lookup order (first match wins)
    /// @return the stored enum value, or `defaultValue`/`implicitValue` per the rules above
    @SafeVarargs
    protected final <T> T readExclusiveFlags(T defaultValue, T implicitValue, Map.Entry<String, T>... flags) {
        boolean anyStored = false;
        for (Map.Entry<String, T> flag : flags) {
            if (hasKey(flag.getKey())) {
                anyStored = true;
                break;
            }
        }
        if (!anyStored) {
            return defaultValue;
        }
        for (Map.Entry<String, T> flag : flags) {
            if (getBoolean(flag.getKey(), false)) {
                return flag.getValue();
            }
        }
        return implicitValue;
    }

    /// Binds a map-valued property. Unlike the scalar helpers, persistence is delegated to `serializer`, since entries
    /// may be stored under several backing-store keys.
    ///
    /// @param serializer   persists individual entry changes to the backing store
    /// @param deserializer reads the stored map, falling back to `defaultMap` for missing entries
    protected <K, V> void bindMap(ObservableMap<K, V> map,
                                  String key,
                                  Map<K, V> defaultMap,
                                  MapChangeListener<? super K, ? super V> serializer,
                                  Function<Map<K, V>, Map<K, V>> deserializer) {
        Map<K, V> defaultCopy = Map.copyOf(defaultMap);
        map.addListener(serializer);
        allBindings.add(new PreferenceBinding(
                map,
                defaultCopy,
                key,
                () -> {
                    map.clear();
                    map.putAll(deserializer.apply(defaultCopy));
                },
                () -> {
                    map.clear();
                    map.putAll(defaultCopy);
                }));
    }

    /// Binds an observable list with caller-supplied persistence; the general primitive behind the other
    /// [#bindCustomList]. Entries may be stored under one or several backing-store keys (e.g. a numbered series).
    /// Persistence is wholesale: `persist` runs on every change and rewrites the entire stored representation. Compare
    /// [#bindMap], which persists entries individually under per-entry keys.
    ///
    /// @param key           the binding's reporting key in [#getPreferences()] and [#getDefaults()]
    /// @param defaultList   restored on reset and reported as the default
    /// @param persist       rewrites the whole list to the backing store; receives the bound list, runs on every change
    /// @param loadFromStore reads the stored list, falling back to `defaultList` for absent entries
    protected <T> void bindCustomList(ObservableList<T> list,
                                      String key,
                                      List<T> defaultList,
                                      Consumer<? super ObservableList<T>> persist,
                                      Supplier<? extends Collection<? extends T>> loadFromStore) {
        List<T> defaultCopy = List.copyOf(defaultList);
        list.addListener((InvalidationListener) _ -> persist.accept(list));
        allBindings.add(new PreferenceBinding(
                list,
                defaultCopy,
                key,
                () -> list.setAll(loadFromStore.get()),
                () -> list.setAll(defaultCopy)));
    }

    /// Binds an observable list persisted as a single String. The callbacks are pure transforms; the backing-store
    /// read/write is performed here (delegating to the primitive [#bindCustomList]).
    ///
    /// @param serializer   converts the list to its stored String form
    /// @param deserializer reconstructs the list elements from their stored String form
    private <T> void bindCustomList(ObservableList<T> list,
                                    String key,
                                    List<T> defaultList,
                                    Function<List<T>, String> serializer,
                                    Function<String, ? extends Collection<T>> deserializer) {
        bindCustomList(list, key, defaultList,
                boundList -> put(key, serializer.apply(boundList)),
                () -> deserializer.apply(get(key, serializer.apply(defaultList))));
    }

    /// Binds an observable list of paths persisted as a single delimited String (each path via [Path#toString], read
    /// back via [Path#of]). Paths are stored verbatim; any normalization (e.g. to absolute paths) is the caller's job.
    ///
    /// @param key         the binding's reporting key in [#getPreferences()] and [#getDefaults()]
    /// @param defaultList restored on reset and reported as the default
    protected void bindPathList(ObservableList<Path> list, String key, List<Path> defaultList) {
        bindCustomList(list, key, defaultList,
                paths -> convertListToString(paths.stream().map(Path::toString).toList()),
                stored -> convertStringToList(stored).stream().map(Path::of).toList());
    }

    /// Binds an observable set; the set counterpart of the primitive [#bindCustomList]. Persistence and loading are
    /// delegated to the callbacks, so entries may be stored under one or several backing-store keys. Persistence is
    /// wholesale: `serializer` runs on every change and rewrites the entire stored representation.
    ///
    /// @param key          the binding's reporting key in [#getPreferences()] and [#getDefaults()]
    /// @param defaultSet   restored on reset and reported as the default
    /// @param serializer   rewrites the whole set to the backing store; receives the bound set, runs on every change
    /// @param deserializer reads the stored set, falling back to `defaultSet` for absent entries
    protected <T> void bindSet(ObservableSet<T> set,
                               String key,
                               Set<T> defaultSet,
                               Consumer<? super ObservableSet<T>> serializer,
                               Supplier<? extends Collection<? extends T>> deserializer) {
        Set<T> defaultCopy = Set.copyOf(defaultSet);
        set.addListener((InvalidationListener) _ -> serializer.accept(set));
        allBindings.add(new PreferenceBinding(
                set,
                defaultCopy,
                key,
                () -> {
                    set.clear();
                    set.addAll(deserializer.get());
                },
                () -> {
                    set.clear();
                    set.addAll(defaultCopy);
                }));
    }

    /// Persist-only binding for secrets kept in the system keyring rather than the backing store. Registers no
    /// [PreferenceBinding], so the value is excluded from [#getPreferences()] and [#getDefaults()]; loading and
    /// resetting are owned by the accompanying persist flag, whose binding also clears the keyring when persistence
    /// is turned off.
    ///
    /// @param slot          the keyring location to write to
    /// @param shouldPersist gate evaluated on every change; the value is written only while it returns true
    private void bindToKeyring(StringProperty property, KeyringSlot slot, BooleanSupplier shouldPersist) {
        EasyBind.listen(property, (_, _, newValue) -> {
            if (!publishingCredentials.get() && shouldPersist.getAsBoolean()) {
                writeKeyring(slot, newValue);
            }
        });
    }

    private KeyringUtil keyring() {
        return new KeyringUtil(() -> getInternalPreferences().getUserHostInfo().getUserHostString());
    }

    private Optional<String> readKeyring(KeyringSlot slot) {
        return resettingIsolatedNode ? Optional.empty() : keyring().read(slot);
    }

    private void writeKeyring(KeyringSlot slot, String secret) {
        if (resettingIsolatedNode) {
            return;
        }
        try {
            keyring().write(slot, secret);
        } catch (PasswordAccessException ex) {
            LOGGER.warn("Could not update keyring entries", ex);
        }
    }

    @Override
    public Optional<CredentialSave> prepareProxyPasswordSave(String password, CredentialPersistence persistence) {
        ProxyPreferences proxy = getProxyPreferences();
        return prepareStringCredentialSave(KeyringSlot.PROXY_PASSWORD, proxy.passwordProperty(),
                proxy.persistPasswordProperty(), password, persistence);
    }

    @Override
    public Optional<CredentialSave> prepareGitHubTokenSave(String token, CredentialPersistence persistence) {
        GitPreferences git = getGitPreferences();
        return prepareStringCredentialSave(KeyringSlot.GITHUB_PAT, git.patProperty(),
                git.rememberPatProperty(), token, persistence);
    }

    private Optional<CredentialSave> prepareStringCredentialSave(KeyringSlot slot, StringProperty value,
                                                                 BooleanProperty stored, String secret, CredentialPersistence persistence) {
        boolean persist = persistence == CredentialPersistence.SAVE;
        boolean wasPersisted = stored.get();
        if (persist == wasPersisted && secret.equals(value.get()) && !pendingCredentialSaves.contains(slot)) {
            return Optional.empty();
        }
        KeyringUtil keyring = keyring();
        return Optional.of(() -> {
            if (wasPersisted || (persist && StringUtil.isNotBlank(secret))) {
                try {
                    if (persist && StringUtil.isNotBlank(secret)) {
                        keyring.write(slot, secret);
                    } else {
                        keyring.clearCredential(slot);
                    }
                } catch (PasswordAccessException ex) {
                    throw new CredentialSaveException(ex, () -> {
                        if (persist == wasPersisted) {
                            pendingCredentialSaves.add(slot);
                        } else {
                            pendingCredentialSaves.remove(slot);
                        }
                        publishCredentials(() -> value.set(secret));
                    });
                }
            }
            return CredentialCommit.of(() -> publishCredentials(() -> {
                stored.set(persist);
                value.set(secret);
                pendingCredentialSaves.remove(slot);
            }));
        });
    }

    /// Applies credential preferences after any required keyring operation.
    /// Binding callbacks still store ordinary preferences.
    /// Keyring callbacks on this thread skip the duplicate write during publication.
    private void publishCredentials(Runnable update) {
        boolean previouslyPublishing = publishingCredentials.get();
        publishingCredentials.set(true);
        try {
            update.run();
        } finally {
            if (!previouslyPublishing) {
                publishingCredentials.remove();
            }
        }
    }

    @Override
    public Map<String, Object> getPreferences() {
        Map<String, Object> result = new HashMap<>();
        allBindings.forEach(binding -> result.put(binding.preferencesKey, getObject(binding.property())));
        return result;
    }

    private Object getObject(Observable observable) {
        return switch (observable) {
            case BooleanProperty booleanProperty ->
                    booleanProperty.get();
            case IntegerProperty integerProperty ->
                    integerProperty.get();
            case DoubleProperty doubleProperty ->
                    doubleProperty.get();
            case StringProperty stringProperty ->
                    stringProperty.get();
            case ObservableList<?> observableList ->
                    observableList;
            case ObservableSet<?> observableSet ->
                    observableSet;
            case ObservableMap<?, ?> observableMap ->
                    observableMap;
            case ObjectProperty<?> objectProperty ->
                    objectProperty.get();
            case null,
                 default ->
                    null;
        };
    }

    @Override
    public Map<String, Object> getDefaults() {
        Map<String, Object> result = new HashMap<>();
        allBindings.forEach(binding -> result.put(binding.preferencesKey, binding.defaultValue()));
        return result;
    }

    /// Returns a list of Strings stored by key+N with N being an incrementing number
    protected List<String> getSeries(String key) {
        int i = 0;
        List<String> series = new ArrayList<>();
        String item;
        while (!StringUtil.isBlank(item = get(key + i, null))) {
            series.add(item);
            i++;
        }
        return series;
    }

    /// Removes all entries keyed by prefix+number, where number is equal to or higher
    /// than the given number.
    ///
    /// @param number or higher.
    protected void purgeSeries(String prefix, int number) {
        int n = number;
        while (get(prefix + n, null) != null) {
            remove(prefix + n);
            n++;
        }
    }

    /// Exports Preferences to an XML file.
    ///
    /// @param path Path to export to
    @Override
    public void exportPreferences(Path path) throws JabRefException {
        LOGGER.debug("Exporting preferences {}", path.toAbsolutePath());
        try (OutputStream os = Files.newOutputStream(path)) {
            preferencesNode.exportSubtree(os);
        } catch (BackingStoreException
                 | IOException ex) {
            throw new JabRefException(
                    "Could not export preferences",
                    Localization.lang("Could not export preferences"),
                    ex);
        }
    }

    /// Clear all preferences.
    ///
    /// @throws BackingStoreException if JabRef is unable to write to the registry/the preference storage
    @Override
    public void clear() throws BackingStoreException {
        boolean wasResettingIsolatedNode = resettingIsolatedNode;
        resettingIsolatedNode = !resetsGlobalStores;
        try {
            if (resetsGlobalStores) {
                clearGlobalStores();
            }
            clearPreferencesNode();
        } finally {
            resettingIsolatedNode = wasResettingIsolatedNode;
        }
    }

    private void clearGlobalStores() throws BackingStoreException {
        clearTruststoreFromCustomCertificates();
        clearCustomFetcherKeys();
        clearAiApiKeys();
        getSharedDatabasePreferences().clearAllConnections();
    }

    private void clearPreferencesNode() throws BackingStoreException {
        clearAllBibEntryTypes();
        removeDeclinedCustomEntryTypes();
        clearCitationKeyPatterns();
        preferencesNode.clear();

        initializeAll();

        allBindings.forEach(binding -> binding.resetToDefaults().run());

        // CiteDrive preferences are not registered in allBindings (they persist via the keyring), so reset them explicitly.
        getCiteDrivePreferences().setAll(CiteDrivePreferences.getDefault());
    }

    /// Imports Preferences from an XML file.
    ///
    /// @param path Path of file to import from
    /// @throws JabRefException thrown if importing the preferences failed due to an InvalidPreferencesFormatException or an IOException
    @Override
    public void importPreferences(Path path) throws JabRefException {
        // The bundle metadata describes the local keyring rather than the source of the XML file.
        Optional<String> localBundleNames = Optional.ofNullable(preferencesNode.get(FETCHER_CUSTOM_KEY_BUNDLE_NAMES, null));
        Optional<String> localAiBundleIds = Optional.ofNullable(preferencesNode.get(AI_SAVED_API_KEY_IDS, null));
        importPreferencesToBackingStore(path);
        localBundleNames.ifPresentOrElse(
                value -> put(FETCHER_CUSTOM_KEY_BUNDLE_NAMES, value),
                () -> remove(FETCHER_CUSTOM_KEY_BUNDLE_NAMES));
        localAiBundleIds.ifPresentOrElse(
                value -> put(AI_SAVED_API_KEY_IDS, value),
                () -> remove(AI_SAVED_API_KEY_IDS));

        initializeAll();

        // [impl->req~keyring.api-key-import~1]
        replayingImportedPreferences = true;
        try {
            allBindings.forEach(binding -> binding.importFromStore().run());

            // CiteDrive preferences are not registered in allBindings (the token lives in the keyring), so reload them explicitly.
            getCiteDrivePreferences().setAll(getCiteDrivePreferencesFromBackingStore(CiteDrivePreferences.getDefault()));
        } finally {
            replayingImportedPreferences = false;
        }

        // The XML supplies metadata only. Keep the local bundle when persistence is enabled.
        if (!getImporterPreferences().shouldPersistCustomKeys()) {
            clearCustomFetcherKeys();
        }
    }

    /// Instantiates every preference group so its bindings are registered in [#allBindings] before a bulk reset/import
    /// runs. Overridden by subclasses to additionally register their own preference groups.
    protected void initializeAll() {
        getInternalPreferences();
        getFieldPreferences();
        getFilePreferences();
        getProxyPreferences();
        getLibraryPreferences();
        getDOIPreferences();
        getOwnerPreferences();
        getTimestampPreferences();
        getRemotePreferences();
        getPushToApplicationPreferences();
        getAbbreviationPreferences();
        getGitPreferences();
        getSSLPreferences();
        getBibEntryPreferences();
        getCitationKeyPatternPreferences();
        getAutoLinkPreferences();
        getExportPreferences();
        getCleanupPreferences();
        getLastFilesOpenedPreferences();
        getAiPreferences();
        getOcrPreferences();
        getSearchPreferences();
        getXmpPreferences();
        getProtectedTermsPreferences();
        getNameFormatterPreferences();
        getImporterPreferences();
        getGrobidPreferences();
        getOpenOfficePreferences(JournalAbbreviationLoader.loadRepository(getAbbreviationPreferences()));
    }

    private void importPreferencesToBackingStore(Path path) throws JabRefException {
        LOGGER.debug("Importing preferences {}", path.toAbsolutePath());
        // Importing merges into the current preferences, but the declined decisions must come from the imported file only.
        // They are restored if the file cannot be imported.
        Set<String> declinedBeforeImport = getDeclinedCustomEntryTypes();
        removeDeclinedCustomEntryTypes();
        try (InputStream is = Files.newInputStream(path)) {
            Preferences.importPreferences(is);
        } catch (InvalidPreferencesFormatException | IOException ex) {
            removeDeclinedCustomEntryTypes();
            addDeclinedCustomEntryTypes(declinedBeforeImport);
            throw new JabRefException(
                    "Could not import preferences",
                    Localization.lang("Could not import preferences"),
                    ex);
        }
    }

    private void removeDeclinedCustomEntryTypes() {
        try {
            preferencesNode.node(DECLINED_CUSTOM_ENTRY_TYPES).removeNode();
        } catch (BackingStoreException e) {
            LOGGER.info("Clearing declined custom entry types failed.", e);
        }
    }

    protected Language getLanguage() {
        return Language.getLanguageFor(get(LANGUAGE, Locale.getDefault().getLanguage()));
    }

    // region JournalAbbreviationPreferences
    @Override
    public AbbreviationPreferences getAbbreviationPreferences() {
        if (abbreviationPreferences != null) {
            return abbreviationPreferences;
        }

        AbbreviationPreferences defaultValues = AbbreviationPreferences.getDefault();

        abbreviationPreferences = new AbbreviationPreferences(
                convertStringToList(get(EXTERNAL_JOURNAL_LISTS, convertListToString(defaultValues.getExternalJournalLists()))),
                getBoolean(USE_AMS_FJOURNAL, defaultValues.useFJournalFieldProperty().get()),
                getBoolean(ENABLE_MSC_KEYWORD_DESCRIPTIONS, defaultValues.shouldEnableMscKeywordDescriptions())
        );

        abbreviationPreferences.setUseBuiltInJournalList(getBoolean(USE_BUILT_IN_JOURNAL_LIST, true));
        bindBoolean(abbreviationPreferences.useBuiltInJournalListProperty(), USE_BUILT_IN_JOURNAL_LIST, true);

        abbreviationPreferences.setDisabledExternalJournalLists(convertStringToList(get(DISABLED_EXTERNAL_JOURNAL_LISTS,
                convertListToString(defaultValues.getDisabledExternalJournalLists()))));
        bindCustomList(abbreviationPreferences.getDisabledExternalJournalLists(), DISABLED_EXTERNAL_JOURNAL_LISTS, defaultValues.getDisabledExternalJournalLists(),
                JabRefCliPreferences::convertListToString, JabRefCliPreferences::convertStringToList);

        bindCustomList(abbreviationPreferences.getExternalJournalLists(), EXTERNAL_JOURNAL_LISTS, defaultValues.getExternalJournalLists(),
                JabRefCliPreferences::convertListToString, JabRefCliPreferences::convertStringToList);
        bindBoolean(abbreviationPreferences.useFJournalFieldProperty(), USE_AMS_FJOURNAL, defaultValues.useFJournalFieldProperty().get());
        bindBoolean(abbreviationPreferences.shouldEnableMscKeywordDescriptionsProperty(), ENABLE_MSC_KEYWORD_DESCRIPTIONS, defaultValues.shouldEnableMscKeywordDescriptions());

        return abbreviationPreferences;
    }
    // endregion

    // region PushToApplicationPreferences
    public PushToApplicationPreferences getPushToApplicationPreferences() {
        if (pushToApplicationPreferences != null) {
            return pushToApplicationPreferences;
        }

        PushToApplicationPreferences defaultValues = PushToApplicationPreferences.getDefault();

        pushToApplicationPreferences = new PushToApplicationPreferences(
                get(PUSH_TO_APPLICATION, defaultValues.getActiveApplicationName()),
                readPushToApplicationPath(defaultValues.getCommandPaths()),
                get(PUSH_EMACS_ADDITIONAL_PARAMETERS, defaultValues.getEmacsArguments()),
                get(PUSH_VIM_SERVER, defaultValues.getVimServer()),
                CitationCommandString.from(get(PUSH_CITE_COMMAND, defaultValues.getCiteCommand().toString()))
        );

        bindString(pushToApplicationPreferences.activeApplicationNameProperty(), PUSH_TO_APPLICATION, defaultValues.getActiveApplicationName());
        bindString(pushToApplicationPreferences.emacsArgumentsProperty(), PUSH_EMACS_ADDITIONAL_PARAMETERS, defaultValues.getEmacsArguments());
        bindString(pushToApplicationPreferences.vimServerProperty(), PUSH_VIM_SERVER, defaultValues.getVimServer());
        bindObject(pushToApplicationPreferences.citeCommandProperty(), PUSH_CITE_COMMAND, defaultValues.getCiteCommand(),
                CitationCommandString::toString, CitationCommandString::from);

        // Command paths are persisted under per-application keys (see storePushToApplicationPath), not under a single preferences key
        this.<String, String>bindMap(pushToApplicationPreferences.getCommandPaths(), PUSH_APPLICATIONS_PATHS_KEY, defaultValues.getCommandPaths(),
                this::storePushToApplicationPath, this::readPushToApplicationPath);

        return pushToApplicationPreferences;
    }

    /// An empty string is used as the default value to ensure that an installation of a tool leads to the new path
    /// (instead of leaving the empty one). Reason: an empty string is returned by org.jabref.gui.desktop.os.Windows.
    /// detectProgramPath if the program is not found. That path is stored in the preferences.
    private Map<String, String> readPushToApplicationPath(Map<String, String> defaults) {
        Map<String, String> commands = new HashMap<>();

        PUSH_APPLICATIONS_PATHS.forEach((app, key) -> {
            String value = get(key, defaults.getOrDefault(key, ""));
            commands.put(app.getDisplayName(), value);
        });

        return commands;
    }

    private void storePushToApplicationPath(MapChangeListener.Change<? extends String, ? extends String> change) {
        // is only for the preferences and therefore is okay to throw NoSuchElementException
        PushApplications app = PushApplications.getApplicationByDisplayName(change.getKey()).get();
        String key = PUSH_APPLICATIONS_PATHS.get(app);

        if (key == null) {
            return;
        }

        if (change.wasRemoved() || (change.wasAdded() && "".equals(change.getValueAdded()))) {
            remove(key);
        } else if (change.wasAdded()) {
            put(key, change.getValueAdded());
        }
    }
    // endregion

    // region CustomEntryTypes
    @Override
    public BibEntryTypesManager getCustomEntryTypesRepository() {
        BibEntryTypesManager bibEntryTypesManager = new BibEntryTypesManager();
        EnumSet.allOf(BibDatabaseMode.class).forEach(mode ->
                bibEntryTypesManager.addCustomOrModifiedTypes(getBibEntryTypes(mode), mode));
        return bibEntryTypesManager;
    }

    private List<BibEntryType> getBibEntryTypes(BibDatabaseMode bibDatabaseMode) {
        Map<String, BibEntryType> storedEntryTypes = new HashMap<>();
        addEntryTypesFromPreferences(getPrefsNodeForCustomizedEntryTypesV2(bibDatabaseMode), storedEntryTypes, true, "v2");
        addEntryTypesFromPreferences(getPrefsNodeForCustomizedEntryTypes(bibDatabaseMode), storedEntryTypes, false, "v1");
        return new ArrayList<>(storedEntryTypes.values());
    }

    private void addEntryTypesFromPreferences(Preferences prefsNode,
                                              Map<String, BibEntryType> storedEntryTypes,
                                              boolean allowOverWrite,
                                              String versionLabel) {
        try {
            Arrays.stream(prefsNode.keys())
                  .map(key -> prefsNode.get(key, null))
                  .filter(Objects::nonNull)
                  .forEach(typeString -> MetaDataParser.parseCustomEntryType(typeString).ifPresent(entryType -> {
                      String entryTypeName = entryType.getType().getName();
                      if (allowOverWrite) {
                          storedEntryTypes.put(entryTypeName, entryType);
                      } else {
                          storedEntryTypes.putIfAbsent(entryTypeName, entryType);
                      }
                  }));
        } catch (BackingStoreException e) {
            LOGGER.info("Parsing customized entry types ({}) failed.", versionLabel, e);
        }
    }

    private void clearAllBibEntryTypes() {
        for (BibDatabaseMode mode : BibDatabaseMode.values()) {
            clearBibEntryTypes(mode);
        }
    }

    private void clearBibEntryTypes(BibDatabaseMode mode) {
        try {
            Preferences v1Node = getPrefsNodeForCustomizedEntryTypes(mode);
            v1Node.clear();
            v1Node.flush();
            Preferences v2Node = getPrefsNodeForCustomizedEntryTypesV2(mode);
            v2Node.clear();
            v2Node.flush();
        } catch (BackingStoreException e) {
            LOGGER.error("Resetting customized entry types failed.", e);
        }
    }

    @Override
    public void storeCustomEntryTypesRepository(BibEntryTypesManager entryTypesManager) {
        clearAllBibEntryTypes();
        storeBibEntryTypes(entryTypesManager.getAllCustomizedTypes(BibDatabaseMode.BIBTEX), BibDatabaseMode.BIBTEX);
        storeBibEntryTypes(entryTypesManager.getAllCustomizedTypes(BibDatabaseMode.BIBLATEX), BibDatabaseMode.BIBLATEX);
    }

    private void storeBibEntryTypes(Collection<BibEntryType> bibEntryTypes, BibDatabaseMode bibDatabaseMode) {
        Preferences prefsNodev1 = getPrefsNodeForCustomizedEntryTypes(bibDatabaseMode);
        Preferences prefsNodev2 = getPrefsNodeForCustomizedEntryTypesV2(bibDatabaseMode);

        try {
            // clear old custom types
            clearBibEntryTypes(bibDatabaseMode);

            // store current custom types
            bibEntryTypes.forEach(type -> prefsNodev1.put(type.getType().getName(), MetaDataSerializer.serializeCustomEntryTypes(type)));
            bibEntryTypes.forEach(type -> prefsNodev2.put(type.getType().getName(), MetaDataSerializer.serializeCustomEntryTypesV2(type)));

            prefsNodev1.flush();
            prefsNodev2.flush();
        } catch (BackingStoreException e) {
            LOGGER.info("Updating stored custom entry types failed.", e);
        }
    }

    @Override
    public Set<String> getDeclinedCustomEntryTypes() {
        try {
            return Set.of(preferencesNode.node(DECLINED_CUSTOM_ENTRY_TYPES).keys());
        } catch (BackingStoreException e) {
            LOGGER.info("Reading declined custom entry types failed.", e);
            return Set.of();
        }
    }

    /// Stores each fingerprint as a key without a value: a key is limited to 80 characters, a value to 8192.
    @Override
    public void addDeclinedCustomEntryTypes(Collection<String> declinedEntryTypes) {
        Preferences node = preferencesNode.node(DECLINED_CUSTOM_ENTRY_TYPES);
        declinedEntryTypes.forEach(declined -> node.put(declined, ""));
        try {
            node.flush();
        } catch (BackingStoreException e) {
            LOGGER.info("Storing declined custom entry types failed.", e);
        }
    }

    private Preferences getPrefsNodeForCustomizedEntryTypes(BibDatabaseMode mode) {
        return mode == BibDatabaseMode.BIBTEX
               ? preferencesNode.node(CUSTOMIZED_BIBTEX_TYPES)
               : preferencesNode.node(CUSTOMIZED_BIBLATEX_TYPES);
    }

    private Preferences getPrefsNodeForCustomizedEntryTypesV2(BibDatabaseMode mode) {
        return mode == BibDatabaseMode.BIBTEX
               ? preferencesNode.node(CUSTOMIZED_BIBTEX_TYPES_V2)
               : preferencesNode.node(CUSTOMIZED_BIBLATEX_TYPES_V2);
    }
    // endregion

    // region LibraryPreferences
    @Override
    public LibraryPreferences getLibraryPreferences() {
        if (libraryPreferences != null) {
            return libraryPreferences;
        }

        LibraryPreferences defaultValues = LibraryPreferences.getDefault();

        libraryPreferences = new LibraryPreferences(
                getBoolean(LIBRARY_BIBLATEX_DEFAULT_MODE, defaultValues.getDefaultBibDatabaseMode() == BibDatabaseMode.BIBLATEX) ? BibDatabaseMode.BIBLATEX : BibDatabaseMode.BIBTEX,
                getBoolean(LIBRARY_REFORMAT_ON_SAVE_AND_EXPORT, defaultValues.shouldAlwaysReformatOnSave()),
                getBoolean(LIBRARY_AUTO_SAVE, defaultValues.shouldAutoSave()),
                getBoolean(LIBRARY_SYNCHRONIZE_WITH_FILE, defaultValues.shouldSynchronizeWithFile()),
                getBoolean(LIBRARY_MERGE_CONFLICTED_COPIES, defaultValues.shouldMergeConflictedCopies()),
                getBoolean(LIBRARY_ADD_IMPORTED_ENTRIES, defaultValues.shouldAddImportedEntries()),
                get(LIBRARY_ADD_IMPORTED_ENTRIES_GROUP_NAME, defaultValues.getAddImportedEntriesGroupName()));

        // defaultBibDatabaseMode is persisted as a single boolean: BIBLATEX owns the key, BIBTEX is the implicit (false) value.
        bindExclusiveFlags(libraryPreferences.defaultBibDatabaseModeProperty(),
                defaultValues.getDefaultBibDatabaseMode(),
                BibDatabaseMode.BIBTEX,
                Map.entry(LIBRARY_BIBLATEX_DEFAULT_MODE, BibDatabaseMode.BIBLATEX));
        bindBoolean(libraryPreferences.alwaysReformatOnSaveProperty(), LIBRARY_REFORMAT_ON_SAVE_AND_EXPORT, defaultValues.shouldAlwaysReformatOnSave());
        bindBoolean(libraryPreferences.autoSaveProperty(), LIBRARY_AUTO_SAVE, defaultValues.shouldAutoSave());
        bindBoolean(libraryPreferences.synchronizeWithFileProperty(), LIBRARY_SYNCHRONIZE_WITH_FILE, defaultValues.shouldSynchronizeWithFile());
        bindBoolean(libraryPreferences.mergeConflictedCopiesProperty(), LIBRARY_MERGE_CONFLICTED_COPIES, defaultValues.shouldMergeConflictedCopies());
        bindBoolean(libraryPreferences.addImportedEntriesProperty(), LIBRARY_ADD_IMPORTED_ENTRIES, defaultValues.shouldAddImportedEntries());
        bindString(libraryPreferences.addImportedEntriesGroupNameProperty(), LIBRARY_ADD_IMPORTED_ENTRIES_GROUP_NAME, defaultValues.getAddImportedEntriesGroupName());

        return libraryPreferences;
    }
    // endregion

    // region DOIPreferences
    @Override
    public DOIPreferences getDOIPreferences() {
        if (doiPreferences != null) {
            return doiPreferences;
        }

        DOIPreferences defaultValues = DOIPreferences.getDefault();

        doiPreferences = new DOIPreferences(
                getBoolean(DOI_USE_CUSTOM_URI, defaultValues.shouldUseCustom()),
                get(DOI_BASE_URI, defaultValues.getDefaultBaseURI()));

        bindBoolean(doiPreferences.useCustomProperty(), DOI_USE_CUSTOM_URI, defaultValues.shouldUseCustom());
        bindString(doiPreferences.defaultBaseURIProperty(), DOI_BASE_URI, defaultValues.getDefaultBaseURI());

        return doiPreferences;
    }
    // endregion

    // region OwnerPreferences
    @Override
    public OwnerPreferences getOwnerPreferences() {
        if (ownerPreferences != null) {
            return ownerPreferences;
        }

        OwnerPreferences defaultValues = OwnerPreferences.getDefault();

        ownerPreferences = new OwnerPreferences(
                getBoolean(OWNER_ENABLE, defaultValues.shouldUseOwner()),
                get(OWNER_DEFAULT, defaultValues.getDefaultOwner()),
                getBoolean(OWNER_OVERWRITE, defaultValues.shouldOverwriteOwner()));

        bindBoolean(ownerPreferences.useOwnerProperty(), OWNER_ENABLE, defaultValues.shouldUseOwner());
        bindCustom(ownerPreferences.defaultOwnerProperty(), OWNER_DEFAULT, defaultValues.getDefaultOwner(),
                (_, _, newValue) -> {
                    put(OWNER_DEFAULT, newValue);
                    getInternalPreferences().setUserHostInfo(OS.getUserHostInfo(newValue));
                },
                () -> {
                    String owner = get(OWNER_DEFAULT, defaultValues.getDefaultOwner());
                    ownerPreferences.defaultOwnerProperty().set(owner);
                    getInternalPreferences().setUserHostInfo(OS.getUserHostInfo(owner));
                },
                () -> {
                    ownerPreferences.defaultOwnerProperty().set(defaultValues.getDefaultOwner());
                    getInternalPreferences().setUserHostInfo(OS.getUserHostInfo(defaultValues.getDefaultOwner()));
                });
        bindBoolean(ownerPreferences.overwriteOwnerProperty(), OWNER_OVERWRITE, defaultValues.shouldOverwriteOwner());

        return ownerPreferences;
    }
    // endregion

    // region TimestampPreferences
    @Override
    public TimestampPreferences getTimestampPreferences() {
        if (timestampPreferences != null) {
            return timestampPreferences;
        }

        TimestampPreferences defaultValues = TimestampPreferences.getDefault();

        timestampPreferences = new TimestampPreferences(
                getBoolean(TIMESTAMP_ADD_CREATION_DATE, defaultValues.shouldAddCreationDate()),
                getBoolean(TIMESTAMP_ADD_MODIFICATION_DATE, defaultValues.shouldAddModificationDate()),

                // legacy pre-5.3 fields for library cleanups
                getBoolean(TIMESTAMP_DEPRECATED_UPDATE, defaultValues.shouldUpdateTimestamp()),
                FieldFactory.parseField(get(TIMESTAMP_DEPRECATED_FIELD, defaultValues.getTimestampField().getName())),
                get(TIMESTAMP_DEPRECATED_FORMAT, defaultValues.getTimestampFormat()));

        bindBoolean(timestampPreferences.addCreationDateProperty(), TIMESTAMP_ADD_CREATION_DATE, defaultValues.shouldAddCreationDate());
        bindBoolean(timestampPreferences.addModificationDateProperty(), TIMESTAMP_ADD_MODIFICATION_DATE, defaultValues.shouldAddModificationDate());

        return timestampPreferences;
    }
    // endregion

    // region RemotePreferences
    @Override
    public RemotePreferences getRemotePreferences() {
        if (remotePreferences != null) {
            return remotePreferences;
        }

        RemotePreferences defaultValues = RemotePreferences.getDefault();

        remotePreferences = new RemotePreferences(
                getBoolean(SERVER_REMOTE_ENABLE, defaultValues.shouldEnableRemoteServer()),
                getInt(SERVER_REMOTE_PORT, defaultValues.getRemoteServerPort()),
                getBoolean(SERVER_HTTP_ENABLE, defaultValues.shouldEnableHttpServer()),
                getInt(SERVER_HTTP_PORT, defaultValues.getHttpServerPort()),
                getBoolean(SERVER_LANGUAGE_ENABLE, defaultValues.shouldEnableLanguageServer()),
                getInt(SERVER_LANGUAGE_PORT, defaultValues.getLanguageServerPort()),
                getBoolean(SERVER_DIRECT_HTTP_IMPORT, defaultValues.directHttpImport()));

        bindInt(remotePreferences.remoteServerPortProperty(), SERVER_REMOTE_PORT, defaultValues.getRemoteServerPort());
        bindBoolean(remotePreferences.enableRemoteServerProperty(), SERVER_REMOTE_ENABLE, defaultValues.shouldEnableRemoteServer());
        bindInt(remotePreferences.httpServerPortProperty(), SERVER_HTTP_PORT, defaultValues.getHttpServerPort());
        bindBoolean(remotePreferences.enableHttpServerProperty(), SERVER_HTTP_ENABLE, defaultValues.shouldEnableHttpServer());
        bindInt(remotePreferences.languageServerPortProperty(), SERVER_LANGUAGE_PORT, defaultValues.getLanguageServerPort());
        bindBoolean(remotePreferences.enableLanguageServerProperty(), SERVER_LANGUAGE_ENABLE, defaultValues.shouldEnableLanguageServer());
        bindBoolean(remotePreferences.directHttpImportProperty(), SERVER_DIRECT_HTTP_IMPORT, defaultValues.directHttpImport());

        return remotePreferences;
    }
    // endregion

    // region ProxyPreferences
    @Override
    public ProxyPreferences getProxyPreferences() {
        if (proxyPreferences != null) {
            return proxyPreferences;
        }

        ProxyPreferences defaultValues = ProxyPreferences.getDefault();
        boolean persistPassword = getBoolean(PROXY_PERSIST_PASSWORD, defaultValues.shouldPersistPassword());

        proxyPreferences = new ProxyPreferences(
                getBoolean(PROXY_USE, defaultValues.shouldUseProxy()),
                get(PROXY_HOSTNAME, defaultValues.getHostname()),
                get(PROXY_PORT, defaultValues.getPort()),
                getBoolean(PROXY_USE_AUTHENTICATION, defaultValues.shouldUseAuthentication()),
                get(PROXY_USERNAME, defaultValues.getUsername()),
                persistPassword ? readKeyring(KeyringSlot.PROXY_PASSWORD).orElse(defaultValues.getPassword())
                                : defaultValues.getPassword(),
                persistPassword);

        bindBoolean(proxyPreferences.useProxyProperty(), PROXY_USE, defaultValues.shouldUseProxy());
        bindString(proxyPreferences.hostnameProperty(), PROXY_HOSTNAME, defaultValues.getHostname());
        bindString(proxyPreferences.portProperty(), PROXY_PORT, defaultValues.getPort());
        bindBoolean(proxyPreferences.useAuthenticationProperty(), PROXY_USE_AUTHENTICATION, defaultValues.shouldUseAuthentication());
        bindString(proxyPreferences.usernameProperty(), PROXY_USERNAME, defaultValues.getUsername());
        bindToKeyring(proxyPreferences.passwordProperty(), KeyringSlot.PROXY_PASSWORD, proxyPreferences::shouldPersistPassword);
        bindCustom(proxyPreferences.persistPasswordProperty(), PROXY_PERSIST_PASSWORD, defaultValues.shouldPersistPassword(),
                (_, _, newValue) -> {
                    putBoolean(PROXY_PERSIST_PASSWORD, newValue);
                    if (!publishingCredentials.get() && !newValue) {
                        writeKeyring(KeyringSlot.PROXY_PASSWORD, "");
                    }
                },
                () -> {
                    boolean shouldPersist = getBoolean(PROXY_PERSIST_PASSWORD, defaultValues.shouldPersistPassword());
                    proxyPreferences.persistPasswordProperty().set(shouldPersist);
                    proxyPreferences.passwordProperty().set(
                            shouldPersist ? readKeyring(KeyringSlot.PROXY_PASSWORD).orElse(defaultValues.getPassword())
                                          : defaultValues.getPassword());
                },
                () -> {
                    proxyPreferences.persistPasswordProperty().set(defaultValues.shouldPersistPassword());
                    proxyPreferences.passwordProperty().set(defaultValues.getPassword());
                });

        return proxyPreferences;
    }
    // endregion

    // region SSLPreferences
    @Override
    public SSLPreferences getSSLPreferences() {
        if (sslPreferences != null) {
            return sslPreferences;
        }

        SSLPreferences defaultValues = SSLPreferences.getDefault();

        sslPreferences = new SSLPreferences(
                Path.of(get(SSL_TRUSTSTORE_PATH, defaultValues.getTruststorePath().toString())));

        bindObject(sslPreferences.truststorePathProperty(), SSL_TRUSTSTORE_PATH, defaultValues.getTruststorePath(),
                Path::toString, Path::of);

        return sslPreferences;
    }
    // endregion

    // region CitationKeyPatternPreferences
    @Override
    public CitationKeyPatternPreferences getCitationKeyPatternPreferences() {
        if (citationKeyPatternPreferences != null) {
            return citationKeyPatternPreferences;
        }

        CitationKeyPatternPreferences defaultValues = CitationKeyPatternPreferences.getDefault();

        citationKeyPatternPreferences = new CitationKeyPatternPreferences(
                getBoolean(CITATION_KEY_TRANSLITERATE_FIELDS, defaultValues.shouldTransliterateFieldsForCitationKey()),
                getBoolean(CITATION_KEY_AVOID_OVERWRITING, defaultValues.shouldAvoidOverwriteCiteKey()),
                getBoolean(CITATION_KEY_WARN_BEFORE_OVERWRITE, defaultValues.shouldWarnBeforeOverwriteCiteKey()),
                getBoolean(CITATION_KEY_GENERATE_BEFORE_SAVING, defaultValues.shouldGenerateCiteKeysBeforeSaving()),
                readExclusiveFlags(defaultValues.getKeySuffix(),
                        CitationKeyPatternPreferences.KeySuffix.SECOND_WITH_B,
                        Map.entry(CITATION_KEY_GEN_ALWAYS_ADD_LETTER, CitationKeyPatternPreferences.KeySuffix.ALWAYS),
                        Map.entry(CITATION_KEY_GEN_FIRST_LETTER_A, CitationKeyPatternPreferences.KeySuffix.SECOND_WITH_A)),
                get(CITATION_KEY_PATTERN_REGEX, defaultValues.getKeyPatternRegex()),
                get(CITATION_KEY_PATTERN_REPLACEMENT, defaultValues.getKeyPatternReplacement()),
                get(CITATION_KEY_UNWANTED_CHARACTERS, defaultValues.getUnwantedCharacters()),
                getGlobalCitationKeyPattern(defaultValues),
                getBibEntryPreferences().keywordSeparatorProperty());

        bindBoolean(citationKeyPatternPreferences.shouldTransliterateFieldsForCitationKeyProperty(), CITATION_KEY_TRANSLITERATE_FIELDS, defaultValues.shouldTransliterateFieldsForCitationKey());
        bindBoolean(citationKeyPatternPreferences.shouldAvoidOverwriteCiteKeyProperty(), CITATION_KEY_AVOID_OVERWRITING, defaultValues.shouldAvoidOverwriteCiteKey());
        bindBoolean(citationKeyPatternPreferences.shouldWarnBeforeOverwriteCiteKeyProperty(), CITATION_KEY_WARN_BEFORE_OVERWRITE, defaultValues.shouldWarnBeforeOverwriteCiteKey());
        bindBoolean(citationKeyPatternPreferences.shouldGenerateCiteKeysBeforeSavingProperty(), CITATION_KEY_GENERATE_BEFORE_SAVING, defaultValues.shouldGenerateCiteKeysBeforeSaving());
        bindString(citationKeyPatternPreferences.keyPatternRegexProperty(), CITATION_KEY_PATTERN_REGEX, defaultValues.getKeyPatternRegex());
        bindString(citationKeyPatternPreferences.keyPatternReplacementProperty(), CITATION_KEY_PATTERN_REPLACEMENT, defaultValues.getKeyPatternReplacement());
        bindString(citationKeyPatternPreferences.unwantedCharactersProperty(), CITATION_KEY_UNWANTED_CHARACTERS, defaultValues.getUnwantedCharacters());

        // KeySuffix is persisted across two boolean keys; SECOND_WITH_B owns no key (the absence of both).
        bindExclusiveFlags(citationKeyPatternPreferences.keySuffixProperty(),
                defaultValues.getKeySuffix(),
                CitationKeyPatternPreferences.KeySuffix.SECOND_WITH_B,
                Map.entry(CITATION_KEY_GEN_ALWAYS_ADD_LETTER, CitationKeyPatternPreferences.KeySuffix.ALWAYS),
                Map.entry(CITATION_KEY_GEN_FIRST_LETTER_A, CitationKeyPatternPreferences.KeySuffix.SECOND_WITH_A));

        // KeyPatterns are persisted in a dedicated child node, so they need a custom binding.
        bindCustom(citationKeyPatternPreferences.keyPatternsProperty(), CITATION_KEY_DEFAULT_PATTERN, defaultValues.getKeyPatterns(),
                (_, _, newValue) -> storeGlobalCitationKeyPattern(newValue),
                () -> citationKeyPatternPreferences.keyPatternsProperty().set(getGlobalCitationKeyPattern(defaultValues)),
                () -> citationKeyPatternPreferences.keyPatternsProperty().set(defaultValues.getKeyPatterns()));

        return citationKeyPatternPreferences;
    }

    // region: CiteDrive Preferences
    @Override
    public CiteDrivePreferences getCiteDrivePreferences() {
        if (citeDrivePreferences != null) {
            return citeDrivePreferences;
        }

        citeDrivePreferences = getCiteDrivePreferencesFromBackingStore(CiteDrivePreferences.getDefault());

        EasyBind.listen(citeDrivePreferences.persistRefreshTokenProperty(), (_, _, newValue) -> {
            putBoolean(CITE_DRIVE_PERSIST_TOKEN, newValue);
            if (!publishingCredentials.get()) {
                setCiteDriveToken(newValue ? citeDrivePreferences.getRefreshToken() : null);
            }
        });

        EasyBind.listen(citeDrivePreferences.enabledProperty(), (_, _, newValue) -> putBoolean(CITE_DRIVE_ENABLED, newValue));
        EasyBind.listen(citeDrivePreferences.apiBaseUrlProperty(), (_, _, newValue) -> put(CITE_DRIVE_API_BASE_URL, newValue));
        EasyBind.listen(citeDrivePreferences.appBaseUrlProperty(), (_, _, newValue) -> put(CITE_DRIVE_APP_BASE_URL, newValue));

        EasyBind.listen(citeDrivePreferences.getRefreshTokenProperty(), (_, _, newValue) -> {
            if (!publishingCredentials.get() && citeDrivePreferences.shouldPersistRefreshToken()) {
                setCiteDriveToken(newValue);
            }
        });

        return citeDrivePreferences;
    }

    @Override
    public Optional<CredentialSave> prepareCiteDriveTokenSave(String apiBaseUrl, CredentialPersistence persistence) {
        CiteDrivePreferences citeDrive = getCiteDrivePreferences();
        boolean persist = persistence == CredentialPersistence.SAVE;
        boolean wasPersisted = citeDrive.shouldPersistRefreshToken();
        boolean serverChanged = !apiBaseUrl.equals(citeDrive.getApiBaseUrl());
        if (!serverChanged && persist == wasPersisted) {
            return Optional.empty();
        }
        if (persist && !serverChanged) {
            return Optional.of(prepareCiteDrivePersistence(citeDrive, apiBaseUrl, false));
        }

        return Optional.of(() -> {
            if (wasPersisted) {
                try {
                    KeyringUtil.clearCiteDriveToken();
                } catch (Exception ex) {
                    throw new JabRefException("Could not clear CiteDrive token from keyring", ex);
                }
            }
            return CredentialCommit.of(() -> publishCredentials(() -> {
                citeDrive.setPersistRefreshToken(persist);
                citeDrive.setApiBaseUrl(apiBaseUrl);
            }));
        });
    }

    private CredentialSave prepareCiteDrivePersistence(CiteDrivePreferences citeDrive, String apiBaseUrl, boolean wroteToken) {
        return () -> {
            Optional<RefreshToken> token = Optional.ofNullable(citeDrive.getRefreshToken());
            try {
                if (token.isPresent()) {
                    KeyringUtil.writeCiteDriveToken(serializeCiteDriveToken(token.orElseThrow(), apiBaseUrl));
                } else if (wroteToken) {
                    KeyringUtil.clearCiteDriveToken();
                }
            } catch (Exception ex) {
                throw new JabRefException("Could not save CiteDrive token in keyring", ex);
            }
            return () -> {
                synchronized (citeDrive) {
                    if (!token.equals(Optional.ofNullable(citeDrive.getRefreshToken()))) {
                        return Optional.of(prepareCiteDrivePersistence(citeDrive, apiBaseUrl, token.isPresent()));
                    }
                    publishCredentials(() -> citeDrive.setPersistRefreshToken(true));
                    return Optional.empty();
                }
            };
        };
    }

    private CiteDrivePreferences getCiteDrivePreferencesFromBackingStore(CiteDrivePreferences defaults) {
        boolean persistToken = getBoolean(CITE_DRIVE_PERSIST_TOKEN, defaults.shouldPersistRefreshToken());
        String apiBaseUrl = get(CITE_DRIVE_API_BASE_URL, defaults.getApiBaseUrl());
        return new CiteDrivePreferences(
                getBoolean(CITE_DRIVE_ENABLED, defaults.isEnabled()),
                persistToken ? getCiteDriveToken(apiBaseUrl) : null,
                persistToken,
                apiBaseUrl,
                get(CITE_DRIVE_APP_BASE_URL, defaults.getAppBaseUrl())
        );
    }

    /// The refresh token lives in the system keyring only: never in the preferences, which can be exported as plain text
    private @Nullable RefreshToken getCiteDriveToken(String apiBaseUrl) {
        if (resettingIsolatedNode) {
            return null;
        }
        try {
            return parseCiteDriveToken(KeyringUtil.readCiteDriveToken(), apiBaseUrl);
        } catch (PasswordAccessException _) {
            LOGGER.debug("No CiteDrive token stored in keyring");
        } catch (Exception ex) {
            LOGGER.warn("Unable to read CiteDrive token from keyring", ex);
        }
        return null;
    }

    /// If the keyring is not available, the token is kept in memory only (login needed after restart)
    private void setCiteDriveToken(@Nullable RefreshToken refreshToken) {
        if (resettingIsolatedNode) {
            return;
        }
        try {
            if (refreshToken == null) {
                KeyringUtil.clearCiteDriveToken();
            } else {
                KeyringUtil.writeCiteDriveToken(serializeCiteDriveToken(refreshToken, citeDrivePreferences.getApiBaseUrl()));
            }
        } catch (PasswordAccessException _) {
            LOGGER.debug("No CiteDrive token stored in keyring, nothing to remove");
        } catch (Exception ex) {
            LOGGER.warn("Unable to update CiteDrive token in keyring", ex);
        }
    }

    static String serializeCiteDriveToken(RefreshToken refreshToken, String apiBaseUrl) {
        JSONObject json = refreshToken.toJSONObject();
        json.put("api_base_url", apiBaseUrl);
        return json.toJSONString();
    }

    // [impl->req~citedrive.credentials.server~1]
    static @Nullable RefreshToken parseCiteDriveToken(@Nullable String json, String apiBaseUrl) {
        if (StringUtil.isBlank(json)) {
            return null;
        }

        try {
            JSONObject jsonObject = (JSONObject) new JSONParser(JSONParser.MODE_PERMISSIVE).parse(json);
            if (!apiBaseUrl.equals(jsonObject.get("api_base_url"))) {
                return null;
            }
            return RefreshToken.parse(jsonObject);
        } catch (ParseException | net.minidev.json.parser.ParseException e) {
            LOGGER.warn("Invalid CiteDrive refresh token JSON", e);
            return null;
        }
    }
    // endRegion: CiteDrive Preferences

    private @NonNull GlobalCitationKeyPatterns getGlobalCitationKeyPattern(CitationKeyPatternPreferences defaults) {
        GlobalCitationKeyPatterns citationKeyPattern = GlobalCitationKeyPatterns.fromPattern(
                get(CITATION_KEY_DEFAULT_PATTERN, defaults.getKeyPatterns().getDefaultValue().stringRepresentation()));
        Preferences preferences = preferencesNode.node(CITATION_KEY_PATTERNS_NODE);
        try {
            String[] keys = preferences.keys();
            for (String key : keys) {
                citationKeyPattern.addCitationKeyPattern(
                        EntryTypeFactory.parse(key),
                        preferences.get(key, null));
            }
        } catch (BackingStoreException ex) {
            LOGGER.info("BackingStoreException in JabRefPreferences.getKeyPattern", ex);
        }

        return citationKeyPattern;
    }

    // public for use in PreferenceMigrations
    public void storeGlobalCitationKeyPattern(GlobalCitationKeyPatterns pattern) {
        if ((pattern.getDefaultValue() == null)
                || pattern.getDefaultValue().equals(CitationKeyPattern.NULL_CITATION_KEY_PATTERN)) {
            put(CITATION_KEY_DEFAULT_PATTERN, "");
        } else {
            put(CITATION_KEY_DEFAULT_PATTERN, pattern.getDefaultValue().stringRepresentation());
        }

        // Store overridden definitions in Preferences.
        Preferences preferences = preferencesNode.node(CITATION_KEY_PATTERNS_NODE);
        try {
            preferences.clear(); // We remove all old entries.
        } catch (BackingStoreException ex) {
            LOGGER.info("BackingStoreException in JabRefPreferences::putKeyPattern", ex);
        }

        for (EntryType entryType : pattern.getAllKeys()) {
            if (!pattern.isDefaultValue(entryType)) {
                // first entry in the map is the full pattern
                preferences.put(entryType.getName(), pattern.getValue(entryType).stringRepresentation());
            }
        }
    }

    private void clearCitationKeyPatterns() throws BackingStoreException {
        Preferences preferences = preferencesNode.node(CITATION_KEY_PATTERNS_NODE);
        preferences.clear();
    }
    // endregion

    // region BibEntryPreferences
    @Override
    public BibEntryPreferences getBibEntryPreferences() {
        if (bibEntryPreferences != null) {
            return bibEntryPreferences;
        }

        BibEntryPreferences defaultValues = BibEntryPreferences.getDefault();

        bibEntryPreferences = new BibEntryPreferences(
                get(KEYWORD_SEPARATOR, String.valueOf(defaultValues.getKeywordSeparator())).charAt(0),
                get(IMPORT_KEYWORD_DELIMITERS, defaultValues.getImportKeywordDelimiters()),
                BibEntryPreferences.ImportDelimiterParsingStrategy.valueOf(get(
                        IMPORT_KEYWORD_DELIMITER_PARSING_STRATEGY,
                        defaultValues.getImportDelimiterParsingStrategy().name())));

        bindObject(bibEntryPreferences.keywordSeparatorProperty(), KEYWORD_SEPARATOR, defaultValues.getKeywordSeparator(),
                String::valueOf, separator -> separator.charAt(0));
        bindString(bibEntryPreferences.importKeywordDelimitersProperty(), IMPORT_KEYWORD_DELIMITERS, defaultValues.getImportKeywordDelimiters());
        bindObject(bibEntryPreferences.importDelimiterParsingStrategyProperty(),
                IMPORT_KEYWORD_DELIMITER_PARSING_STRATEGY,
                defaultValues.getImportDelimiterParsingStrategy(),
                BibEntryPreferences.ImportDelimiterParsingStrategy::name,
                BibEntryPreferences.ImportDelimiterParsingStrategy::valueOf);

        return bibEntryPreferences;
    }
    // endregion

    // region InternalPreferences
    @Override
    public InternalPreferences getInternalPreferences() {
        if (internalPreferences != null) {
            return internalPreferences;
        }

        InternalPreferences defaultValues = InternalPreferences.getDefault();

        internalPreferences = new InternalPreferences(
                Version.parse(get(VERSION_IGNORED_UPDATE, defaultValues.getIgnoredVersion().toString())),
                getBoolean(VERSION_CHECK_ENABLED, defaultValues.isVersionCheckEnabled()),
                getPath(PREFS_EXPORT_PATH, defaultValues.getLastPreferencesExportPath()),
                // userHostInfo is derived from the owner and persisted/restored by the OwnerPreferences binding
                OS.getUserHostInfo(get(OWNER_DEFAULT, OwnerPreferences.getDefault().getDefaultOwner())),
                getBoolean(MEMORY_STICK_MODE, defaultValues.isMemoryStickMode()));

        bindObject(internalPreferences.ignoredVersionProperty(), VERSION_IGNORED_UPDATE, defaultValues.getIgnoredVersion(),
                Version::toString, Version::parse);
        bindBoolean(internalPreferences.versionCheckEnabledProperty(), VERSION_CHECK_ENABLED, defaultValues.isVersionCheckEnabled());
        bindCustom(internalPreferences.lastPreferencesExportPathProperty(), PREFS_EXPORT_PATH, defaultValues.getLastPreferencesExportPath(),
                (_, _, newValue) -> put(PREFS_EXPORT_PATH, newValue.toString()),
                () -> internalPreferences.lastPreferencesExportPathProperty().set(getPath(PREFS_EXPORT_PATH, defaultValues.getLastPreferencesExportPath())),
                () -> internalPreferences.lastPreferencesExportPathProperty().set(defaultValues.getLastPreferencesExportPath()));
        bindCustom(internalPreferences.memoryStickModeProperty(), MEMORY_STICK_MODE, defaultValues.isMemoryStickMode(),
                (_, _, newValue) -> {
                    putBoolean(MEMORY_STICK_MODE, newValue);
                    if (!newValue) {
                        try {
                            Files.deleteIfExists(Path.of("jabref.xml"));
                        } catch (IOException e) {
                            LOGGER.warn("Error accessing filesystem", e);
                        }
                    }
                },
                () -> internalPreferences.memoryStickModeProperty().set(getBoolean(MEMORY_STICK_MODE, defaultValues.isMemoryStickMode())),
                () -> internalPreferences.memoryStickModeProperty().set(defaultValues.isMemoryStickMode()));

        return internalPreferences;
    }
    // endregion

    // region FieldPreferences
    @Override
    public FieldPreferences getFieldPreferences() {
        if (fieldPreferences != null) {
            return fieldPreferences;
        }

        FieldPreferences defaultValues = FieldPreferences.getDefault();

        fieldPreferences = new FieldPreferences(
                !getBoolean(DO_NOT_RESOLVE_STRINGS, !defaultValues.shouldResolveStrings()),
                List.copyOf(FieldFactory.parseFieldList(get(RESOLVE_STRINGS_FOR_FIELDS,
                        FieldFactory.serializeFieldsList(defaultValues.getResolvableFields())))),
                List.copyOf(FieldFactory.parseFieldList(get(NON_WRAPPABLE_FIELDS,
                        FieldFactory.serializeFieldsList(defaultValues.getNonWrappableFields())))));

        bindBooleanInverted(fieldPreferences.resolveStringsProperty(), DO_NOT_RESOLVE_STRINGS, defaultValues.shouldResolveStrings());
        bindCustomList(fieldPreferences.getResolvableFields(), RESOLVE_STRINGS_FOR_FIELDS, List.copyOf(defaultValues.getResolvableFields()),
                FieldFactory::serializeFieldsList, FieldFactory::parseFieldList);
        bindCustomList(fieldPreferences.getNonWrappableFields(), NON_WRAPPABLE_FIELDS, List.copyOf(defaultValues.getNonWrappableFields()),
                FieldFactory::serializeFieldsList, FieldFactory::parseFieldList);

        return fieldPreferences;
    }
    // endregion

    // region (Linked)FilePreferences
    @Override
    public FilePreferences getFilePreferences() {
        if (filePreferences != null) {
            return filePreferences;
        }

        FilePreferences defaultValues = FilePreferences.getDefault();

        filePreferences = new FilePreferences(
                getInternalPreferences().getUserAndHostInfoProperty(),
                getPath(FILES_MAIN_DIRECTORY, defaultValues.mainFileDirectoryProperty().get()),
                getBoolean(FILES_STORE_RELATIVE_TO_BIB, defaultValues.shouldStoreFilesRelativeToBibFile()),
                getBoolean(FILES_AUTO_RENAME_ON_CHANGE, defaultValues.shouldAutoRenameFilesOnChange()),
                get(FILES_IMPORT_NAMEPATTERN, defaultValues.getFileNamePattern()),
                get(FILES_IMPORT_DIRPATTERN, defaultValues.getFileDirectoryPattern()),
                getBoolean(FILES_DOWNLOAD_LINKED, defaultValues.shouldDownloadLinkedFiles()),
                getBoolean(IMPORT_DIALOG_DOWNLOAD_LINKED_FILES, defaultValues.shouldImportDialogDownloadLinkedFiles()),
                getBoolean(FILES_FULLTEXT_INDEX, defaultValues.shouldFulltextIndexLinkedFiles()),
                getPath(FILES_WORKING_DIRECTORY, defaultValues.getWorkingDirectory()),
                getBoolean(BACKUP_ENABLED, defaultValues.shouldCreateBackup()),
                // Backups should sit in the data directory, because a backup file should survive cache cleanups
                getPath(BACKUP_DIRECTORY, defaultValues.getBackupDirectory()),
                getBoolean(FILES_CONFIRM_DELETE_LINKED, defaultValues.confirmDeleteLinkedFile()),
                getBoolean(FILES_TRASH_INSTEAD_OF_DELETE, defaultValues.moveToTrash()),
                getBoolean(FILES_ADJUST_FILE_LINKS_ON_TRANSFER, defaultValues.shouldAdjustFileLinksOnTransfer()),
                getBoolean(FILES_COPY_LINKED_FILES_ON_TRANSFER, defaultValues.shouldCopyLinkedFilesOnTransfer()),
                getBoolean(FILES_MOVE_LINKED_FILES_ON_TRANSFER, defaultValues.shouldMoveLinkedFilesOnTransfer()),
                getBoolean(FILES_KEEP_DOWNLOAD_URL, defaultValues.shouldKeepDownloadUrl()),
                getPath(FILES_LAST_USED_DIRECTORY, defaultValues.getLastUsedDirectory()),
                getBoolean(FILES_OPEN_FILE_EXPLORER_IN_FILE_DIRECTORY, defaultValues.shouldOpenFileExplorerInFileDirectory()),
                getBoolean(FILES_OPEN_FILE_EXPLORER_IN_LAST_USED_DIRECTORY, defaultValues.shouldOpenFileExplorerInLastUsedDirectory()));

        bindPath(filePreferences.mainFileDirectoryProperty(), FILES_MAIN_DIRECTORY, defaultValues.mainFileDirectoryProperty().get());
        bindBoolean(filePreferences.storeFilesRelativeToBibFileProperty(), FILES_STORE_RELATIVE_TO_BIB, defaultValues.shouldStoreFilesRelativeToBibFile());
        bindBoolean(filePreferences.autoRenameFilesOnChangeProperty(), FILES_AUTO_RENAME_ON_CHANGE, defaultValues.shouldAutoRenameFilesOnChange());
        bindString(filePreferences.fileNamePatternProperty(), FILES_IMPORT_NAMEPATTERN, defaultValues.getFileNamePattern());
        bindString(filePreferences.fileDirectoryPatternProperty(), FILES_IMPORT_DIRPATTERN, defaultValues.getFileDirectoryPattern());
        bindBoolean(filePreferences.downloadLinkedFilesProperty(), FILES_DOWNLOAD_LINKED, defaultValues.shouldDownloadLinkedFiles());
        bindBoolean(filePreferences.importDialogDownloadLinkedFilesProperty(), IMPORT_DIALOG_DOWNLOAD_LINKED_FILES, defaultValues.shouldImportDialogDownloadLinkedFiles());
        bindBoolean(filePreferences.fulltextIndexLinkedFilesProperty(), FILES_FULLTEXT_INDEX, defaultValues.shouldFulltextIndexLinkedFiles());
        bindPath(filePreferences.workingDirectoryProperty(), FILES_WORKING_DIRECTORY, defaultValues.getWorkingDirectory());
        bindBoolean(filePreferences.createBackupProperty(), BACKUP_ENABLED, defaultValues.shouldCreateBackup());
        bindPath(filePreferences.backupDirectoryProperty(), BACKUP_DIRECTORY, defaultValues.getBackupDirectory());
        bindBoolean(filePreferences.confirmDeleteLinkedFileProperty(), FILES_CONFIRM_DELETE_LINKED, defaultValues.confirmDeleteLinkedFile());
        bindBoolean(filePreferences.moveToTrashProperty(), FILES_TRASH_INSTEAD_OF_DELETE, defaultValues.moveToTrash());
        bindBoolean(filePreferences.adjustFileLinksOnTransferProperty(), FILES_ADJUST_FILE_LINKS_ON_TRANSFER, defaultValues.shouldAdjustFileLinksOnTransfer());
        bindBoolean(filePreferences.copyLinkedFilesOnTransferProperty(), FILES_COPY_LINKED_FILES_ON_TRANSFER, defaultValues.shouldCopyLinkedFilesOnTransfer());
        bindBoolean(filePreferences.moveLinkedFilesOnTransferPropertyProperty(), FILES_MOVE_LINKED_FILES_ON_TRANSFER, defaultValues.shouldMoveLinkedFilesOnTransfer());
        bindBoolean(filePreferences.shouldKeepDownloadUrlProperty(), FILES_KEEP_DOWNLOAD_URL, defaultValues.shouldKeepDownloadUrl());
        bindPath(filePreferences.lastUsedDirectoryProperty(), FILES_LAST_USED_DIRECTORY, defaultValues.getLastUsedDirectory());
        bindBoolean(filePreferences.openFileExplorerInFileDirectoryProperty(), FILES_OPEN_FILE_EXPLORER_IN_FILE_DIRECTORY, defaultValues.shouldOpenFileExplorerInFileDirectory());
        bindBoolean(filePreferences.openFileExplorerInLastUsedDirectoryProperty(), FILES_OPEN_FILE_EXPLORER_IN_LAST_USED_DIRECTORY, defaultValues.shouldOpenFileExplorerInLastUsedDirectory());

        return filePreferences;
    }
    // endregion

    // region AutoLinkPreferences
    @Override
    public AutoLinkPreferences getAutoLinkPreferences() {
        if (autoLinkPreferences != null) {
            return autoLinkPreferences;
        }

        AutoLinkPreferences defaultValues = AutoLinkPreferences.getDefault();

        // citationKeyDependency is persisted across two boolean keys; START owns no key (the absence of both).
        autoLinkPreferences = new AutoLinkPreferences(
                readExclusiveFlags(defaultValues.getCitationKeyDependency(),
                        AutoLinkPreferences.CitationKeyDependency.START,
                        Map.entry(AUTOLINK_EXACT_KEY_ONLY, AutoLinkPreferences.CitationKeyDependency.EXACT),
                        Map.entry(AUTOLINK_USE_REG_EXP_SEARCH_KEY, AutoLinkPreferences.CitationKeyDependency.REGEX)),
                get(AUTOLINK_REG_EXP_SEARCH_EXPRESSION_KEY, defaultValues.getRegularExpression()),
                getBoolean(ASK_AUTO_NAMING_PDFS_AGAIN, defaultValues.shouldAskAutoNamingPdfs()),
                bibEntryPreferences.keywordSeparatorProperty());

        bindExclusiveFlags(autoLinkPreferences.citationKeyDependencyProperty(),
                defaultValues.getCitationKeyDependency(), AutoLinkPreferences.CitationKeyDependency.START,
                Map.entry(AUTOLINK_EXACT_KEY_ONLY, AutoLinkPreferences.CitationKeyDependency.EXACT),
                Map.entry(AUTOLINK_USE_REG_EXP_SEARCH_KEY, AutoLinkPreferences.CitationKeyDependency.REGEX));
        bindString(autoLinkPreferences.regularExpressionProperty(), AUTOLINK_REG_EXP_SEARCH_EXPRESSION_KEY, defaultValues.getRegularExpression());
        bindBoolean(autoLinkPreferences.askAutoNamingPdfsProperty(), ASK_AUTO_NAMING_PDFS_AGAIN, defaultValues.shouldAskAutoNamingPdfs());

        return autoLinkPreferences;
    }
    // endregion

    // region ExportPreferences
    @Override
    public ExportPreferences getExportPreferences() {
        if (exportPreferences != null) {
            return exportPreferences;
        }

        ExportPreferences defaultValues = ExportPreferences.getDefault();

        exportPreferences = new ExportPreferences(
                get(LAST_USED_EXPORT, defaultValues.getLastExportExtension()),
                Path.of(get(EXPORT_WORKING_DIRECTORY, defaultValues.getExportWorkingDirectory().toString())),
                getExportSaveOrder(defaultValues.getExportSaveOrder()),
                getCustomExportFormats(defaultValues.getCustomExporters()));

        bindString(exportPreferences.lastExportExtensionProperty(), LAST_USED_EXPORT, defaultValues.getLastExportExtension());
        bindObject(exportPreferences.exportWorkingDirectoryProperty(), EXPORT_WORKING_DIRECTORY, defaultValues.getExportWorkingDirectory(),
                Path::toString, Path::of);
        // exportSaveOrder is persisted across several backing-store keys, so it needs a custom binding.
        bindCustom(exportPreferences.exportSaveOrderProperty(), EXPORT_PRIMARY_SORT_FIELD, defaultValues.getExportSaveOrder(),
                (_, _, newValue) -> storeExportSaveOrder(newValue),
                () -> exportPreferences.exportSaveOrderProperty().set(getExportSaveOrder(defaultValues.getExportSaveOrder())),
                () -> exportPreferences.exportSaveOrderProperty().set(defaultValues.getExportSaveOrder()));
        // customExporters are persisted as a numbered series, so they need a delegated list binding.
        bindCustomList(exportPreferences.getCustomExporters(), CUSTOM_EXPORT_FORMAT, defaultValues.getCustomExporters(),
                this::storeCustomExportFormats,
                () -> getCustomExportFormats(defaultValues.getCustomExporters()));

        return exportPreferences;
    }

    protected SaveOrder getExportSaveOrder(SaveOrder defaults) {
        List<SaveOrder.SortCriterion> defaultCriteria = defaults.getSortCriteria();
        List<SaveOrder.SortCriterion> sortCriteria = new ArrayList<>();

        // OpenRewrite requires strange rewritings, ideally should follow the pattern for SECONDARY and TERTIARY
        String defaultPrimaryField = defaultCriteria.isEmpty() ? "" : defaultCriteria.getFirst().field().getName();
        boolean defaultPrimaryDesc = !defaultCriteria.isEmpty() && defaultCriteria.getFirst().descending();
        String primaryField = get(EXPORT_PRIMARY_SORT_FIELD, defaultPrimaryField);
        if (!"".equals(primaryField)) {
            sortCriteria.add(new SaveOrder.SortCriterion(FieldFactory.parseField(primaryField), getBoolean(EXPORT_PRIMARY_SORT_DESCENDING, defaultPrimaryDesc)));
        }

        String defaultSecondaryField = defaultCriteria.size() >= 2 ? defaultCriteria.get(1).field().getName() : "";
        boolean defaultSecondaryDesc = defaultCriteria.size() >= 2 && defaultCriteria.get(1).descending();
        String secondaryField = get(EXPORT_SECONDARY_SORT_FIELD, defaultSecondaryField);
        if (!"".equals(secondaryField)) {
            sortCriteria.add(new SaveOrder.SortCriterion(FieldFactory.parseField(secondaryField), getBoolean(EXPORT_SECONDARY_SORT_DESCENDING, defaultSecondaryDesc)));
        }

        String defaultTertiaryField = defaultCriteria.size() >= 3 ? defaultCriteria.get(2).field().getName() : "";
        boolean defaultTertiaryDesc = defaultCriteria.size() >= 3 && defaultCriteria.get(2).descending();
        String tertiaryField = get(EXPORT_TERTIARY_SORT_FIELD, defaultTertiaryField);
        if (!"".equals(tertiaryField)) {
            sortCriteria.add(new SaveOrder.SortCriterion(FieldFactory.parseField(tertiaryField), getBoolean(EXPORT_TERTIARY_SORT_DESCENDING, defaultTertiaryDesc)));
        }

        return new SaveOrder(
                SaveOrder.OrderType.fromBooleans(
                        getBoolean(EXPORT_IN_SPECIFIED_ORDER, defaults.getOrderType() == SaveOrder.OrderType.SPECIFIED),
                        getBoolean(EXPORT_IN_ORIGINAL_ORDER, defaults.getOrderType() == SaveOrder.OrderType.ORIGINAL)),
                sortCriteria
        );
    }

    private void storeExportSaveOrder(SaveOrder saveOrder) {
        putBoolean(EXPORT_IN_ORIGINAL_ORDER, saveOrder.getOrderType() == SaveOrder.OrderType.ORIGINAL);
        putBoolean(EXPORT_IN_SPECIFIED_ORDER, saveOrder.getOrderType() == SaveOrder.OrderType.SPECIFIED);

        long saveOrderCount = saveOrder.getSortCriteria().size();
        if (saveOrderCount >= 1) {
            put(EXPORT_PRIMARY_SORT_FIELD, saveOrder.getSortCriteria().getFirst().field().getName());
            putBoolean(EXPORT_PRIMARY_SORT_DESCENDING, saveOrder.getSortCriteria().getFirst().descending());
        } else {
            put(EXPORT_PRIMARY_SORT_FIELD, "");
            putBoolean(EXPORT_PRIMARY_SORT_DESCENDING, false);
        }
        if (saveOrderCount >= 2) {
            put(EXPORT_SECONDARY_SORT_FIELD, saveOrder.getSortCriteria().get(1).field().getName());
            putBoolean(EXPORT_SECONDARY_SORT_DESCENDING, saveOrder.getSortCriteria().get(1).descending());
        } else {
            put(EXPORT_SECONDARY_SORT_FIELD, "");
            putBoolean(EXPORT_SECONDARY_SORT_DESCENDING, false);
        }
        if (saveOrderCount >= 3) {
            put(EXPORT_TERTIARY_SORT_FIELD, saveOrder.getSortCriteria().get(2).field().getName());
            putBoolean(EXPORT_TERTIARY_SORT_DESCENDING, saveOrder.getSortCriteria().get(2).descending());
        } else {
            put(EXPORT_TERTIARY_SORT_FIELD, "");
            putBoolean(EXPORT_TERTIARY_SORT_DESCENDING, false);
        }
    }

    @Override
    public SelfContainedSaveConfiguration getSelfContainedExportConfiguration() {
        SaveOrder exportSaveOrder = getExportSaveOrder(ExportPreferences.getDefault().getExportSaveOrder());
        SelfContainedSaveOrder saveOrder = switch (exportSaveOrder.getOrderType()) {
            case TABLE -> {
                LOGGER.warn("Table sort order requested, but JabRef is in CLI mode. Falling back to default save order");
                yield SaveOrder.getDefaultSaveOrder();
            }
            case SPECIFIED ->
                    SelfContainedSaveOrder.of(exportSaveOrder);
            case ORIGINAL ->
                    SaveOrder.getDefaultSaveOrder();
        };

        return new SelfContainedSaveConfiguration(
                saveOrder, false, BibDatabaseWriter.SaveType.WITH_JABREF_META_DATA, getLibraryPreferences()
                .shouldAlwaysReformatOnSave());
    }

    private List<TemplateExporter> getCustomExportFormats(List<TemplateExporter> defaults) {
        LayoutFormatterPreferences layoutPreferences = getLayoutFormatterPreferences();
        SelfContainedSaveConfiguration saveConfiguration = getSelfContainedExportConfiguration();
        List<TemplateExporter> formatters = new ArrayList<>();

        List<String> rawFormats = getSeries(CUSTOM_EXPORT_FORMAT);
        if (rawFormats.isEmpty()) {
            return defaults;
        }

        for (String format : rawFormats) {
            List<String> formatData = convertStringToList(format);
            TemplateExporter exporter = new TemplateExporter(
                    formatData.get(EXPORTER_NAME_INDEX),
                    formatData.get(EXPORTER_FILENAME_INDEX),
                    formatData.get(EXPORTER_EXTENSION_INDEX),
                    layoutPreferences,
                    saveConfiguration.getSelfContainedSaveOrder());
            exporter.setCustomExport(true);
            formatters.add(exporter);
        }
        return formatters;
    }

    private void storeCustomExportFormats(List<TemplateExporter> exporters) {
        if (exporters.isEmpty()) {
            purgeSeries(CUSTOM_EXPORT_FORMAT, 0);
        } else {
            for (int i = 0; i < exporters.size(); i++) {
                List<String> exporterData = new ArrayList<>();
                exporterData.addFirst(exporters.get(i).getName());
                exporterData.add(EXPORTER_FILENAME_INDEX, exporters.get(i).getLayoutFileName());
                // Only stores the first extension associated with FileType
                exporterData.add(EXPORTER_EXTENSION_INDEX, exporters.get(i).getFileType().getExtensions().getFirst());
                putStringList(CUSTOM_EXPORT_FORMAT + i, exporterData);
            }
            purgeSeries(CUSTOM_EXPORT_FORMAT, exporters.size());
        }
    }
    // endregion

    // region CleanupPreferences
    @Override
    public CleanupPreferences getCleanupPreferences() {
        if (cleanupPreferences != null) {
            return cleanupPreferences;
        }

        CleanupPreferences defaultValues = CleanupPreferences.getDefault();

        cleanupPreferences = new CleanupPreferences(
                getCleanupActiveJobs(defaultValues.getActiveJobs()),
                getCleanupFieldFormatters(defaultValues.getFieldFormatterCleanups()));

        // activeJobs is persisted as a single string list, removing the key entirely when empty.
        bindSet(cleanupPreferences.getObservableActiveJobs(), CLEANUP_JOBS, defaultValues.getActiveJobs(),
                activeJobs -> {
                    if (activeJobs.isEmpty()) {
                        remove(CLEANUP_JOBS);
                    } else {
                        putStringList(CLEANUP_JOBS, activeJobs.stream()
                                                              .map(Enum::name)
                                                              .collect(Collectors.toList()));
                    }
                },
                () -> getCleanupActiveJobs(defaultValues.getActiveJobs()));

        // fieldFormatterCleanups is persisted across two backing-store keys, so it needs a custom binding.
        bindCustom(cleanupPreferences.fieldFormatterCleanupsProperty(), CLEANUP_FIELD_FORMATTERS_ENABLED, defaultValues.getFieldFormatterCleanups(),
                (_, _, newValue) -> {
                    putBoolean(CLEANUP_FIELD_FORMATTERS_ENABLED, newValue.isEnabled());
                    put(CLEANUP_FIELD_FORMATTERS, FieldFormatterCleanupActions.getMetaDataString(newValue.getConfiguredActions(), OS.NEWLINE));
                },
                () -> cleanupPreferences.setFieldFormatterCleanups(getCleanupFieldFormatters(defaultValues.getFieldFormatterCleanups())),
                () -> cleanupPreferences.setFieldFormatterCleanups(defaultValues.getFieldFormatterCleanups()));

        return cleanupPreferences;
    }

    private Set<CleanupPreferences.CleanupStep> getCleanupActiveJobs(Set<CleanupPreferences.CleanupStep> defaults) {
        if (!hasKey(CLEANUP_JOBS)) {
            return EnumSet.copyOf(defaults);
        }
        Set<CleanupPreferences.CleanupStep> parsed = getStringList(CLEANUP_JOBS).stream()
                                                                                .map(CleanupPreferences.CleanupStep::safeValueOf)
                                                                                .flatMap(Optional::stream)
                                                                                .collect(Collectors.toSet());
        return parsed.isEmpty() ? EnumSet.noneOf(CleanupPreferences.CleanupStep.class) : EnumSet.copyOf(parsed);
    }

    private FieldFormatterCleanupActions getCleanupFieldFormatters(FieldFormatterCleanupActions defaults) {
        return new FieldFormatterCleanupActions(
                getBoolean(CLEANUP_FIELD_FORMATTERS_ENABLED, defaults.isEnabled()),
                FieldFormatterCleanupMapper.parseActions(
                        StringUtil.unifyLineBreaks(get(
                                        CLEANUP_FIELD_FORMATTERS,
                                        FieldFormatterCleanupActions.getMetaDataString(defaults.getConfiguredActions(), OS.NEWLINE)),
                                ""))
        );
    }
    // endregion

    // region LastFilesOpenedPreferences
    @Override
    public LastFilesOpenedPreferences getLastFilesOpenedPreferences() {
        if (lastFilesOpenedPreferences != null) {
            return lastFilesOpenedPreferences;
        }

        LastFilesOpenedPreferences defaultValues = LastFilesOpenedPreferences.getDefault();

        lastFilesOpenedPreferences = new LastFilesOpenedPreferences(
                getStringList(LAST_EDITED).stream().map(Path::of).toList(),
                getPath(LAST_FOCUSED, defaultValues.getLastFocusedFile()),
                getStringList(LAST_SHARED_DATABASES),
                FileHistory.of(getStringList(RECENT_DATABASES).stream().map(Path::of).toList()));

        bindPathList(lastFilesOpenedPreferences.getLastFilesOpened(), LAST_EDITED, defaultValues.getLastFilesOpened());
        bindPathList(lastFilesOpenedPreferences.getFileHistory(), RECENT_DATABASES, defaultValues.getFileHistory());
        bindPath(lastFilesOpenedPreferences.lastFocusedFileProperty(), LAST_FOCUSED, defaultValues.getLastFocusedFile());
        bindCustomList(lastFilesOpenedPreferences.getLastSharedDatabasesOpened(), LAST_SHARED_DATABASES, defaultValues.getLastSharedDatabasesOpened(),
                JabRefCliPreferences::convertListToString, JabRefCliPreferences::convertStringToList);

        // Preferences reach the disk at a regular shutdown only. Opening or saving a library is rare enough to write the
        // store through right away, so that a killed JabRef still lists the library under "Recent libraries".
        lastFilesOpenedPreferences.getFileHistory().addListener((ListChangeListener<Path>) _ -> flushBackingStore());

        return lastFilesOpenedPreferences;
    }

    /// Kept in its own preferences node rather than bound to keys of this one, see [SharedDatabasePreferences]
    @Override
    public SharedDatabasePreferences getSharedDatabasePreferences() {
        if (sharedDatabasePreferences == null) {
            sharedDatabasePreferences = new SharedDatabasePreferences();
        }
        return sharedDatabasePreferences;
    }
    // endregion

    // region AiPreferences
    @Override
    public AiPreferences getAiPreferences() {
        if (aiPreferences != null) {
            return aiPreferences;
        }

        AiPreferences defaultValues = AiPreferences.getDefault();
        migrateLegacyAiResponseEngineKind(defaultValues);
        migrateEmbeddingModelName(defaultValues);
        AiPreferencesMigration.migrate(
                this,
                providerType -> resettingIsolatedNode ? "" : keyring().readLegacyAiApiKey(providerType),
                this::storeMigratedAiApiKeys
        );

        aiPreferences = new AiPreferences(
                getBoolean(AI_ENABLED, defaultValues.getAiEnabled()),
                getBoolean(AI_AUTO_GENERATE_EMBEDDINGS, defaultValues.getAutoGenerateEmbeddings()),
                getBoolean(AI_AUTO_GENERATE_SUMMARIES, defaultValues.getAutoGenerateSummaries()),
                getAiProviders(),
                getAiAgents(),
                get(AI_DEFAULT_AGENT_ID, defaultValues.getDefaultAgentId()),
                getAiApiKeysFromKeyring(),
                EmbeddingProviderType.safeValueOf(get(AI_EMBEDDING_PROVIDER_TYPE, defaultValues.getEmbeddingProviderType().name())),
                get(AI_EMBEDDING_MODEL, defaultValues.getEmbeddingModel()),
                getInt(AI_EMBEDDING_MAX_CHUNK_SIZE, defaultValues.getEmbeddingMaxChunkSize()),
                get(AI_EMBEDDING_API_BASE_URL, defaultValues.getEmbeddingApiBaseUrl()),
                SummarizatorKind.safeValueOf(get(AI_SUMMARIZATOR_KIND, defaultValues.getSummarizatorKind().name())),
                TokenEstimatorKind.safeValueOf(get(AI_TOKEN_ESTIMATOR_KIND, defaultValues.getTokenEstimatorKind().name())),
                ResponseEngineKind.safeValueOf(get(AI_RESPONSE_ENGINE_KIND, defaultValues.getResponseEngineKind().name())),
                DocumentSplitterKind.safeValueOf(get(AI_DOCUMENT_SPLITTER_KIND, defaultValues.getDocumentSplitterKind().name())),
                getInt(AI_DOCUMENT_SPLITTER_CHUNK_SIZE, defaultValues.getDocumentSplitterChunkSize()),
                getInt(AI_DOCUMENT_SPLITTER_OVERLAP_SIZE, defaultValues.getDocumentSplitterOverlapSize()),
                get(AI_CHATTING_SYSTEM_MESSAGE_TEMPLATE, defaultValues.getChattingSystemMessageTemplate()),
                get(AI_CHATTING_USER_MESSAGE_TEMPLATE, defaultValues.getChattingUserMessageTemplate()),
                get(AI_SUMMARIZATION_CHUNK_SYSTEM_MESSAGE_TEMPLATE, defaultValues.getSummarizationChunkSystemMessageTemplate()),
                get(AI_SUMMARIZATION_COMBINE_SYSTEM_MESSAGE_TEMPLATE, defaultValues.getSummarizationCombineSystemMessageTemplate()),
                get(AI_SUMMARIZATION_FULL_DOCUMENT_SYSTEM_MESSAGE_TEMPLATE, defaultValues.getSummarizationFullDocumentSystemMessageTemplate()),
                get(AI_CITATION_PARSING_SYSTEM_MESSAGE_TEMPLATE, defaultValues.getCitationParsingSystemMessageTemplate()),
                get(AI_MARKDOWN_CHAT_EXPORT_TEMPLATE, defaultValues.getMarkdownChatExportTemplate()),
                getBoolean(AI_GENERATE_FOLLOW_UP_QUESTIONS, defaultValues.getGenerateFollowUpQuestions()),
                getInt(AI_FOLLOW_UP_QUESTIONS_COUNT, defaultValues.getFollowUpQuestionsCount()),
                get(AI_FOLLOW_UP_QUESTIONS_TEMPLATE, defaultValues.getFollowUpQuestionsTemplate()));

        bindBoolean(aiPreferences.aiEnabledProperty(), AI_ENABLED, defaultValues.getAiEnabled());
        bindBoolean(aiPreferences.autoGenerateEmbeddingsProperty(), AI_AUTO_GENERATE_EMBEDDINGS, defaultValues.getAutoGenerateEmbeddings());
        bindBoolean(aiPreferences.autoGenerateSummariesProperty(), AI_AUTO_GENERATE_SUMMARIES, defaultValues.getAutoGenerateSummaries());

        bindCustomList(aiPreferences.getProviders(), AI_PROVIDERS, defaultValues.getProviders(),
                this::storeAiProviders, this::getAiProviders);
        bindCustomList(aiPreferences.getAgents(), AI_AGENTS, defaultValues.getAgents(),
                this::storeAiAgents, this::getAiAgents);
        bindString(aiPreferences.defaultAgentIdProperty(), AI_DEFAULT_AGENT_ID, defaultValues.getDefaultAgentId());

        bindObject(aiPreferences.embeddingProviderTypeProperty(), AI_EMBEDDING_PROVIDER_TYPE, defaultValues.getEmbeddingProviderType(),
                EmbeddingProviderType::name, EmbeddingProviderType::safeValueOf);
        bindString(aiPreferences.embeddingModelProperty(), AI_EMBEDDING_MODEL, defaultValues.getEmbeddingModel());
        bindInt(aiPreferences.embeddingMaxChunkSizeProperty(), AI_EMBEDDING_MAX_CHUNK_SIZE, defaultValues.getEmbeddingMaxChunkSize());
        bindString(aiPreferences.embeddingApiBaseUrlProperty(), AI_EMBEDDING_API_BASE_URL, defaultValues.getEmbeddingApiBaseUrl());

        bindObject(aiPreferences.summarizatorKindProperty(), AI_SUMMARIZATOR_KIND, defaultValues.getSummarizatorKind(),
                SummarizatorKind::name, SummarizatorKind::safeValueOf);
        bindObject(aiPreferences.tokenEstimatorKindProperty(), AI_TOKEN_ESTIMATOR_KIND, defaultValues.getTokenEstimatorKind(),
                TokenEstimatorKind::name, TokenEstimatorKind::safeValueOf);
        bindObject(aiPreferences.responseEngineKindProperty(), AI_RESPONSE_ENGINE_KIND, defaultValues.getResponseEngineKind(),
                ResponseEngineKind::name, ResponseEngineKind::safeValueOf);

        bindObject(aiPreferences.documentSplitterKindProperty(), AI_DOCUMENT_SPLITTER_KIND, defaultValues.getDocumentSplitterKind(),
                DocumentSplitterKind::name, DocumentSplitterKind::safeValueOf);
        bindInt(aiPreferences.documentSplitterChunkSizeProperty(), AI_DOCUMENT_SPLITTER_CHUNK_SIZE, defaultValues.getDocumentSplitterChunkSize());
        bindInt(aiPreferences.documentSplitterOverlapSizeProperty(), AI_DOCUMENT_SPLITTER_OVERLAP_SIZE, defaultValues.getDocumentSplitterOverlapSize());

        bindString(aiPreferences.chattingSystemMessageTemplateProperty(), AI_CHATTING_SYSTEM_MESSAGE_TEMPLATE, defaultValues.getChattingSystemMessageTemplate());
        bindString(aiPreferences.chattingUserMessageTemplateProperty(), AI_CHATTING_USER_MESSAGE_TEMPLATE, defaultValues.getChattingUserMessageTemplate());
        bindString(aiPreferences.summarizationChunkSystemMessageTemplateProperty(), AI_SUMMARIZATION_CHUNK_SYSTEM_MESSAGE_TEMPLATE, defaultValues.getSummarizationChunkSystemMessageTemplate());
        bindString(aiPreferences.summarizationCombineSystemMessageTemplateProperty(), AI_SUMMARIZATION_COMBINE_SYSTEM_MESSAGE_TEMPLATE, defaultValues.getSummarizationCombineSystemMessageTemplate());
        bindString(aiPreferences.summarizationFullDocumentSystemMessageTemplateProperty(), AI_SUMMARIZATION_FULL_DOCUMENT_SYSTEM_MESSAGE_TEMPLATE, defaultValues.getSummarizationFullDocumentSystemMessageTemplate());
        bindString(aiPreferences.citationParsingSystemMessageTemplateProperty(), AI_CITATION_PARSING_SYSTEM_MESSAGE_TEMPLATE, defaultValues.getCitationParsingSystemMessageTemplate());
        bindString(aiPreferences.markdownChatExportTemplateProperty(), AI_MARKDOWN_CHAT_EXPORT_TEMPLATE, defaultValues.getMarkdownChatExportTemplate());

        bindBoolean(aiPreferences.generateFollowUpQuestionsProperty(), AI_GENERATE_FOLLOW_UP_QUESTIONS, defaultValues.getGenerateFollowUpQuestions());
        bindInt(aiPreferences.followUpQuestionsCountProperty(), AI_FOLLOW_UP_QUESTIONS_COUNT, defaultValues.getFollowUpQuestionsCount());
        bindString(aiPreferences.followUpQuestionsTemplateProperty(), AI_FOLLOW_UP_QUESTIONS_TEMPLATE, defaultValues.getFollowUpQuestionsTemplate());

        return aiPreferences;
    }

    public List<StoredLlmProvider> getAiProviders() {
        List<StoredLlmProvider> result = new ArrayList<>();
        for (int i = 0; hasKey(AI_PROVIDER_ID + i); i++) {
            String id = get(AI_PROVIDER_ID + i, "");
            if (StringUtil.isBlank(id)) {
                continue;
            }
            LlmProviderType type = LlmProviderType.safeValueOf(get(AI_PROVIDER_TYPE + i, LlmProviderType.OPEN_AI.name()));
            String label = get(AI_PROVIDER_LABEL + i, "");
            String apiBaseUrl = get(AI_PROVIDER_API_BASE_URL + i, type.getApiUrl());
            result.add(new StoredLlmProvider(id, label, type, apiBaseUrl));
        }
        return result;
    }

    public void storeAiProviders(List<StoredLlmProvider> providers) {
        for (int i = 0; i < providers.size(); i++) {
            StoredLlmProvider provider = providers.get(i);
            put(AI_PROVIDER_ID + i, provider.id());
            put(AI_PROVIDER_LABEL + i, provider.label());
            put(AI_PROVIDER_TYPE + i, provider.type().name());
            put(AI_PROVIDER_API_BASE_URL + i, provider.apiBaseUrl());
        }
        purgeSeries(AI_PROVIDER_ID, providers.size());
        purgeSeries(AI_PROVIDER_LABEL, providers.size());
        purgeSeries(AI_PROVIDER_TYPE, providers.size());
        purgeSeries(AI_PROVIDER_API_BASE_URL, providers.size());
    }

    public List<StoredAiAgent> getAiAgents() {
        List<StoredAiAgent> result = new ArrayList<>();
        for (int i = 0; hasKey(AI_AGENT_ID + i); i++) {
            String id = get(AI_AGENT_ID + i, "");
            if (StringUtil.isBlank(id)) {
                continue;
            }
            String name = get(AI_AGENT_NAME + i, "");
            String providerId = get(AI_AGENT_PROVIDER_ID + i, "");
            String chatModel = get(AI_AGENT_CHAT_MODEL + i, "");
            String systemPrompt = get(AI_AGENT_SYSTEM_PROMPT + i, "");
            Double temperature = parseTemperature(get(AI_AGENT_TEMPERATURE + i, ""), null);
            int contextWindowSize = getInt(AI_AGENT_CONTEXT_WINDOW_SIZE + i, 65536);
            int ragMaxResultsCount = getInt(AI_AGENT_RAG_MAX_RESULTS_COUNT + i, 10);
            double ragMinScore = getDouble(AI_AGENT_RAG_MIN_SCORE + i, 0.3);
            result.add(new StoredAiAgent(
                    id,
                    name,
                    providerId,
                    chatModel,
                    systemPrompt,
                    temperature,
                    contextWindowSize,
                    ragMaxResultsCount,
                    ragMinScore
            ));
        }
        return result;
    }

    public void storeAiAgents(List<StoredAiAgent> agents) {
        for (int i = 0; i < agents.size(); i++) {
            StoredAiAgent agent = agents.get(i);
            put(AI_AGENT_ID + i, agent.id());
            put(AI_AGENT_NAME + i, agent.name());
            put(AI_AGENT_PROVIDER_ID + i, agent.providerId());
            put(AI_AGENT_CHAT_MODEL + i, agent.chatModel());
            put(AI_AGENT_SYSTEM_PROMPT + i, agent.systemPrompt());
            put(AI_AGENT_TEMPERATURE + i, serializeTemperature(agent.temperature()));
            putInt(AI_AGENT_CONTEXT_WINDOW_SIZE + i, agent.contextWindowSize());
            putInt(AI_AGENT_RAG_MAX_RESULTS_COUNT + i, agent.ragMaxResultsCount());
            putDouble(AI_AGENT_RAG_MIN_SCORE + i, agent.ragMinScore());
        }
        purgeSeries(AI_AGENT_ID, agents.size());
        purgeSeries(AI_AGENT_NAME, agents.size());
        purgeSeries(AI_AGENT_PROVIDER_ID, agents.size());
        purgeSeries(AI_AGENT_CHAT_MODEL, agents.size());
        purgeSeries(AI_AGENT_SYSTEM_PROMPT, agents.size());
        purgeSeries(AI_AGENT_TEMPERATURE, agents.size());
        purgeSeries(AI_AGENT_CONTEXT_WINDOW_SIZE, agents.size());
        purgeSeries(AI_AGENT_RAG_MAX_RESULTS_COUNT, agents.size());
        purgeSeries(AI_AGENT_RAG_MIN_SCORE, agents.size());
    }

    private Map<String, String> getAiApiKeysFromKeyring() {
        if (resettingIsolatedNode || getStringList(AI_SAVED_API_KEY_IDS).isEmpty()) {
            return Map.of();
        }
        return keyring().readAiApiKeys();
    }

    private void storeMigratedAiApiKeys(Map<String, String> migratedKeys, List<LlmProviderType> legacyProvidersToClear) {
        if (resettingIsolatedNode) {
            return;
        }
        try {
            if (!migratedKeys.isEmpty()) {
                keyring().writeAiApiKeys(migratedKeys);
                putStringList(AI_SAVED_API_KEY_IDS, migratedKeys.keySet().stream().sorted().toList());
            }
            keyring().clearLegacyAiApiKeys(legacyProvidersToClear);
        } catch (PasswordAccessException ex) {
            LOGGER.warn("Could not migrate AI API keys to keyring bundle", ex);
        }
    }

    @Override
    public CredentialSave prepareAiApiKeysSave(Map<String, String> apiKeys) {
        Map<String, String> cleanedKeys = new HashMap<>();
        apiKeys.forEach((id, key) -> {
            if (StringUtil.isNotBlank(id) && StringUtil.isNotBlank(key)) {
                cleanedKeys.put(id, key.trim());
            }
        });
        Map<String, String> immutableKeys = Map.copyOf(cleanedKeys);
        boolean mayHaveSavedKeys = !getStringList(AI_SAVED_API_KEY_IDS).isEmpty();
        AiPreferences preferences = getAiPreferences();
        KeyringUtil keyring = keyring();
        return () -> {
            try {
                if (!immutableKeys.isEmpty() || mayHaveSavedKeys) {
                    keyring.writeAiApiKeys(immutableKeys);
                }
            } catch (PasswordAccessException ex) {
                throw new CredentialSaveException(ex, () -> publishCredentials(() -> preferences.setApiKeys(immutableKeys)));
            }
            return CredentialCommit.of(() -> {
                putStringList(AI_SAVED_API_KEY_IDS, immutableKeys.keySet().stream().sorted().toList());
                publishCredentials(() -> preferences.setApiKeys(immutableKeys));
            });
        };
    }

    private void clearAiApiKeys() {
        try {
            if (!getStringList(AI_SAVED_API_KEY_IDS).isEmpty()) {
                keyring().writeAiApiKeys(Map.of());
            }
            putStringList(AI_SAVED_API_KEY_IDS, List.of());
        } catch (PasswordAccessException ex) {
            LOGGER.warn("Could not clear saved AI API keys", ex);
        }
    }

    private void migrateLegacyAiResponseEngineKind(AiPreferences defaultValues) {
        if (!hasKey(AI_RESPONSE_ENGINE_KIND) && hasKey(AI_ANSWER_ENGINE_KIND)) {
            put(AI_RESPONSE_ENGINE_KIND, get(AI_ANSWER_ENGINE_KIND, defaultValues.getResponseEngineKind().name()));
        }
    }

    private void migrateEmbeddingModelName(AiPreferences defaultValues) {
        String currentModel = get(AI_EMBEDDING_MODEL, "");
        if ("SENTENCE_TRANSFORMERS_ALL_MINILM_L12_V2".equalsIgnoreCase(currentModel)) {
            put(AI_EMBEDDING_MODEL, "sentence-transformers/all-MiniLM-L12-v2");
        } else if ("SENTENCE_TRANSFORMERS_ALL_MINILM_L6_V2".equalsIgnoreCase(currentModel)) {
            put(AI_EMBEDDING_MODEL, "sentence-transformers/all-MiniLM-L6-v2");
        } else if (StringUtil.isNotBlank(currentModel) && !currentModel.contains("/")) {
            put(AI_EMBEDDING_MODEL, defaultValues.getEmbeddingModel());
        }
    }
    // endregion

    // region OCR preferences
    public OcrPreferences getOcrPreferences() {
        if (ocrPreferences != null) {
            return ocrPreferences;
        }

        OcrPreferences defaultValues = OcrPreferences.getDefault();

        List<OcrLanguage> savedLanguages = getStringList(OCR_LANGUAGES).stream()
                                                                       .map(OcrLanguage::safeValueOf)
                                                                       .toList();

        List<OcrLanguage> ocrLanguagesToLoad = savedLanguages.isEmpty()
                                               ? defaultValues.getOcrLanguages()
                                               : savedLanguages;

        ocrPreferences = new OcrPreferences(
                get(OCR_ENGINE_PATH, defaultValues.getOcrEnginePath()),
                PagesWithTextHandling.safeValueOf(get(PAGES_WITH_TEXT, defaultValues.getPagesHaveText().name())),
                EngineSelection.safeValueOf(get(OCR_ENGINE_SELECTION, defaultValues.getEngineSelection().name())),
                ocrLanguagesToLoad);

        bindString(ocrPreferences.ocrEnginePathProperty(), OCR_ENGINE_PATH, defaultValues.getOcrEnginePath());
        bindObject(ocrPreferences.pagesHaveTextProperty(), PAGES_WITH_TEXT, defaultValues.getPagesHaveText(), PagesWithTextHandling::name, PagesWithTextHandling::safeValueOf);
        bindObject(ocrPreferences.engineSelectionProperty(), OCR_ENGINE_SELECTION, defaultValues.getEngineSelection(), EngineSelection::name, EngineSelection::safeValueOf);

        ocrPreferences.getOcrLanguages().addListener((ListChangeListener<OcrLanguage>) _ ->
                putStringList(OCR_LANGUAGES, ocrPreferences.getOcrLanguages().stream()
                                                           .map(OcrLanguage::getCode)
                                                           .toList()));

        return ocrPreferences;
    }
    // endregion

    // region SearchPreferences
    @Override
    public SearchPreferences getSearchPreferences() {
        if (searchPreferences != null) {
            return searchPreferences;
        }

        SearchPreferences defaultValues = SearchPreferences.getDefault();

        searchPreferences = new SearchPreferences(
                getBoolean(SEARCH_DISPLAY_MODE, defaultValues.getSearchDisplayMode() == SearchDisplayMode.FILTER) ? SearchDisplayMode.FILTER : SearchDisplayMode.FLOAT,
                getBoolean(SEARCH_REG_EXP, defaultValues.isRegularExpression()),
                getBoolean(SEARCH_CASE_SENSITIVE, defaultValues.isCaseSensitive()),
                getBoolean(SEARCH_FULLTEXT, defaultValues.isFulltext()),
                getBoolean(SEARCH_USE_POSTGRES, defaultValues.shouldUsePostgresSearch()),
                getBoolean(SEARCH_KEEP_SEARCH_STRING, defaultValues.shouldKeepSearchString()),
                getBoolean(SEARCH_KEEP_GLOBAL_WINDOW_ON_TOP, defaultValues.shouldKeepWindowOnTop()),
                getDouble(SEARCH_WINDOW_HEIGHT, defaultValues.getSearchWindowHeight()),
                getDouble(SEARCH_WINDOW_WIDTH, defaultValues.getSearchWindowWidth()),
                getDouble(SEARCH_WINDOW_DIVIDER_POS, defaultValues.getSearchWindowDividerPosition()));

        // searchDisplayMode is persisted as a single boolean: FILTER owns the key, FLOAT is the implicit (key=false) value.
        bindExclusiveFlags(searchPreferences.searchDisplayModeProperty(), defaultValues.getSearchDisplayMode(),
                SearchDisplayMode.FLOAT,
                Map.entry(SEARCH_DISPLAY_MODE, SearchDisplayMode.FILTER));

        bindSet(searchPreferences.getObservableSearchFlags(), SEARCH_FULLTEXT, getSearchFlags(defaultValues),
                flags -> {
                    // Only the fulltext flag is persisted; the regular expression and case-sensitive flags should always be
                    // set to default values on startup, as nothing ever writes their keys.
                    putBoolean(SEARCH_FULLTEXT, flags.contains(SearchFlags.FULLTEXT));
                },
                () -> getSearchFlags(defaultValues));

        bindBoolean(searchPreferences.keepSearchStringProperty(), SEARCH_KEEP_SEARCH_STRING, defaultValues.shouldKeepSearchString());
        bindBoolean(searchPreferences.keepWindowOnTopProperty(), SEARCH_KEEP_GLOBAL_WINDOW_ON_TOP, defaultValues.shouldKeepWindowOnTop());
        bindDouble(searchPreferences.getSearchWindowHeightProperty(), SEARCH_WINDOW_HEIGHT, defaultValues.getSearchWindowHeight());
        bindDouble(searchPreferences.getSearchWindowWidthProperty(), SEARCH_WINDOW_WIDTH, defaultValues.getSearchWindowWidth());
        bindDouble(searchPreferences.getSearchWindowDividerPositionProperty(), SEARCH_WINDOW_DIVIDER_POS, defaultValues.getSearchWindowDividerPosition());
        bindBoolean(searchPreferences.usePostgresSearchProperty(), SEARCH_USE_POSTGRES, defaultValues.shouldUsePostgresSearch());

        return searchPreferences;
    }

    private Set<SearchFlags> getSearchFlags(SearchPreferences defaults) {
        EnumSet<SearchFlags> flags = EnumSet.noneOf(SearchFlags.class);
        if (getBoolean(SEARCH_REG_EXP, defaults.isRegularExpression())) {
            flags.add(SearchFlags.REGULAR_EXPRESSION);
        }
        if (getBoolean(SEARCH_CASE_SENSITIVE, defaults.isCaseSensitive())) {
            flags.add(SearchFlags.CASE_SENSITIVE);
        }
        if (getBoolean(SEARCH_FULLTEXT, defaults.isFulltext())) {
            flags.add(SearchFlags.FULLTEXT);
        }
        return flags;
    }
    // endregion

    // region XmpPreferences
    @Override
    public XmpPreferences getXmpPreferences() {
        if (xmpPreferences != null) {
            return xmpPreferences;
        }

        XmpPreferences defaultValues = XmpPreferences.getDefault();

        xmpPreferences = new XmpPreferences(
                getBoolean(XMP_USE_PRIVACY_FILTER, defaultValues.shouldUseXmpPrivacyFilter()),
                getXmpPrivacyFilter(defaultValues.getXmpPrivacyFilter()),
                getBibEntryPreferences().keywordSeparatorProperty());

        bindBoolean(xmpPreferences.useXmpPrivacyFilterProperty(), XMP_USE_PRIVACY_FILTER, defaultValues.shouldUseXmpPrivacyFilter());
        bindSet(xmpPreferences.getXmpPrivacyFilter(), XMP_PRIVACY_FILTERS, defaultValues.getXmpPrivacyFilter(),
                filter -> putStringList(XMP_PRIVACY_FILTERS, filter.stream()
                                                                   .map(Field::getName)
                                                                   .collect(Collectors.toList())),
                () -> getXmpPrivacyFilter(defaultValues.getXmpPrivacyFilter()));

        return xmpPreferences;
    }

    private Set<Field> getXmpPrivacyFilter(Set<Field> defaults) {
        return convertStringToList(get(XMP_PRIVACY_FILTERS,
                convertListToString(defaults.stream().map(Field::getName).toList())))
                .stream()
                .map(FieldFactory::parseField)
                .collect(Collectors.toSet());
    }
    // endregion

    // region NameFormatterPreferences
    @Override
    public NameFormatterPreferences getNameFormatterPreferences() {
        if (nameFormatterPreferences != null) {
            return nameFormatterPreferences;
        }

        NameFormatterPreferences defaultValues = NameFormatterPreferences.getDefault();

        nameFormatterPreferences = new NameFormatterPreferences(
                convertStringToList(get(NAME_FORMATTER_KEY, convertListToString(defaultValues.getNameFormatterKey()))),
                convertStringToList(get(NAME_FORMATTER_VALUE, convertListToString(defaultValues.getNameFormatterValue()))));

        bindCustomList(nameFormatterPreferences.getNameFormatterKey(), NAME_FORMATTER_KEY, defaultValues.getNameFormatterKey(),
                JabRefCliPreferences::convertListToString, JabRefCliPreferences::convertStringToList);
        bindCustomList(nameFormatterPreferences.getNameFormatterValue(), NAME_FORMATTER_VALUE, defaultValues.getNameFormatterValue(),
                JabRefCliPreferences::convertListToString, JabRefCliPreferences::convertStringToList);

        return nameFormatterPreferences;
    }
    // endregion

    // region ProtectedTermsPreferences
    @Override
    public ProtectedTermsPreferences getProtectedTermsPreferences() {
        if (protectedTermsPreferences != null) {
            return protectedTermsPreferences;
        }

        ProtectedTermsPreferences defaultValues = ProtectedTermsPreferences.getDefault();

        protectedTermsPreferences = new ProtectedTermsPreferences(
                convertStringToList(get(PROTECTED_TERMS_ENABLED_INTERNAL, convertListToString(defaultValues.getEnabledInternalTermLists()))),
                convertStringToList(get(PROTECTED_TERMS_ENABLED_EXTERNAL, convertListToString(defaultValues.getEnabledExternalTermLists()))),
                convertStringToList(get(PROTECTED_TERMS_DISABLED_INTERNAL, convertListToString(defaultValues.getDisabledInternalTermLists()))),
                convertStringToList(get(PROTECTED_TERMS_DISABLED_EXTERNAL, convertListToString(defaultValues.getDisabledExternalTermLists()))));

        bindCustomList(protectedTermsPreferences.getEnabledInternalTermLists(), PROTECTED_TERMS_ENABLED_INTERNAL, defaultValues.getEnabledInternalTermLists(),
                JabRefCliPreferences::convertListToString, JabRefCliPreferences::convertStringToList);
        bindCustomList(protectedTermsPreferences.getEnabledExternalTermLists(), PROTECTED_TERMS_ENABLED_EXTERNAL, defaultValues.getEnabledExternalTermLists(),
                JabRefCliPreferences::convertListToString, JabRefCliPreferences::convertStringToList);
        bindCustomList(protectedTermsPreferences.getDisabledInternalTermLists(), PROTECTED_TERMS_DISABLED_INTERNAL, defaultValues.getDisabledInternalTermLists(),
                JabRefCliPreferences::convertListToString, JabRefCliPreferences::convertStringToList);
        bindCustomList(protectedTermsPreferences.getDisabledExternalTermLists(), PROTECTED_TERMS_DISABLED_EXTERNAL, defaultValues.getDisabledExternalTermLists(),
                JabRefCliPreferences::convertListToString, JabRefCliPreferences::convertStringToList);

        return protectedTermsPreferences;
    }
    // endregion

    // region ImporterPreferences
    @Override
    public ImporterPreferences getImporterPreferences() {
        if (importerPreferences != null) {
            return importerPreferences;
        }

        ImporterPreferences defaultValues = ImporterPreferences.getDefault();

        importerPreferences = new ImporterPreferences(
                getBoolean(IMPORTER_ENABLED, defaultValues.areImporterEnabled()),
                getBoolean(IMPORTER_GENERATE_KEY_ON_IMPORT, defaultValues.shouldGenerateNewKeyOnImport()),
                Path.of(get(IMPORTER_WORKING_DIRECTORY, defaultValues.getImportWorkingDirectory().toString())),
                getBoolean(IMPORTER_WARN_ABOUT_DUPLICATES, defaultValues.shouldWarnAboutDuplicatesOnImport()),
                getCustomImportFormats(defaultValues.getCustomImporters()),
                getFetcherKeys(defaultValues.getApiKeys()),
                getBoolean(FETCHER_CUSTOM_KEY_PERSIST, defaultValues.shouldPersistCustomKeys()),
                hasKey(IMPORTER_CATALOGS) ? getStringList(IMPORTER_CATALOGS) : defaultValues.getCatalogs(),
                getDefaultPlainCitationParser(defaultValues.getDefaultPlainCitationParser()),
                getInt(IMPORTER_CITATIONS_RELATIONS_STORE_TTL, defaultValues.getCitationsRelationsStoreTTL()),
                Map.of());

        bindBoolean(importerPreferences.importerEnabledProperty(), IMPORTER_ENABLED, defaultValues.areImporterEnabled());
        bindBoolean(importerPreferences.generateNewKeyOnImportProperty(), IMPORTER_GENERATE_KEY_ON_IMPORT, defaultValues.shouldGenerateNewKeyOnImport());
        bindObject(importerPreferences.importWorkingDirectoryProperty(), IMPORTER_WORKING_DIRECTORY, defaultValues.getImportWorkingDirectory(),
                Path::toString, Path::of);
        bindBoolean(importerPreferences.warnAboutDuplicatesOnImportProperty(), IMPORTER_WARN_ABOUT_DUPLICATES, defaultValues.shouldWarnAboutDuplicatesOnImport());
        bindBoolean(importerPreferences.persistCustomKeysProperty(), FETCHER_CUSTOM_KEY_PERSIST, defaultValues.shouldPersistCustomKeys());
        bindSet(importerPreferences.getApiKeys(), FETCHER_CUSTOM_KEY_NAMES, defaultValues.getApiKeys(),
                _ -> storeFetcherKeys(importerPreferences),
                () -> getFetcherKeys(defaultValues.getApiKeys()));
        EasyBind.listen(importerPreferences.persistCustomKeysProperty(), (_, _, _) -> storeFetcherKeys(importerPreferences));
        bindSet(importerPreferences.getCustomImporters(), IMPORTER_CUSTOM_FORMAT, defaultValues.getCustomImporters(),
                this::storeCustomImportFormats,
                () -> getCustomImportFormats(defaultValues.getCustomImporters()));
        bindCustomList(importerPreferences.getCatalogs(), IMPORTER_CATALOGS, defaultValues.getCatalogs(),
                JabRefCliPreferences::convertListToString, JabRefCliPreferences::convertStringToList);
        // defaultPlainCitationParser falls back to the default on an unparseable stored value, so it needs a custom binding.
        bindCustom(importerPreferences.defaultPlainCitationParserProperty(), IMPORTER_DEFAULT_PLAIN_CITATION_PARSER, defaultValues.getDefaultPlainCitationParser(),
                (_, _, newValue) -> put(IMPORTER_DEFAULT_PLAIN_CITATION_PARSER, newValue.name()),
                () -> importerPreferences.defaultPlainCitationParserProperty().set(getDefaultPlainCitationParser(defaultValues.getDefaultPlainCitationParser())),
                () -> importerPreferences.defaultPlainCitationParserProperty().set(defaultValues.getDefaultPlainCitationParser()));
        bindInt(importerPreferences.citationsRelationsStoreTTLProperty(), IMPORTER_CITATIONS_RELATIONS_STORE_TTL, defaultValues.getCitationsRelationsStoreTTL());

        return importerPreferences;
    }

    private Set<CustomImporter> getCustomImportFormats(Set<CustomImporter> defaults) {
        if (!hasKey(IMPORTER_CUSTOM_FORMAT + "0")) {
            return defaults;
        }

        Set<CustomImporter> importers = new TreeSet<>();

        for (String toImport : getSeries(IMPORTER_CUSTOM_FORMAT)) {
            List<String> importerString = convertStringToList(toImport);
            try {
                if (importerString.size() == 2) {
                    // New format: basePath, className
                    importers.add(new CustomImporter(importerString.getFirst(), importerString.get(1)));
                } else {
                    // Old format: name, cliId, className, basePath
                    importers.add(new CustomImporter(importerString.get(3), importerString.get(2)));
                }
            } catch (ImportException e) {
                LOGGER.warn("Could not load {} from preferences. Will ignore.", importerString.getFirst(), e);
            }
        }

        return importers;
    }

    private void storeCustomImportFormats(Set<CustomImporter> importers) {
        purgeSeries(IMPORTER_CUSTOM_FORMAT, 0);
        CustomImporter[] importersArray = importers.toArray(new CustomImporter[0]);
        for (int i = 0; i < importersArray.length; i++) {
            putStringList(IMPORTER_CUSTOM_FORMAT + i, importersArray[i].getAsStringList());
        }
    }

    private Set<FetcherApiKey> getFetcherKeys(Set<FetcherApiKey> defaults) {
        if (!hasKey(FETCHER_CUSTOM_KEY_NAMES) || !hasKey(FETCHER_CUSTOM_KEY_USES)) {
            return defaults;
        }

        Set<FetcherApiKey> fetcherApiKeys = new HashSet<>();

        List<String> names = getStringList(FETCHER_CUSTOM_KEY_NAMES);
        List<String> uses = getStringList(FETCHER_CUSTOM_KEY_USES);
        if (names.size() != uses.size()) {
            LOGGER.warn("Could not load fetcher keys from preferences. Will ignore.");
            return defaults;
        }
        Map<String, String> defaultKeys = defaults.stream().collect(Collectors.toMap(FetcherApiKey::name, FetcherApiKey::key));
        Map<String, String> keys = getBoolean(FETCHER_CUSTOM_KEY_PERSIST, false)
                                   ? getFetcherKeysFromKeyring(names) : Map.of();
        loadedFetcherKeyBundle = Map.copyOf(keys);
        for (int i = 0; i < names.size(); i++) {
            String name = names.get(i);
            fetcherApiKeys.add(new FetcherApiKey(name, Boolean.parseBoolean(uses.get(i)),
                    keys.getOrDefault(name, defaultKeys.getOrDefault(name, ""))));
        }
        return fetcherApiKeys;
    }

    private Map<String, String> getFetcherKeysFromKeyring(List<String> names) {
        // [impl->req~keyring.api-key-bundle~1]
        // [impl->adr~bundle-custom-api-keys~1]
        // The metadata distinguishes an empty store from an installation that still needs migration.
        if (resettingIsolatedNode || names.isEmpty()
                || (hasKey(FETCHER_CUSTOM_KEY_BUNDLE_NAMES) && getStringList(FETCHER_CUSTOM_KEY_BUNDLE_NAMES).isEmpty())) {
            return Map.of();
        }
        if (hasKey(FETCHER_CUSTOM_KEY_BUNDLE_NAMES)) {
            return keyring().readFetcherKeyBundle();
        }

        return migrateFetcherKeys(names);
    }

    private Map<String, String> migrateFetcherKeys(List<String> names) {
        KeyringUtil keyring = keyring();
        KeyringUtil.FetcherKeyRead read = keyring.readFetcherKeysForMigration(names);
        if (read.readyToMigrate()) {
            try {
                if (read.keys().isEmpty()) {
                    putStringList(FETCHER_CUSTOM_KEY_BUNDLE_NAMES, List.of());
                } else {
                    storeFetcherKeyBundle(read.keys());
                }
                keyring.clearIndividualFetcherKeys(read.individualEntriesToClear());
            } catch (PasswordAccessException ex) {
                LOGGER.warn("Could not migrate custom API keys to the keyring bundle", ex);
            }
        }
        return read.keys();
    }

    private void storeFetcherKeyBundle(Map<String, String> keys) throws PasswordAccessException {
        boolean mayHaveSavedKeys = hasKey(FETCHER_CUSTOM_KEY_BUNDLE_NAMES)
                                   ? !getStringList(FETCHER_CUSTOM_KEY_BUNDLE_NAMES).isEmpty()
                                   : hasKey(FETCHER_CUSTOM_KEY_NAMES);
        if (!keys.isEmpty() || mayHaveSavedKeys) {
            keyring().writeFetcherKeyBundle(keys);
        }
        putStringList(FETCHER_CUSTOM_KEY_BUNDLE_NAMES, keys.keySet().stream().sorted().toList());
    }

    private void storeFetcherKeys(ImporterPreferences preferences) {
        if (replayingImportedPreferences || resettingIsolatedNode || publishingCredentials.get()) {
            return;
        }
        try {
            prepareFetcherKeyStorage(preferences.getApiKeys(), preferences.shouldPersistCustomKeys()).writeKeyring().apply();
        } catch (JabRefException ex) {
            LOGGER.warn("Could not update saved custom API keys", ex);
        }
    }

    @Override
    public CredentialSave prepareSavedFetcherApiKeys(Set<FetcherApiKey> apiKeys) {
        return prepareCredentialSave(apiKeys, true);
    }

    @Override
    public CredentialSave prepareSessionFetcherApiKeys(Set<FetcherApiKey> apiKeys) {
        return prepareCredentialSave(apiKeys, false);
    }

    private CredentialSave prepareCredentialSave(Set<FetcherApiKey> apiKeys, boolean persist) {
        Set<FetcherApiKey> requestedKeys = Set.copyOf(apiKeys);
        ImporterPreferences preferences = getImporterPreferences();
        CredentialSave save = prepareFetcherKeyStorage(requestedKeys, persist);
        return () -> {
            CredentialCommit updateMetadata = save.writeKeyring();
            return CredentialCommit.of(() -> {
                updateMetadata.apply();
                publishCredentials(() -> {
                    preferences.setPersistCustomKeys(persist);
                    preferences.setApiKeys(requestedKeys);
                });
            });
        };
    }

    private CredentialSave prepareFetcherKeyStorage(Set<FetcherApiKey> apiKeys, boolean persist) {
        List<String> names = new ArrayList<>();
        List<String> uses = new ArrayList<>();
        Map<String, String> keys = new HashMap<>();
        Map<String, String> defaultKeys = ImporterPreferences.getDefault().getApiKeys().stream()
                                                             .collect(Collectors.toMap(FetcherApiKey::name, FetcherApiKey::key));
        for (FetcherApiKey apiKey : apiKeys) {
            names.add(apiKey.name());
            uses.add(String.valueOf(apiKey.shouldUse()));
            if (StringUtil.isNotBlank(apiKey.key()) && !apiKey.key().equals(defaultKeys.get(apiKey.name()))) {
                keys.put(apiKey.name(), apiKey.key().trim());
            }
        }
        Map<String, String> bundle = persist ? Map.copyOf(keys) : Map.of();
        boolean hasBundleMetadata = hasKey(FETCHER_CUSTOM_KEY_BUNDLE_NAMES);
        boolean mayHaveSavedKeys = hasBundleMetadata
                                   ? !getStringList(FETCHER_CUSTOM_KEY_BUNDLE_NAMES).isEmpty()
                                   : hasKey(FETCHER_CUSTOM_KEY_NAMES) || getBoolean(FETCHER_CUSTOM_KEY_PERSIST, false);
        List<String> legacyEntries = !persist && !hasBundleMetadata ? getStringList(FETCHER_CUSTOM_KEY_NAMES) : List.of();
        Map<String, String> expectedBundle = loadedFetcherKeyBundle;
        boolean checkExistingBundle = persist && hasBundleMetadata && mayHaveSavedKeys;
        KeyringUtil keyring = keyring();
        return () -> {
            try {
                if (checkExistingBundle) {
                    keyring.replaceFetcherKeyBundle(expectedBundle, bundle);
                } else if (!bundle.isEmpty() || mayHaveSavedKeys) {
                    keyring.writeFetcherKeyBundle(bundle);
                }
                keyring.clearIndividualFetcherKeys(legacyEntries);
            } catch (PasswordAccessException ex) {
                throw new JabRefException("Could not update saved custom API keys", ex);
            }
            return CredentialCommit.of(() -> {
                loadedFetcherKeyBundle = bundle;
                putStringList(FETCHER_CUSTOM_KEY_BUNDLE_NAMES, bundle.keySet().stream().sorted().toList());
                putStringList(FETCHER_CUSTOM_KEY_NAMES, names);
                putStringList(FETCHER_CUSTOM_KEY_USES, uses);
            });
        };
    }

    private void clearCustomFetcherKeys() {
        try {
            removeSavedFetcherKeys();
        } catch (PasswordAccessException ex) {
            LOGGER.warn("Could not clear saved custom API keys", ex);
        }
    }

    private void removeSavedFetcherKeys() throws PasswordAccessException {
        if (!hasKey(FETCHER_CUSTOM_KEY_BUNDLE_NAMES)) {
            KeyringUtil keyring = keyring();
            keyring.writeFetcherKeyBundle(Map.of());
            keyring.clearIndividualFetcherKeys(getStringList(FETCHER_CUSTOM_KEY_NAMES));
        } else if (!getStringList(FETCHER_CUSTOM_KEY_BUNDLE_NAMES).isEmpty()) {
            keyring().writeFetcherKeyBundle(Map.of());
        }
        putStringList(FETCHER_CUSTOM_KEY_BUNDLE_NAMES, List.of());
    }

    private PlainCitationParserChoice getDefaultPlainCitationParser(PlainCitationParserChoice defaultPlainCitationParser) {
        try {
            return PlainCitationParserChoice.valueOf(get(IMPORTER_DEFAULT_PLAIN_CITATION_PARSER, defaultPlainCitationParser.name()));
        } catch (IllegalArgumentException _) {
            return defaultPlainCitationParser;
        }
    }
    // endregion

    // region GrobidPreferences
    @Override
    public GrobidPreferences getGrobidPreferences() {
        if (grobidPreferences != null) {
            return grobidPreferences;
        }

        GrobidPreferences defaultValues = GrobidPreferences.getDefault();

        grobidPreferences = new GrobidPreferences(
                getBoolean(GROBID_ENABLED, defaultValues.isGrobidEnabled()),
                getBoolean(GROBID_PREFERENCE, defaultValues.isGrobidUseAsked()),
                get(GROBID_URL, defaultValues.getGrobidURL()));

        bindBoolean(grobidPreferences.grobidEnabledProperty(), GROBID_ENABLED, defaultValues.isGrobidEnabled());
        bindBoolean(grobidPreferences.grobidUseAskedProperty(), GROBID_PREFERENCE, defaultValues.isGrobidUseAsked());
        bindString(grobidPreferences.grobidURLProperty(), GROBID_URL, defaultValues.getGrobidURL());

        return grobidPreferences;
    }
    // endregion

    // region OpenOfficePreferences
    @Override
    public OpenOfficePreferences getOpenOfficePreferences(JournalAbbreviationRepository journalAbbreviationRepository) {
        if (openOfficePreferences != null) {
            return openOfficePreferences;
        }

        OpenOfficePreferences defaultValues = OpenOfficePreferences.getDefault();

        openOfficePreferences = new OpenOfficePreferences(
                get(OO_EXECUTABLE_PATH, defaultValues.getExecutablePath()),
                getBoolean(OO_USE_ALL_OPEN_BASES, defaultValues.getUseAllDatabases()),
                getBoolean(OO_SYNC_WHEN_CITING, defaultValues.getSyncWhenCiting()),
                getStringList(OO_EXTERNAL_STYLE_FILES),
                getCurrentOOStyle(defaultValues.getCurrentStyle(), journalAbbreviationRepository),
                getBoolean(OO_ALWAYS_ADD_CITED_ON_PAGES, defaultValues.getAlwaysAddCitedOnPages()),
                get(OO_CSL_BIBLIOGRAPHY_TITLE, defaultValues.getCslBibliographyTitle()),
                get(OO_CSL_BIBLIOGRAPHY_HEADER_FORMAT, defaultValues.getCslBibliographyHeaderFormat()),
                get(OO_CSL_BIBLIOGRAPHY_BODY_FORMAT, defaultValues.getCslBibliographyBodyFormat()),
                getStringList(OO_EXTERNAL_CSL_STYLES),
                getBoolean(OO_ADD_SPACE_BEFORE, defaultValues.getAddSpaceBefore()),
                getBoolean(OO_ADD_SPACE_AFTER, defaultValues.getAddSpaceAfter()),
                getBoolean(OO_ZOTERO_COMPATIBILITY_MODE, defaultValues.getZoteroCompatibilityMode()),
                getBoolean(OO_INFER_CSL_STYLE_FROM_DOCUMENT, defaultValues.shouldInferCslStyleFromDocument()),
                getStringList(OO_EXTERNAL_BST_STYLES),
                get(OO_PANDOC_PATH, defaultValues.getPandocPath()),
                getBstCitationFormatFromPrefs(defaultValues.getBstCitationFormat()),
                getCitationTypeFromPrefs(defaultValues.getCiteSpecialCitationType()));

        bindString(openOfficePreferences.executablePathProperty(), OO_EXECUTABLE_PATH, defaultValues.getExecutablePath());
        bindBoolean(openOfficePreferences.useAllDatabasesProperty(), OO_USE_ALL_OPEN_BASES, defaultValues.getUseAllDatabases());
        bindBoolean(openOfficePreferences.alwaysAddCitedOnPagesProperty(), OO_ALWAYS_ADD_CITED_ON_PAGES, defaultValues.getAlwaysAddCitedOnPages());
        bindBoolean(openOfficePreferences.syncWhenCitingProperty(), OO_SYNC_WHEN_CITING, defaultValues.getSyncWhenCiting());
        bindBoolean(openOfficePreferences.addSpaceBeforeProperty(), OO_ADD_SPACE_BEFORE, defaultValues.getAddSpaceBefore());
        bindBoolean(openOfficePreferences.addSpaceAfterProperty(), OO_ADD_SPACE_AFTER, defaultValues.getAddSpaceAfter());
        bindBoolean(openOfficePreferences.zoteroCompatibilityModeProperty(), OO_ZOTERO_COMPATIBILITY_MODE, defaultValues.getZoteroCompatibilityMode());
        bindBoolean(openOfficePreferences.inferCslStyleFromDocumentProperty(), OO_INFER_CSL_STYLE_FROM_DOCUMENT, defaultValues.shouldInferCslStyleFromDocument());

        bindCustomList(openOfficePreferences.getExternalJStyles(), OO_EXTERNAL_STYLE_FILES, defaultValues.getExternalJStyles(),
                JabRefCliPreferences::convertListToString, JabRefCliPreferences::convertStringToList);
        bindCustomList(openOfficePreferences.getExternalCslStyles(), OO_EXTERNAL_CSL_STYLES, defaultValues.getExternalCslStyles(),
                JabRefCliPreferences::convertListToString, JabRefCliPreferences::convertStringToList);
        bindCustomList(openOfficePreferences.getExternalBstStyles(), OO_EXTERNAL_BST_STYLES, defaultValues.getExternalBstStyles(),
                JabRefCliPreferences::convertListToString, JabRefCliPreferences::convertStringToList);
        bindString(openOfficePreferences.pandocPathProperty(), OO_PANDOC_PATH, defaultValues.getPandocPath());
        bindCustom(openOfficePreferences.bstCitationFormatProperty(), OO_BST_CITATION_FORMAT,
                defaultValues.getBstCitationFormat(),
                (_, _, newValue) -> put(OO_BST_CITATION_FORMAT, newValue.name()),
                () -> openOfficePreferences.bstCitationFormatProperty().set(getBstCitationFormatFromPrefs(defaultValues.getBstCitationFormat())),
                () -> openOfficePreferences.bstCitationFormatProperty().set(defaultValues.getBstCitationFormat()));
        bindCustom(openOfficePreferences.citeSpecialCitationTypeProperty(), OO_CITE_SPECIAL_CITATION_TYPE,
                defaultValues.getCiteSpecialCitationType(),
                (_, _, newValue) -> put(OO_CITE_SPECIAL_CITATION_TYPE, newValue.name()),
                () -> openOfficePreferences.citeSpecialCitationTypeProperty().set(getCitationTypeFromPrefs(defaultValues.getCiteSpecialCitationType())),
                () -> openOfficePreferences.citeSpecialCitationTypeProperty().set(defaultValues.getCiteSpecialCitationType()));
        // currentStyle is persisted as a style path and reconstructed into a CSL style, JStyle, or BST style on load, so it needs a custom binding.
        bindCustom(openOfficePreferences.currentStyleProperty(), OO_CURRENT_STYLE, defaultValues.getCurrentStyle(),
                (_, _, newValue) -> put(OO_CURRENT_STYLE, newValue.getPath()),
                () -> openOfficePreferences.currentStyleProperty().set(getCurrentOOStyle(defaultValues.getCurrentStyle(), journalAbbreviationRepository)),
                () -> openOfficePreferences.currentStyleProperty().set(defaultValues.getCurrentStyle()));

        bindString(openOfficePreferences.cslBibliographyTitleProperty(), OO_CSL_BIBLIOGRAPHY_TITLE, defaultValues.getCslBibliographyTitle());
        bindString(openOfficePreferences.cslBibliographyHeaderFormatProperty(), OO_CSL_BIBLIOGRAPHY_HEADER_FORMAT, defaultValues.getCslBibliographyHeaderFormat());
        bindString(openOfficePreferences.cslBibliographyBodyFormatProperty(), OO_CSL_BIBLIOGRAPHY_BODY_FORMAT, defaultValues.getCslBibliographyBodyFormat());

        return openOfficePreferences;
    }

    /// Reconstructs the persisted [OOStyle] from its stored path: a CSL style file becomes a [org.jabref.logic.citationstyle.CitationStyle], otherwise
    /// Handles CSL (`.csl`), BST (`.bst`), and JStyle (`.jstyle`) files.
    /// Falls back to `defaultStyle` when the path is absent or the style cannot be created.
    private OOStyle getCurrentOOStyle(OOStyle defaultStyle, JournalAbbreviationRepository journalAbbreviationRepository) {
        String currentStylePath = get(OO_CURRENT_STYLE, defaultStyle.getPath());

        if (CSLStyleUtils.isCitationStyleFile(currentStylePath)) {
            return CSLStyleUtils.createCitationStyleFromFile(currentStylePath)
                                .orElse(CSLStyleLoader.getDefaultStyle());
        } else if (currentStylePath.endsWith(".bst")) {
            try {
                // Internal BST style (classpath resource path starting with /resource/openoffice/)
                if (currentStylePath.startsWith("/")) {
                    return BstStyle.createInternal(currentStylePath);
                }
                // External BST style (absolute filesystem path)
                Path bstPath = Path.of(currentStylePath);
                if (Files.exists(bstPath)) {
                    return BstStyle.loadExternal(bstPath);
                }
                LOGGER.warn("BST style file not found: {}", currentStylePath);
            } catch (IOException e) {
                LOGGER.warn("Could not load BST style: {}", currentStylePath, e);
            }
        } else if (journalAbbreviationRepository != null) {
            try {
                return new JStyle(currentStylePath, getLayoutFormatterPreferences(), journalAbbreviationRepository);
            } catch (IOException ex) {
                LOGGER.warn("Could not create JStyle", ex);
            }
        }
        return defaultStyle;
    }

    private BstCitationFormat getBstCitationFormatFromPrefs(BstCitationFormat defaultFormat) {
        String stored = get(OO_BST_CITATION_FORMAT, defaultFormat.name());
        try {
            return BstCitationFormat.valueOf(stored);
        } catch (IllegalArgumentException _) {
            return defaultFormat;
        }
    }

    private CitationType getCitationTypeFromPrefs(CitationType defaultType) {
        String stored = get(OO_CITE_SPECIAL_CITATION_TYPE, defaultType.name());
        try {
            return CitationType.valueOf(stored);
        } catch (IllegalArgumentException _) {
            return defaultType;
        }
    }
    // endregion

    // region GitPreferences
    @Override
    public GitPreferences getGitPreferences() {
        if (gitPreferences != null) {
            return gitPreferences;
        }

        GitPreferences defaultValues = GitPreferences.getDefault();
        boolean rememberPat = getBoolean(GITHUB_REMEMBER_PAT_KEY, defaultValues.getPersistPat());

        gitPreferences = new GitPreferences(
                get(GITHUB_USERNAME_KEY, defaultValues.getUsername()),
                rememberPat ? readKeyring(KeyringSlot.GITHUB_PAT).orElse(defaultValues.getPat())
                            : defaultValues.getPat(),
                get(GITHUB_REMOTE_URL_KEY, defaultValues.getRepositoryUrl()),
                rememberPat,
                getInt(GIT_PULL_INTERVAL_KEY, defaultValues.getPullIntervalInMinutes()));

        bindString(gitPreferences.usernameProperty(), GITHUB_USERNAME_KEY, defaultValues.getUsername());
        bindString(gitPreferences.repositoryUrlProperty(), GITHUB_REMOTE_URL_KEY, defaultValues.getRepositoryUrl());
        bindToKeyring(gitPreferences.patProperty(), KeyringSlot.GITHUB_PAT, gitPreferences::getPersistPat);
        bindInt(gitPreferences.pullIntervalInMinutesProperty(), GIT_PULL_INTERVAL_KEY, defaultValues.getPullIntervalInMinutes());
        bindCustom(gitPreferences.rememberPatProperty(), GITHUB_REMEMBER_PAT_KEY, defaultValues.getPersistPat(),
                (_, _, newValue) -> {
                    putBoolean(GITHUB_REMEMBER_PAT_KEY, newValue);
                    if (!publishingCredentials.get() && !newValue) {
                        writeKeyring(KeyringSlot.GITHUB_PAT, "");
                    }
                },
                () -> {
                    boolean shouldRemember = getBoolean(GITHUB_REMEMBER_PAT_KEY, defaultValues.getPersistPat());
                    gitPreferences.rememberPatProperty().set(shouldRemember);
                    gitPreferences.patProperty().set(
                            shouldRemember ? readKeyring(KeyringSlot.GITHUB_PAT).orElse(defaultValues.getPat())
                                           : defaultValues.getPat());
                },
                () -> {
                    gitPreferences.rememberPatProperty().set(defaultValues.getPersistPat());
                    gitPreferences.patProperty().set(defaultValues.getPat());
                });

        return gitPreferences;
    }
    // endregion

    private static String serializeTemperature(@Nullable Double value) {
        return value == null ? "" : Double.toString(value);
    }

    private static @Nullable Double parseTemperature(String value, @Nullable Double defaultValue) {
        if (value.isBlank()) {
            return null;
        }
        try {
            return Double.valueOf(value);
        } catch (NumberFormatException _) {
            return defaultValue;
        }
    }
}
