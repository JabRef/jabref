package org.jabref.model.metadata;

import java.nio.charset.Charset;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.SequencedMap;
import java.util.SortedSet;

import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;

import org.jabref.architecture.AllowedToUseLogic;
import org.jabref.logic.citationkeypattern.AbstractCitationKeyPatterns;
import org.jabref.logic.citationkeypattern.CitationKeyPattern;
import org.jabref.logic.citationkeypattern.DatabaseCitationKeyPatterns;
import org.jabref.logic.citationkeypattern.GlobalCitationKeyPatterns;
import org.jabref.logic.cleanup.FieldFormatterCleanupActions;
import org.jabref.logic.journals.AbbreviationType;
import org.jabref.logic.util.Version;
import org.jabref.model.database.BibDatabaseMode;
import org.jabref.model.database.event.ChangePropagation;
import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.types.EntryType;
import org.jabref.model.groups.GroupTreeNode;
import org.jabref.model.groups.event.GroupUpdatedEvent;
import org.jabref.model.metadata.event.MetaDataChangeSource;
import org.jabref.model.metadata.event.MetaDataChangedEvent;

import com.google.common.eventbus.EventBus;
import com.tobiasdiez.easybind.optional.OptionalBinding;
import com.tobiasdiez.easybind.optional.OptionalWrapper;
import org.jspecify.annotations.Nullable;

@AllowedToUseLogic("because it needs access to citation pattern and cleanups")
public class MetaData {

    public static final String META_FLAG = "jabref-meta: ";

    /// Opens the `@Comment` that holds everything JabRef stores as one embedded JSON object, rather
    /// than as one `jabref-meta:` item per setting. The version is the format's, not JabRef's: a
    /// reader knows from it what the object may contain.
    public static final String META_FLAG_V1 = "jabref-meta-0.1.0";
    public static final String ENTRYTYPE_FLAG = "jabref-entrytype: ";
    public static final String ENTRYTYPE_FLAG_V2 = "jabref-entrytype-v2: ";
    public static final String SAVE_ORDER_CONFIG = "saveOrderConfig"; // ToDo: Rename in next major version to saveOrder, adapt testbibs
    public static final String SAVE_ACTIONS = "saveActions";

    /// What the library asks JabFix to do, inside the embedded JSON metadata. Named after what it
    /// asks for and not after what does it, so that the name survives the component being renamed.
    public static final String FORMATTING = "formatting";

    /// The mode inside that block: the key of a named set of rules JabFix ships, which the rules
    /// beside it are laid over.
    public static final String FORMATTING_MODE = "mode";

    /// The rules inside that block. They are one key of it rather than the block itself, so that
    /// the mode can stand beside them without a reader having to know which keys are rule ids.
    public static final String FORMATTING_RULES = "rules";

    /// The mode of a rule whose entry opens into an object, where it stands beside the values the
    /// rule takes.
    public static final String FORMATTING_RULE_MODE = "mode";
    public static final String LIBRARY_ABBREVIATION_TYPE = "libraryAbbreviationType";
    public static final String KEYWORD_SEPARATOR = "keywordSeparator";
    public static final String PREFIX_KEYPATTERN = "keypattern_";
    public static final String KEYPATTERNDEFAULT = "keypatterndefault";
    public static final String DATABASE_TYPE = "databaseType";
    public static final String VERSION_DB_STRUCT = "VersionDBStructure";
    public static final String GROUPSTREE = "grouping";
    public static final String GROUPSTREE_LEGACY = "groupstree";
    public static final String GROUPS_SEARCH_SYNTAX_VERSION = "groups-search-syntax-version";
    public static final String SKIPPED_MIGRATIONS = "skippedMigrations";
    public static final String FILE_DIRECTORY = "fileDirectory";
    public static final String FILE_DIRECTORY_LATEX = "fileDirectoryLatex";
    public static final String PROTECTED_FLAG_META = "protectedFlag";
    public static final String SELECTOR_META_PREFIX = "selector_";
    public static final String BIBDESK_STATIC_FLAG = "BibDesk Static Groups";

    public static final char ESCAPE_CHARACTER = '\\';
    public static final char SEPARATOR_CHARACTER = ';';
    public static final String SEPARATOR_STRING = String.valueOf(SEPARATOR_CHARACTER);
    public static final String BLG_FILE_PATH = "blgFilePath";
    public static final String AI_LIBRARY_ID = "aiLibraryId";

    public static final String SYNCHRONIZE_WITH_FILE = "synchronizeWithFile";
    public static final String MERGE_CONFLICTED_COPIES = "mergeConflictedCopies";
    public static final String DELETED_COPY_ITEMS = "deletedCopyItems";
    public static final String MERGED_CONFLICTED_COPY_VERSIONS = "mergedConflictedCopyVersions";
    public static final String GIT_AUTO_PULL = "gitAutoPull";
    public static final String GIT_AUTO_COMMIT = "gitAutoCommit";
    public static final String GIT_AUTO_PUSH = "gitAutoPush";

    private final EventBus eventBus = new EventBus();
    private final Map<EntryType, String> citeKeyPatterns = new HashMap<>(); // <BibType, Pattern>
    private final Map<String, String> userFileDirectory = new HashMap<>(); // <User, FilePath>
    private final Map<String, String> latexFileDirectory = new HashMap<>(); // <User-Host, FilePath>

    private final ObjectProperty<@Nullable GroupTreeNode> groupsRoot = new SimpleObjectProperty<>(null);
    private final OptionalBinding<GroupTreeNode> groupsRootBinding = new OptionalWrapper<>(groupsRoot);
    private final Map<String, Path> blgFilePathMap = new HashMap<>();
    private Optional<Version> groupSearchSyntaxVersion = Optional.empty();

    @Nullable private Charset encoding;
    @Nullable private SaveOrder saveOrder;
    @Nullable private String defaultCiteKeyPattern;
    @Nullable private FieldFormatterCleanupActions saveActions;
    @Nullable private LintSettings formatting;
    @Nullable private BibDatabaseMode mode;
    @Nullable private AbbreviationType libraryAbbreviationType;
    /// Absent when the library follows the global preference
    @Nullable private Boolean synchronizeWithFile;
    /// Absent when the library follows the global preference
    @Nullable private Boolean mergeConflictedCopies;
    @Nullable private Character keywordSeparator;
    private boolean isProtected;
    @Nullable private String librarySpecificFileDirectory;

    private final ContentSelectors contentSelectors = new ContentSelectors();

    private final Map<String, List<String>> unknownMetaData = new HashMap<>();
    private final SequencedMap<String, String> unknownJsonMetaData = new LinkedHashMap<>();
    private boolean isEventPropagationEnabled = true;
    private boolean encodingExplicitlySupplied;
    private boolean groupsInLegacyFormat;
    private List<String> skippedMigrations = List.of();
    @Nullable private String versionDBStructure;
    @Nullable private String aiLibraryId;
    private boolean containsSearchGroups;

    private boolean gitAutoPull;
    private boolean gitAutoCommit;
    private boolean gitAutoPush;

    /// Constructs an empty metadata.
    public MetaData() {
        // Do nothing
    }

    public Optional<SaveOrder> getSaveOrder() {
        return Optional.ofNullable(saveOrder);
    }

    public void setSaveOrder(SaveOrder saveOrder) {
        this.saveOrder = saveOrder;
        postChange();
    }

    public Optional<GroupTreeNode> getGroups() {
        return groupsRootBinding.getValue();
    }

    public OptionalBinding<GroupTreeNode> groupsBinding() {
        return groupsRootBinding;
    }

    /// Sets a new group root node. **WARNING **: This invalidates everything returned by getGroups() so far!!!
    public void setGroups(GroupTreeNode root) {
        setGroups(root, MetaDataChangeSource.LOCAL);
    }

    /// Sets a new group root node, reporting who is behind the change.
    ///
    /// The group panel writes its tree back through here after every operation it records, and so
    /// does undoing one, which is why this door can say [MetaDataChangeSource#JOURNAL].
    public void setGroups(GroupTreeNode root, MetaDataChangeSource source) {
        // Subscribed once per node. The group panel writes its tree back after every operation, and
        // most of those hand back the node already installed: subscribing again each time would
        // multiply the listeners on it, so one edit would then post as many events as operations
        // had been performed, and the panel would rebuild itself from inside its own rebuild.
        if (groupsRoot.getValue() != root) {
            groupsRoot.setValue(root);
            root.subscribeToDescendantChanged(_ -> groupsRootBinding.invalidate());
            root.subscribeToDescendantChanged(_ -> eventBus.post(new GroupUpdatedEvent(this)));
        } else {
            // The editor can replace a group definition while keeping the same root.
            groupsRootBinding.invalidate();
        }
        eventBus.post(new GroupUpdatedEvent(this));
        postChange(source);
    }

    /// Removes the group tree, so that the library has no groups at all — the state it is in before
    /// the first group is created.
    public void clearGroups() {
        clearGroups(MetaDataChangeSource.LOCAL);
    }

    /// Removes the group tree, reporting who is behind the change — see
    /// [#setGroups(GroupTreeNode,MetaDataChangeSource)].
    public void clearGroups(MetaDataChangeSource source) {
        markGroupsAsCurrent();
        groupsRoot.setValue(null);
        eventBus.post(new GroupUpdatedEvent(this));
        postChange(source);
    }

    public void setGroupSearchSyntaxVersion(Version version) {
        groupSearchSyntaxVersion = Optional.of(version);
        postChange();
    }

    /// `true` if the groups were read from the `groupstree` key JabRef 3.x wrote. Not part of [#equals(Object)]:
    /// it describes the file the data came from, not the data itself.
    public boolean isGroupsInLegacyFormat() {
        return groupsInLegacyFormat;
    }

    public void markGroupsAsLegacy() {
        groupsInLegacyFormat = true;
    }

    public void markGroupsAsCurrent() {
        groupsInLegacyFormat = false;
    }

    /// Ids of the library migrations the user declined; they are not offered again when the library is opened.
    public List<String> getSkippedMigrations() {
        return skippedMigrations;
    }

    public void setSkippedMigrations(List<String> skippedMigrations) {
        this.skippedMigrations = List.copyOf(skippedMigrations);
        postChange();
    }

    public void setSerializedGroupSearchSyntaxVersion(Optional<String> version, MetaDataChangeSource source) {
        groupSearchSyntaxVersion = version.map(Version::parse);
        postChange(source);
    }

    public Optional<String> getSerializedGroupSearchSyntaxVersion() {
        return groupSearchSyntaxVersion.map(Version::toString);
    }

    public Optional<Version> getGroupSearchSyntaxVersion() {
        return this.groupSearchSyntaxVersion;
    }

    public boolean containsSearchGroups() {
        return containsSearchGroups;
    }

    public void setContainsSearchGroups(boolean containsSearchGroups) {
        this.containsSearchGroups = containsSearchGroups;
    }

    public boolean isGitAutoPull() {
        return gitAutoPull;
    }

    public void setGitAutoPull(boolean gitAutoPull) {
        this.gitAutoPull = gitAutoPull;
        postChange();
    }

    public boolean isGitAutoCommit() {
        return gitAutoCommit;
    }

    public void setGitAutoCommit(boolean gitAutoCommit) {
        this.gitAutoCommit = gitAutoCommit;
        postChange();
    }

    public boolean isGitAutoPush() {
        return gitAutoPush;
    }

    public void setGitAutoPush(boolean gitAutoPush) {
        this.gitAutoPush = gitAutoPush;
        postChange();
    }

    /// @return the stored label patterns
    public AbstractCitationKeyPatterns getCiteKeyPatterns(GlobalCitationKeyPatterns globalPatterns) {
        AbstractCitationKeyPatterns bibtexKeyPatterns = new DatabaseCitationKeyPatterns(globalPatterns);

        // Add stored key patterns
        citeKeyPatterns.forEach(bibtexKeyPatterns::addCitationKeyPattern);
        getDefaultCiteKeyPattern().ifPresent(bibtexKeyPatterns::setDefaultValue);

        return bibtexKeyPatterns;
    }

    /// Updates the stored key patterns to the given key patterns.
    ///
    /// @param bibtexKeyPatterns the key patterns to update to. A reference to this object is stored internally and is returned at getCiteKeyPattern();
    public void setCiteKeyPattern(AbstractCitationKeyPatterns bibtexKeyPatterns) {
        CitationKeyPattern defaultValue = bibtexKeyPatterns.getDefaultValue();
        Map<EntryType, CitationKeyPattern> nonDefaultPatterns = bibtexKeyPatterns.getPatterns();
        setCiteKeyPattern(defaultValue, nonDefaultPatterns);
    }

    public void setCiteKeyPattern(CitationKeyPattern defaultValue, Map<EntryType, CitationKeyPattern> nonDefaultPatterns) {
        // Remove all patterns from metadata
        citeKeyPatterns.clear();

        // Set new value if it is not a default value
        for (Map.Entry<EntryType, CitationKeyPattern> pattern : nonDefaultPatterns.entrySet()) {
            citeKeyPatterns.put(pattern.getKey(), pattern.getValue().stringRepresentation());
        }

        // Store default pattern
        if (defaultValue.equals(CitationKeyPattern.NULL_CITATION_KEY_PATTERN)) {
            defaultCiteKeyPattern = null;
        } else {
            defaultCiteKeyPattern = defaultValue.stringRepresentation();
        }

        postChange();
    }

    public Optional<FieldFormatterCleanupActions> getSaveActions() {
        return Optional.ofNullable(saveActions);
    }

    public void setSaveActions(FieldFormatterCleanupActions saveActions) {
        this.saveActions = saveActions;
        postChange();
    }

    /// What the library itself asks JabFix to do, which is what is written back to the `.bib` file.
    ///
    /// This is the library's own configuration, so only reading the file and configuring the
    /// library set it -- not a command that merely wants different rules applied once, which hands
    /// them to the writer instead. Configuring a library is `JabFixConfiguration#configure`, which
    /// moves its Save Actions into the configuration as well.
    public Optional<LintSettings> getFormatting() {
        return Optional.ofNullable(formatting);
    }

    public void setFormatting(LintSettings formatting) {
        this.formatting = formatting;
        postChange();
    }

    public Optional<BibDatabaseMode> getMode() {
        return Optional.ofNullable(mode);
    }

    public void setMode(BibDatabaseMode mode) {
        if (mode == this.mode) {
            return;
        }

        this.mode = mode;
        postChange();
    }

    public Optional<AbbreviationType> getLibraryAbbreviationType() {
        return Optional.ofNullable(libraryAbbreviationType);
    }

    public void setLibraryAbbreviationType(AbbreviationType type) {
        if (type == this.libraryAbbreviationType) {
            return;
        }

        this.libraryAbbreviationType = type;
        postChange();
    }

    public void clearLibraryAbbreviationType() {
        if (this.libraryAbbreviationType == null) {
            return;
        }
        this.libraryAbbreviationType = null;
        postChange();
    }

    /// Whether external changes of the library file are merged into the library without asking; absent if the
    /// library does not decide this itself (then the global preference applies)
    public Optional<Boolean> getSynchronizeWithFile() {
        return Optional.ofNullable(synchronizeWithFile);
    }

    public void setSynchronizeWithFile(boolean synchronizeWithFile) {
        if (Objects.equals(this.synchronizeWithFile, synchronizeWithFile)) {
            return;
        }
        this.synchronizeWithFile = synchronizeWithFile;
        postChange();
    }

    public void clearSynchronizeWithFile() {
        if (this.synchronizeWithFile == null) {
            return;
        }
        this.synchronizeWithFile = null;
        postChange();
    }

    /// Whether conflicted copies left by a sync client next to the library file are merged into the library; absent
    /// if the library does not decide this itself (then the global preference applies)
    public Optional<Boolean> getMergeConflictedCopies() {
        return Optional.ofNullable(mergeConflictedCopies);
    }

    public void setMergeConflictedCopies(boolean mergeConflictedCopies) {
        if (Objects.equals(this.mergeConflictedCopies, mergeConflictedCopies)) {
            return;
        }
        this.mergeConflictedCopies = mergeConflictedCopies;
        postChange();
    }

    public void clearMergeConflictedCopies() {
        if (this.mergeConflictedCopies == null) {
            return;
        }
        this.mergeConflictedCopies = null;
        postChange();
    }

    /// The separator used in this library's keyword fields; absent if the library does not declare one (then the global preference applies)
    public Optional<Character> getKeywordSeparator() {
        return Optional.ofNullable(keywordSeparator);
    }

    public void setKeywordSeparator(Character keywordSeparator) {
        if (keywordSeparator.equals(this.keywordSeparator)) {
            return;
        }
        this.keywordSeparator = keywordSeparator;
        postChange();
    }

    public void clearKeywordSeparator() {
        if (this.keywordSeparator == null) {
            return;
        }
        this.keywordSeparator = null;
        postChange();
    }

    public boolean isProtected() {
        return isProtected;
    }

    public ContentSelectors getContentSelectors() {
        return contentSelectors;
    }

    public SortedSet<ContentSelector> getContentSelectorsSorted() {
        return contentSelectors.getContentSelectors();
    }

    public void addContentSelector(ContentSelector contentSelector) {
        this.contentSelectors.addContentSelector(contentSelector);
        postChange();
    }

    public void clearContentSelectors(Field field) {
        contentSelectors.removeSelector(field);
        postChange();
    }

    public List<String> getContentSelectorValuesForField(Field field) {
        return contentSelectors.getSelectorValuesForField(field);
    }

    public Optional<String> getLibrarySpecificFileDirectory() {
        return Optional.ofNullable(librarySpecificFileDirectory);
    }

    public void setLibrarySpecificFileDirectory(String path) {
        librarySpecificFileDirectory = path.trim();
        postChange();
    }

    public Optional<String> getVersionDBStructure() {
        return Optional.ofNullable(versionDBStructure);
    }

    public void setVersionDBStructure(String version) {
        versionDBStructure = version.trim();
        postChange();
    }

    public Optional<String> getAiLibraryId() {
        return Optional.ofNullable(aiLibraryId);
    }

    public void setAiLibraryId(String id) {
        this.aiLibraryId = id;
        postChange();
    }

    public Optional<String> getUserFileDirectory(String user) {
        return Optional.ofNullable(userFileDirectory.get(user));
    }

    public void markAsProtected() {
        isProtected = true;
        postChange();
    }

    public void clearLibrarySpecificFileDirectory() {
        librarySpecificFileDirectory = null;
        postChange();
    }

    public void setUserFileDirectory(String user, String path) {
        userFileDirectory.put(user, path);
        postChange();
    }

    public void clearUserFileDirectory(String user) {
        userFileDirectory.remove(user);
        postChange();
    }

    public Optional<Path> getLatexFileDirectory(String userHostString) {
        return Optional.ofNullable(latexFileDirectory.get(userHostString)).map(Path::of);
    }

    public void setLatexFileDirectory(String userHostString, String path) {
        latexFileDirectory.put(userHostString, path);
        postChange();
    }

    public void clearLatexFileDirectory(String userHostString) {
        latexFileDirectory.remove(userHostString);
        postChange();
    }

    public void markAsNotProtected() {
        isProtected = false;
        postChange();
    }

    public void clearSaveActions() {
        saveActions = null;
        postChange();
    }

    public void clearFormatting() {
        formatting = null;
        postChange();
    }

    public void clearSaveOrder() {
        saveOrder = null;
        postChange();
    }

    /// A detached copy of `other` with new identity and without listeners.
    public static MetaData copyOf(MetaData other) {
        MetaData copy = new MetaData();
        copy.overwriteWith(other);
        return copy;
    }

    /// Overwrites this instance's contents with those of `other`. **This instance survives**, and
    /// with it everything registered on its [EventBus] — installing `other` in the library instead
    /// would orphan every listener of the instance it replaced.
    public void overwriteWith(MetaData other) {
        overwriteWith(other, MetaDataChangeSource.LOCAL);
    }

    /// Overwrites this instance's contents with those of `other`, reporting who is behind the
    /// change. The door an [org.jabref.model.undo.UndoableMetaDataChange] goes through, which is
    /// why it can say [MetaDataChangeSource#JOURNAL].
    public void overwriteWith(MetaData other, MetaDataChangeSource source) {
        citeKeyPatterns.clear();
        citeKeyPatterns.putAll(other.citeKeyPatterns);
        userFileDirectory.clear();
        userFileDirectory.putAll(other.userFileDirectory);
        latexFileDirectory.clear();
        latexFileDirectory.putAll(other.latexFileDirectory);
        blgFilePathMap.clear();
        blgFilePathMap.putAll(other.blgFilePathMap);
        // Metadata reviews and undo cannot move the record of which copies have been handled.
        MetaData copyState = source == MetaDataChangeSource.JOURNAL ? this : other;
        List<String> mergedCopyVersions = copyState.getMergedConflictedCopyVersions();
        List<String> deletedCopyItems = copyState.getDeletedCopyItems();
        unknownMetaData.clear();
        unknownMetaData.putAll(other.unknownMetaData);
        setMergedConflictedCopyVersions(mergedCopyVersions);
        if (!deletedCopyItems.isEmpty()) {
            unknownMetaData.put(DELETED_COPY_ITEMS, deletedCopyItems);
        } else {
            unknownMetaData.remove(DELETED_COPY_ITEMS);
        }
        unknownJsonMetaData.clear();
        unknownJsonMetaData.putAll(other.unknownJsonMetaData);

        contentSelectors.setAll(other.contentSelectors.getContentSelectors());

        groupSearchSyntaxVersion = other.groupSearchSyntaxVersion;
        encoding = other.encoding;
        encodingExplicitlySupplied = other.encodingExplicitlySupplied;
        saveOrder = other.saveOrder;
        defaultCiteKeyPattern = other.defaultCiteKeyPattern;
        saveActions = other.saveActions;
        formatting = other.formatting;
        mode = other.mode;
        libraryAbbreviationType = other.libraryAbbreviationType;
        synchronizeWithFile = other.synchronizeWithFile;
        mergeConflictedCopies = other.mergeConflictedCopies;
        keywordSeparator = other.keywordSeparator;
        isProtected = other.isProtected;
        librarySpecificFileDirectory = other.librarySpecificFileDirectory;
        aiLibraryId = other.aiLibraryId;
        versionDBStructure = other.versionDBStructure;
        containsSearchGroups = other.containsSearchGroups;
        gitAutoPull = other.gitAutoPull;
        gitAutoCommit = other.gitAutoCommit;
        gitAutoPush = other.gitAutoPush;
        groupsInLegacyFormat = other.groupsInLegacyFormat;
        skippedMigrations = other.skippedMigrations;

        // Installing a copy of the tree already held would make the group panel rebuild it, which reruns the query of every search group
        if (!holdsSameGroups(groupsRoot.getValue(), other.groupsRoot.getValue())) {
            other.getGroups()
                 .map(GroupTreeNode::copySubtree)
                 .ifPresentOrElse(root -> setGroups(root, source), () -> clearGroups(source));
        }

        postChange(source);
    }

    /// Whether both trees have the same structure and share the very same groups, as a tree and its copy do.
    /// Equality of the groups is not enough, because it leaves out details such as the color.
    private static boolean holdsSameGroups(@Nullable GroupTreeNode one, @Nullable GroupTreeNode other) {
        if (one == null || other == null
                || one.getGroup() != other.getGroup()
                || one.getNumberOfChildren() != other.getNumberOfChildren()) {
            return false;
        }
        for (int i = 0; i < one.getNumberOfChildren(); i++) {
            if (!holdsSameGroups(one.getChildren().get(i), other.getChildren().get(i))) {
                return false;
            }
        }
        return true;
    }

    /// Posts a new [MetaDataChangedEvent] on the [EventBus].
    private void postChange() {
        postChange(MetaDataChangeSource.LOCAL);
    }

    /// Every setter reports [MetaDataChangeSource#LOCAL]; the two doors a recorded change goes
    /// through — [#setGroups(GroupTreeNode,MetaDataChangeSource)] and
    /// [#overwriteWith(MetaData,MetaDataChangeSource)] — say so instead.
    private void postChange(MetaDataChangeSource source) {
        if (isEventPropagationEnabled) {
            eventBus.post(new MetaDataChangedEvent(this, source));
        }
    }

    /// Returns the encoding used during parsing.
    public Optional<Charset> getEncoding() {
        return Optional.ofNullable(encoding);
    }

    public void setEncoding(Charset encoding) {
        setEncoding(encoding, ChangePropagation.POST_EVENT);
    }

    /// This method (with additional parameter) has been introduced to avoid event loops while saving a database.
    public void setEncoding(Charset encoding, ChangePropagation postChanges) {
        this.encoding = encoding;
        if (postChanges == ChangePropagation.POST_EVENT) {
            postChange();
        }
    }

    public boolean getEncodingExplicitlySupplied() {
        return encodingExplicitlySupplied;
    }

    /// Sets the indication whether the encoding was set using "% Encoding: ..." or whether it was detected "magically"
    public void setEncodingExplicitlySupplied(boolean encodingExplicitlySupplied) {
        this.encodingExplicitlySupplied = encodingExplicitlySupplied;
    }

    /// If disabled [MetaDataChangedEvent] will not be posted.
    public void setEventPropagation(boolean enabled) {
        this.isEventPropagationEnabled = enabled;
    }

    public void registerListener(Object listener) {
        this.eventBus.register(listener);
    }

    public void unregisterListener(Object listener) {
        try {
            this.eventBus.unregister(listener);
        } catch (IllegalArgumentException _) {
            // occurs if the event source has not been registered, should not prevent shutdown
        }
    }

    public Optional<String> getDefaultCiteKeyPattern() {
        return Optional.ofNullable(defaultCiteKeyPattern);
    }

    public boolean isEmpty() {
        return this.equals(new MetaData());
    }

    public Map<String, String> getUserFileDirectories() {
        return Collections.unmodifiableMap(userFileDirectory);
    }

    public Map<String, String> getLatexFileDirectories() {
        return Collections.unmodifiableMap(latexFileDirectory);
    }

    public List<String> getDeletedCopyItems() {
        return List.copyOf(unknownMetaData.getOrDefault(DELETED_COPY_ITEMS, List.of()));
    }

    /// Version receipts are written with the bibliographic changes they describe.
    public List<String> getMergedConflictedCopyVersions() {
        return List.copyOf(unknownMetaData.getOrDefault(MERGED_CONFLICTED_COPY_VERSIONS, List.of()));
    }

    public void setMergedConflictedCopyVersions(List<String> versions) {
        if (versions.isEmpty()) {
            unknownMetaData.remove(MERGED_CONFLICTED_COPY_VERSIONS);
        } else {
            unknownMetaData.put(MERGED_CONFLICTED_COPY_VERSIONS, List.copyOf(versions));
        }
    }

    public Map<String, List<String>> getUnknownMetaData() {
        return Collections.unmodifiableMap(unknownMetaData);
    }

    public void putUnknownMetaDataItem(String key, List<String> value) {
        unknownMetaData.put(key, value);
    }

    /// What the embedded JSON metadata said that this JabRef does not model, by key, each as the
    /// JSON text of its value, in the order the file had them.
    ///
    /// A library written by a newer JabRef is opened, saved and handed back with everything it
    /// arrived with, rather than with the parts this one happens to understand. This is the same
    /// promise [#getUnknownMetaData()] makes for the `jabref-meta:` items, kept the same way.
    public SequencedMap<String, String> getUnknownJsonMetaData() {
        return Collections.unmodifiableSequencedMap(unknownJsonMetaData);
    }

    public void putUnknownJsonMetaDataItem(String key, String json) {
        unknownJsonMetaData.put(key, json);
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof MetaData that)) {
            return false;
        }
        return (isProtected == that.isProtected)
                && Objects.equals(groupsRoot.getValue(), that.groupsRoot.getValue())
                && Objects.equals(encoding, that.encoding)
                && Objects.equals(encodingExplicitlySupplied, that.encodingExplicitlySupplied)
                && Objects.equals(saveOrder, that.saveOrder)
                && Objects.equals(citeKeyPatterns, that.citeKeyPatterns)
                && Objects.equals(userFileDirectory, that.userFileDirectory)
                && Objects.equals(latexFileDirectory, that.latexFileDirectory)
                && Objects.equals(defaultCiteKeyPattern, that.defaultCiteKeyPattern)
                && Objects.equals(saveActions, that.saveActions)
                && Objects.equals(formatting, that.formatting)
                && (mode == that.mode)
                && (libraryAbbreviationType == that.libraryAbbreviationType)
                && Objects.equals(synchronizeWithFile, that.synchronizeWithFile)
                && Objects.equals(mergeConflictedCopies, that.mergeConflictedCopies)
                && Objects.equals(keywordSeparator, that.keywordSeparator)
                && Objects.equals(librarySpecificFileDirectory, that.librarySpecificFileDirectory)
                && Objects.equals(contentSelectors, that.contentSelectors)
                && Objects.equals(versionDBStructure, that.versionDBStructure)
                && Objects.equals(aiLibraryId, that.aiLibraryId)
                && Objects.equals(skippedMigrations, that.skippedMigrations)
                && (gitAutoPull == that.gitAutoPull)
                && (gitAutoCommit == that.gitAutoCommit)
                && (gitAutoPush == that.gitAutoPush);
    }

    @Override
    public int hashCode() {
        return Objects.hash(isProtected, groupsRoot.getValue(), encoding, encodingExplicitlySupplied, saveOrder, citeKeyPatterns, userFileDirectory,
                latexFileDirectory, defaultCiteKeyPattern, saveActions, formatting, mode, keywordSeparator, librarySpecificFileDirectory, contentSelectors, versionDBStructure, aiLibraryId, skippedMigrations, gitAutoPull, gitAutoCommit, gitAutoPush);
    }

    @Override
    public String toString() {
        return "MetaData [citeKeyPatterns=" + citeKeyPatterns + ", userFileDirectory=" + userFileDirectory + ", laTexFileDirectory=" + latexFileDirectory + ", groupsRoot=" + groupsRoot + ", encoding=" + encoding + ", saveOrderConfig=" + saveOrder + ", defaultCiteKeyPattern=" + defaultCiteKeyPattern + ", saveActions=" + saveActions + ", formatting=" + formatting + ", mode=" + mode + ", keywordSeparator=" + keywordSeparator + ", isProtected=" + isProtected + ", librarySpecificFileDirectory=" + librarySpecificFileDirectory + ", contentSelectors=" + contentSelectors + ", encodingExplicitlySupplied=" + encodingExplicitlySupplied + ", VersionDBStructure=" + versionDBStructure + ", aiLibraryId=" + aiLibraryId + ", skippedMigrations=" + skippedMigrations + ", gitAutoPull=" + gitAutoPull + ", gitAutoCommit=" + gitAutoCommit + ", gitAutoPush=" + gitAutoPush + "]";
    }

    public Optional<Path> getBlgFilePath(String user) {
        return Optional.ofNullable(blgFilePathMap.get(user));
    }

    public void setBlgFilePath(String user, Path path) {
        blgFilePathMap.put(user, path);
        postChange();
    }

    public void clearBlgFilePath(String user) {
        blgFilePathMap.remove(user);
        postChange();
    }

    public Map<String, Path> getBlgFilePaths() {
        return blgFilePathMap;
    }
}
