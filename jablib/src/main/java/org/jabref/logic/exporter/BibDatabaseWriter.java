package org.jabref.logic.exporter;

import java.io.IOException;
import java.io.Writer;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jabref.logic.bibtex.BibEntryWriter;
import org.jabref.logic.bibtex.EntryBracket;
import org.jabref.logic.bibtex.FieldPreferences;
import org.jabref.logic.bibtex.FieldWriter;
import org.jabref.logic.bibtex.comparator.BibtexStringComparator;
import org.jabref.logic.bibtex.comparator.CrossRefEntryComparator;
import org.jabref.logic.bibtex.comparator.FieldComparator;
import org.jabref.logic.bibtex.comparator.FieldComparatorStack;
import org.jabref.logic.bibtex.comparator.IdComparator;
import org.jabref.logic.citationkeypattern.CitationKeyGenerator;
import org.jabref.logic.citationkeypattern.CitationKeyPatternPreferences;
import org.jabref.logic.citationkeypattern.GlobalCitationKeyPatterns;
import org.jabref.logic.cleanup.AbbreviateJournalCleanup;
import org.jabref.logic.cleanup.FieldFormatterCleanup;
import org.jabref.logic.cleanup.FieldFormatterCleanupActions;
import org.jabref.logic.cleanup.NormalizeWhitespacesCleanup;
import org.jabref.logic.cleanup.ProtectedTermsLoaderAware;
import org.jabref.logic.formatter.bibtexfields.TrimWhitespaceFormatter;
import org.jabref.logic.journals.JournalAbbreviationRepository;
import org.jabref.logic.lint.JabFix;
import org.jabref.logic.lint.JabFixConfiguration;
import org.jabref.logic.lint.JabFixResult;
import org.jabref.logic.lint.rule.Finding;
import org.jabref.logic.lint.rule.RuleSet;
import org.jabref.logic.lint.rules.EntryBracketsRule;
import org.jabref.logic.preferences.CliPreferences;
import org.jabref.logic.protectedterms.ProtectedTermsLoader;
import org.jabref.logic.util.strings.StringUtil;
import org.jabref.model.FieldChange;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.database.BibDatabaseMode;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryType;
import org.jabref.model.entry.BibEntryTypesManager;
import org.jabref.model.entry.BibtexString;
import org.jabref.model.entry.field.InternalField;
import org.jabref.model.metadata.LintSettings;
import org.jabref.model.metadata.MetaData;
import org.jabref.model.metadata.SaveOrder;
import org.jabref.model.metadata.SelfContainedSaveOrder;

import org.jooq.lambda.Unchecked;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/// Writes a .bib file following the BibTeX / BibLaTeX format using the provided [BibWriter]
///
/// The opposite class is [org.jabref.logic.importer.fileformat.BibtexImporter]
public class BibDatabaseWriter {
    public enum SaveType { WITH_JABREF_META_DATA, PLAIN_BIBTEX }

    public static final String DATABASE_ID_PREFIX = "DBID:";
    private static final Logger LOGGER = LoggerFactory.getLogger(BibDatabaseWriter.class);
    private static final Pattern REFERENCE_PATTERN = Pattern.compile("(#[A-Za-z]+#)"); // Used to detect string references in strings
    private static final String COMMENT_PREFIX = "@Comment";
    private static final String PREAMBLE_PREFIX = "@Preamble";

    private static final String STRING_PREFIX = "@String";

    protected final BibWriter bibWriter;
    protected final SelfContainedSaveConfiguration saveConfiguration;
    protected final CitationKeyPatternPreferences keyPatternPreferences;
    protected final List<FieldChange> saveActionsFieldChanges = new ArrayList<>();
    protected final BibEntryTypesManager entryTypesManager;
    protected final FieldPreferences fieldPreferences;

    private final List<Finding> findings = new ArrayList<>();

    @Nullable private JournalAbbreviationRepository journalAbbreviationRepository;
    @Nullable private Supplier<ProtectedTermsLoader> protectedTermsLoaderSupplier;
    /// Present for a formatter run, with the settings it lays over the library's.
    private Optional<LintSettings> formatterRun = Optional.empty();
    /// What encloses an entry this save writes anew, which the rules it applies settle. A rule can
    /// only repair what was read, and what is written anew must not be what it reports next time.
    /// Empty where JabFix does not format the save, which writes braces as it always has.
    private Optional<EntryBracket> entryBracket = Optional.empty();
    private boolean useFJournalField;
    private Consumer<Runnable> mutationScheduler = Runnable::run;

    public BibDatabaseWriter(@NonNull BibWriter bibWriter,
                             SelfContainedSaveConfiguration saveConfiguration,
                             FieldPreferences fieldPreferences,
                             CitationKeyPatternPreferences keyPatternPreferences,
                             BibEntryTypesManager entryTypesManager) {
        this.bibWriter = bibWriter;
        this.saveConfiguration = saveConfiguration;
        this.keyPatternPreferences = keyPatternPreferences;
        this.fieldPreferences = fieldPreferences;
        this.entryTypesManager = entryTypesManager;
        assert saveConfiguration.getSaveOrder().getOrderType() != SaveOrder.OrderType.TABLE;
    }

    /// Convenience constructor. One can directly call [#writeDatabase(BibDatabaseContext)] afterward.
    ///
    /// @param writer             the output to use
    /// @param bibDatabaseContext - used to get the newline
    /// @param preferences        - used to read all the preferences
    public BibDatabaseWriter(@NonNull Writer writer,
                             @NonNull BibDatabaseContext bibDatabaseContext,
                             @NonNull CliPreferences preferences) {
        this(new BibWriter(writer, bibDatabaseContext.getDatabase().getNewLineSeparator()),
                preferences.getSelfContainedExportConfiguration(),
                preferences.getFieldPreferences(),
                preferences.getCitationKeyPatternPreferences(),
                preferences.getCustomEntryTypesRepository());
        Optional.ofNullable(preferences.getProtectedTermsPreferences())
                .ifPresent(terms -> withProtectedTermsLoader(() -> new ProtectedTermsLoader(terms)));
    }

    private static List<FieldChange> applySaveActions(List<BibEntry> toChange,
                                                      MetaData metaData,
                                                      FieldPreferences fieldPreferences,
                                                      @Nullable Supplier<ProtectedTermsLoader> protectedTermsLoaderSupplier,
                                                      Consumer<Runnable> mutationScheduler) {
        List<FieldChange> changes = new ArrayList<>();

        Optional<FieldFormatterCleanupActions> saveActions = metaData.getSaveActions();
        saveActions.ifPresent(actions -> {
            if (actions.isEnabled() && !toChange.isEmpty()) {
                ProtectedTermsLoader protectedTermsLoader = resolveProtectedTermsLoader(actions, protectedTermsLoaderSupplier);
                Character keywordSeparator = metaData.getKeywordSeparator().orElse(null);
                // save actions defined -> apply for every entry
                for (BibEntry entry : toChange) {
                    changes.addAll(actions.applySaveActions(entry, keywordSeparator, protectedTermsLoader, mutationScheduler));
                }
            }
        });

        // Trim and normalize all white spaces
        FieldFormatterCleanup trimWhiteSpaces = new FieldFormatterCleanup(InternalField.INTERNAL_ALL_FIELD, new TrimWhitespaceFormatter());
        NormalizeWhitespacesCleanup normalizeWhitespacesCleanup = new NormalizeWhitespacesCleanup(fieldPreferences);
        for (BibEntry entry : toChange) {
            // Only apply the trimming if the entry itself has other changes (e.g., by the user or by save actions)
            if (entry.hasChanged()) {
                changes.addAll(trimWhiteSpaces.cleanup(entry, mutationScheduler));
                changes.addAll(normalizeWhitespacesCleanup.cleanup(entry, mutationScheduler));
            }
        }

        return changes;
    }

    public static List<FieldChange> applySaveActions(BibEntry entry, MetaData metaData, FieldPreferences fieldPreferences) {
        return applySaveActions(List.of(entry), metaData, fieldPreferences, null, Runnable::run);
    }

    private static @Nullable ProtectedTermsLoader resolveProtectedTermsLoader(FieldFormatterCleanupActions actions,
                                                                              @Nullable Supplier<ProtectedTermsLoader> protectedTermsLoaderSupplier) {
        boolean needsProtectedTerms = actions.getConfiguredActions().stream().anyMatch(action -> action.getFormatter() instanceof ProtectedTermsLoaderAware);
        if (!needsProtectedTerms) {
            return null;
        }
        return Optional.ofNullable(protectedTermsLoaderSupplier).map(Supplier::get).orElse(null);
    }

    /// Whether JabFix brings the entries into shape: for a library that carries a configuration, and
    /// in a formatter run, which reports whatever it applies. Any other library is saved the way it
    /// always was.
    private boolean appliesRules(BibDatabaseContext bibDatabaseContext) {
        return formatterRun.isPresent() || bibDatabaseContext.getMetaData().getFormatting().isPresent();
    }

    /// Brings the entries into the shape the library asks for, before they are written.
    // [impl->req~logic.exporter.lint-on-save~1]
    private List<FieldChange> cleanupEntries(BibDatabaseContext bibDatabaseContext, List<BibEntry> entries) {
        if (appliesRules(bibDatabaseContext)) {
            return applyRules(bibDatabaseContext, entries);
        }
        return applySaveActions(entries, bibDatabaseContext.getMetaData(), fieldPreferences, protectedTermsLoaderSupplier, mutationScheduler);
    }

    /// Applies the rules the library and this save ask for, each going as far as they say on the
    /// field in question -- reported only, or repaired.
    private List<FieldChange> applyRules(BibDatabaseContext bibDatabaseContext, List<BibEntry> entries) {
        MetaData metaData = bibDatabaseContext.getMetaData();
        LintSettings applied = JabFixConfiguration.applied(metaData, formatterRun.orElse(LintSettings.NONE));
        RuleSet rules = RuleSet.configuredBy(applied, metaData, fieldPreferences);
        entryBracket = Optional.of(EntryBracketsRule.bracketOf(applied));

        JabFixResult result = new JabFix(rules).apply(entries, mutationScheduler);
        findings.addAll(result.findings());
        return result.changes();
    }

    private static List<Comparator<BibEntry>> getSaveComparators(SaveOrder saveOrder) {
        List<Comparator<BibEntry>> comparators = new ArrayList<>();

        // Take care, using CrossRefEntry-Comparator, that referred entries occur after referring
        // ones. This is a necessary requirement for BibTeX to be able to resolve referenced entries correctly.
        comparators.add(new CrossRefEntryComparator());

        if (saveOrder.getOrderType() == SaveOrder.OrderType.ORIGINAL) {
            // entries will be sorted based on their internal IDs
            comparators.add(new IdComparator());
        } else {
            // use configured sorting strategy
            List<FieldComparator> fieldComparators = saveOrder.getSortCriteria().stream()
                                                              .map(FieldComparator::new)
                                                              .toList();
            comparators.addAll(fieldComparators);
            comparators.add(new FieldComparator(InternalField.KEY_FIELD));
        }

        return comparators;
    }

    /// We have begun to use getSortedEntries() for both database save operations and non-database save operations. In a
    /// non-database save operation (such as the exportDatabase call), we do not wish to use the global preference of
    /// saving in standard order.
    public static List<BibEntry> getSortedEntries(@NonNull List<BibEntry> entriesToSort,
                                                  @NonNull SelfContainedSaveOrder saveOrder) {
        List<Comparator<BibEntry>> comparators = getSaveComparators(saveOrder);
        FieldComparatorStack<BibEntry> comparatorStack = new FieldComparatorStack<>(comparators);

        List<BibEntry> sorted = new ArrayList<>(entriesToSort);
        sorted.sort(comparatorStack);
        return sorted;
    }

    public List<FieldChange> getSaveActionsFieldChanges() {
        return Collections.unmodifiableList(saveActionsFieldChanges);
    }

    public BibDatabaseWriter withJournalAbbreviationRepository(@NonNull JournalAbbreviationRepository repository, boolean useFJournalField) {
        this.journalAbbreviationRepository = repository;
        this.useFJournalField = useFJournalField;
        return this;
    }

    public BibDatabaseWriter withProtectedTermsLoader(@NonNull ProtectedTermsLoader protectedTermsLoader) {
        this.protectedTermsLoaderSupplier = () -> protectedTermsLoader;
        return this;
    }

    public BibDatabaseWriter withProtectedTermsLoader(@NonNull Supplier<ProtectedTermsLoader> protectedTermsLoaderSupplier) {
        this.protectedTermsLoaderSupplier = protectedTermsLoaderSupplier;
        return this;
    }

    /// Routes [BibEntry] field mutations performed while saving to the correct thread.
    /// The scheduler must execute each mutation synchronously so the written file contains it.
    public BibDatabaseWriter withMutationScheduler(Consumer<Runnable> mutationScheduler) {
        this.mutationScheduler = mutationScheduler;
        return this;
    }

    /// Makes this save a formatter run: JabFix brings the entries into shape with `runSettings` laid
    /// over what the library asks for, for this save alone -- also in a library that carries no
    /// configuration -- and nothing is changed that no rule reported: no citation key is generated
    /// and no journal abbreviated. The library's own configuration is left as it is, so
    /// `runSettings` is not written to the file.
    ///
    /// Even [LintSettings#NONE] makes a formatter run, so this is for a command that formats a
    /// library, not for an ordinary save that only wants rules of its own.
    public BibDatabaseWriter asFormatterRun(@NonNull LintSettings runSettings) {
        this.formatterRun = Optional.of(runSettings);
        return this;
    }

    /// What the rules reported while writing, in the order they were reported.
    ///
    /// A library that carries [LintSettings], or is saved as a formatter run ([#asFormatterRun]), is
    /// brought into shape by JabFix instead of by the Save Actions and the whitespace cleanup this
    /// writer would apply itself. Citation keys are still generated and journals abbreviated on an
    /// ordinary save, as the user's preferences and the library ask: configuring a library must not
    /// switch off what its other users rely on. Only a formatter run leaves them out.
    ///
    /// @return the findings; empty for a library that JabFix does not format, which is saved as always
    public List<Finding> getFindings() {
        return Collections.unmodifiableList(findings);
    }

    /// Saves the complete database.
    public void writeDatabase(@NonNull BibDatabaseContext bibDatabaseContext) throws IOException {
        List<BibEntry> entries = bibDatabaseContext.getDatabase().getEntries()
                                                   .stream()
                                                   .filter(entry -> !entry.isEmpty())
                                                   .toList();
        writePartOfDatabase(bibDatabaseContext, entries);
    }

    /// Saves the database, including only the specified entries.
    ///
    /// @param entries A list of entries to save. The list itself is not modified in this code
    public void writePartOfDatabase(BibDatabaseContext bibDatabaseContext, List<BibEntry> entries) throws IOException {
        Optional<String> sharedDatabaseIDOptional = bibDatabaseContext.getDatabase().getSharedDatabaseID();
        sharedDatabaseIDOptional.ifPresent(Unchecked.consumer(this::writeDatabaseID));

        // Some file formats write something at the start of the file (like the encoding)
        if (saveConfiguration.getSaveType() == SaveType.WITH_JABREF_META_DATA) {
            Charset charset = bibDatabaseContext.getMetaData().getEncoding().orElse(StandardCharsets.UTF_8);
            writeProlog(bibDatabaseContext, charset);
        }

        bibWriter.finishBlock();

        // Write preamble if there is one.
        writePreamble(bibDatabaseContext.getDatabase().getPreamble().orElse(""));

        // Write strings if there are any.
        writeStrings(bibDatabaseContext.getDatabase());

        // Write database entries.
        List<BibEntry> sortedEntries = getSortedEntries(entries, saveConfiguration.getSelfContainedSaveOrder());

        // FIXME: "Clean" architecture violation: We modify the entries here, which should not happen during a write
        //        The cleanup should be done before the write operation
        saveActionsFieldChanges.addAll(cleanupEntries(bibDatabaseContext, sortedEntries));

        if (formatterRun.isEmpty() && journalAbbreviationRepository != null && saveConfiguration.getSaveType() == SaveType.WITH_JABREF_META_DATA) {
            bibDatabaseContext.getMetaData().getLibraryAbbreviationType().ifPresent(abbreviationType -> {
                AbbreviateJournalCleanup cleanup = new AbbreviateJournalCleanup(
                        bibDatabaseContext.getDatabase(), journalAbbreviationRepository, abbreviationType, useFJournalField);
                for (BibEntry entry : sortedEntries) {
                    saveActionsFieldChanges.addAll(cleanup.cleanup(entry, mutationScheduler));
                }
            });
        }

        if (formatterRun.isEmpty() && keyPatternPreferences.shouldGenerateCiteKeysBeforeSaving()) {
            List<FieldChange> keyChanges = generateCitationKeys(bibDatabaseContext, sortedEntries, mutationScheduler);
            saveActionsFieldChanges.addAll(keyChanges);
        }

        // Map to collect entry type definitions that we must save along with entries using them.
        SortedSet<BibEntryType> typesToWrite = new TreeSet<>();

        for (BibEntry entry : sortedEntries) {
            // Check if we must write the type definition for this
            // entry, as well. Our criterion is that all non-standard
            // types (*not* all customized standard types) must be written.
            if (entryTypesManager.isCustomType(entry.getType(), bibDatabaseContext.getMode())) {
                // If user-defined entry type, then add it
                // Otherwise (enrich returns empty optional) it is a completely unknown entry type, so ignore it
                entryTypesManager.enrich(entry.getType(), bibDatabaseContext.getMode()).ifPresent(typesToWrite::add);
            }

            writeEntry(entry, bibDatabaseContext.getMode());
        }

        if (saveConfiguration.getSaveType() == SaveType.WITH_JABREF_META_DATA) {
            // Write meta data.
            writeMetaData(bibDatabaseContext.getMetaData(), keyPatternPreferences.getKeyPatterns());

            // Write type definitions, if any:
            writeEntryTypeDefinitions(typesToWrite);
        }

        // finally write whatever remains of the file, but at least a concluding newline
        writeEpilogue(bibDatabaseContext.getDatabase().getEpilog());
    }

    protected void writeProlog(BibDatabaseContext bibDatabaseContext, Charset encoding) throws IOException {
        // We write the encoding if
        //   - it is provided (!= null)
        //   - explicitly set in the .bib file OR not equal to UTF_8
        // Otherwise, we do not write anything and return
        if ((encoding == null) || (!bibDatabaseContext.getMetaData().getEncodingExplicitlySupplied() && (encoding.equals(StandardCharsets.UTF_8)))) {
            return;
        }

        // Writes the file encoding information.
        bibWriter.write("% ");
        bibWriter.writeLine(SaveConfiguration.ENCODING_PREFIX + encoding);
    }

    // [impl->req~logic.exporter.entry-bracket~1]
    protected void writeEntry(BibEntry entry, BibDatabaseMode mode) throws IOException {
        EntryBracket bracket = entryBracket.map(configured -> EntryBracketsRule.bracketFor(entry, configured))
                                           .orElse(EntryBracket.BRACES);
        BibEntryWriter bibtexEntryWriter = new BibEntryWriter(new FieldWriter(fieldPreferences), entryTypesManager, bracket);
        bibtexEntryWriter.write(entry, bibWriter, mode, saveConfiguration.shouldReformatFile());
    }

    protected void writeEpilogue(String epilogue) throws IOException {
        if (!StringUtil.isNullOrEmpty(epilogue)) {
            bibWriter.write(epilogue);
            bibWriter.finishBlock();
        }
    }

    /// Writes all data to the specified writer, using each object's toString() method.
    protected void writeMetaData(@NonNull MetaData metaData,
                                 GlobalCitationKeyPatterns globalCiteKeyPattern) throws IOException {
        Map<String, String> serializedMetaData = MetaDataSerializer.getSerializedStringMap(
                metaData,
                globalCiteKeyPattern);

        for (Map.Entry<String, String> metaItem : serializedMetaData.entrySet()) {
            writeMetaDataItem(metaItem);
        }

        writeMetaDataJson(metaData);
    }

    /// Writes the metadata that is kept as one embedded JSON object, after the `jabref-meta:` items
    /// and only where there is any, so that a library which has never had such a comment is written
    /// exactly as it was before.
    protected void writeMetaDataJson(@NonNull MetaData metaData) throws IOException {
        Optional<String> json = JsonMetaDataSerializer.serialize(metaData);
        if (json.isEmpty()) {
            return;
        }

        // Line breaks of the writer's own kind: BibWriter translates them to the library's.
        bibWriter.write(COMMENT_PREFIX + "{" + MetaData.META_FLAG_V1 + "\n");
        bibWriter.write(json.get());
        bibWriter.writeLine("\n}");
        bibWriter.finishBlock();
    }

    protected void writeMetaDataItem(Map.Entry<String, String> metaItem) throws IOException {
        bibWriter.write(COMMENT_PREFIX + "{");
        bibWriter.write(MetaData.META_FLAG);
        bibWriter.write(metaItem.getKey());
        bibWriter.write(":");
        bibWriter.write(metaItem.getValue());
        bibWriter.write("}");
        bibWriter.finishBlock();
    }

    protected void writePreamble(String preamble) throws IOException {
        if (!StringUtil.isNullOrEmpty(preamble)) {
            bibWriter.write(PREAMBLE_PREFIX + "{");
            bibWriter.write(preamble);
            bibWriter.writeLine("}");
            bibWriter.finishBlock();
        }
    }

    protected void writeDatabaseID(String sharedDatabaseID) throws IOException {
        bibWriter.write("% ");
        bibWriter.write(DATABASE_ID_PREFIX);
        bibWriter.write(" ");
        bibWriter.writeLine(sharedDatabaseID);
    }

    /// Write all strings in alphabetical order, modified to produce a safe (for BibTeX) order of the strings if they
    /// reference each other.
    ///
    /// @param database The database whose strings we should write.
    private void writeStrings(BibDatabase database) throws IOException {
        List<BibtexString> strings = database.getStringKeySet()
                                             .stream()
                                             .map(database::getString)
                                             .flatMap(Optional::stream)
                                             .sorted(new BibtexStringComparator(true))
                                             .toList();
        // First, make a Map of all entries:
        Map<String, BibtexString> remaining = new HashMap<>();
        int maxKeyLength = 0;
        for (BibtexString string : strings) {
            remaining.put(string.getName(), string);
            maxKeyLength = Math.max(maxKeyLength, string.getName().length());
        }

        for (BibtexString.Type t : BibtexString.Type.values()) {
            for (BibtexString bs : strings) {
                if (remaining.containsKey(bs.getName()) && (bs.getType() == t)) {
                    writeString(bs, remaining, maxKeyLength);
                }
            }
        }

        bibWriter.finishBlock();
    }

    protected void writeString(BibtexString bibtexString, Map<String, BibtexString> remaining, int maxKeyLength)
            throws IOException {
        // First remove this from the "remaining" list so it can't cause problem with circular refs:
        remaining.remove(bibtexString.getName());

        // Then we go through the string looking for references to other strings. If we find references
        // to strings that we will write, but still haven't, we write those before proceeding. This ensures
        // that the string order will be acceptable for BibTeX.
        String content = bibtexString.getContent();
        Matcher m;
        while ((m = REFERENCE_PATTERN.matcher(content)).find()) {
            String foundLabel = m.group(1);
            int restIndex = content.indexOf(foundLabel) + foundLabel.length();
            content = content.substring(restIndex);
            String label = foundLabel.substring(1, foundLabel.length() - 1);

            // If the label we found exists as a key in the "remaining" Map, we go on and write it now:
            if (remaining.containsKey(label)) {
                BibtexString referred = remaining.get(label);
                writeString(referred, remaining, maxKeyLength);
            }
        }

        writeString(bibtexString, maxKeyLength);
    }

    protected void writeString(BibtexString bibtexString, int maxKeyLength) throws IOException {
        // If the string has not been modified, write it back as it was
        if (!saveConfiguration.shouldReformatFile() && !bibtexString.hasChanged()) {
            LOGGER.debug("Writing parsed serialization {}.", bibtexString.getParsedSerialization());
            bibWriter.write(bibtexString.getParsedSerialization());
            return;
        }

        // Write user comments
        String userComments = bibtexString.getUserComments();
        if (!userComments.isEmpty()) {
            bibWriter.writeLine(userComments);
        }

        bibWriter.write(STRING_PREFIX + "{" + bibtexString.getName()
                + " ".repeat(maxKeyLength - bibtexString.getName().length()) + " = ");
        if (bibtexString.getContent().isEmpty()) {
            bibWriter.write("{}");
        } else {
            String formatted = new FieldWriter(fieldPreferences)
                    .write(InternalField.BIBTEX_STRING, bibtexString.getContent());
            bibWriter.write(formatted);
        }

        bibWriter.writeLine("}");
    }

    protected void writeEntryTypeDefinitions(SortedSet<BibEntryType> types) throws IOException {
        for (BibEntryType type : types) {
            writeEntryTypeDefinition(type);
        }
    }

    protected void writeEntryTypeDefinition(BibEntryType customType) throws IOException {
        bibWriter.write(COMMENT_PREFIX + "{");
        bibWriter.write(MetaDataSerializer.serializeCustomEntryTypesV2(customType));
        bibWriter.writeLine("}");
        bibWriter.finishBlock();

        bibWriter.write(COMMENT_PREFIX + "{");
        bibWriter.write(MetaDataSerializer.serializeCustomEntryTypes(customType));
        bibWriter.writeLine("}");
        bibWriter.finishBlock();
    }

    /// Generate keys for all entries that are lacking keys.
    protected List<FieldChange> generateCitationKeys(BibDatabaseContext databaseContext,
                                                     List<BibEntry> entries,
                                                     Consumer<Runnable> mutationScheduler) {
        List<FieldChange> changes = new ArrayList<>();
        CitationKeyGenerator keyGenerator = new CitationKeyGenerator(databaseContext, keyPatternPreferences);
        for (BibEntry bes : entries) {
            Optional<String> oldKey = bes.getCitationKey();
            if (StringUtil.isBlank(oldKey)) {
                mutationScheduler.accept(() -> {
                    if (StringUtil.isBlank(bes.getCitationKey())) {
                        keyGenerator.generateAndSetKey(bes).ifPresent(changes::add);
                    }
                });
            }
        }
        return changes;
    }
}
