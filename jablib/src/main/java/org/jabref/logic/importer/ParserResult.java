package org.jabref.logic.importer;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.jabref.logic.util.io.FileSnapshot;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.database.BibDatabases;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryType;
import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.field.InternalField;
import org.jabref.model.metadata.MetaData;

import com.google.common.collect.Multimap;
import com.google.common.collect.MultimapBuilder;
import org.jspecify.annotations.Nullable;

public class ParserResult {
    private final Set<BibEntryType> entryTypes;
    private final Multimap<Range, String> warnings;

    /// Handed out as is, so that everyone working on the result works on the same library. An undo journal is looked
    /// up by its context: a change recorded while the library is still loading (e.g., an accepted backup change) has
    /// to land in the journal of the tab that later shows the library.
    /// [impl->req~jabgui.autosaveandbackup.accepted-backup-changes-undoable~1]
    private BibDatabaseContext databaseContext;
    private boolean invalid;
    private boolean skippedEntries;
    private boolean changedOnMigration = false;
    @Nullable private FileSnapshot loadedFileState;

    private final Map<BibEntry, Range> articleRanges = new IdentityHashMap<>();
    private final Map<BibEntry, Map<Field, Range>> fieldRanges = new IdentityHashMap<>();

    public ParserResult() {
        this(List.of());
    }

    public ParserResult(Collection<BibEntry> entries) {
        this(new BibDatabase(BibDatabases.purgeEmptyEntries(entries)));
    }

    public ParserResult(BibDatabase database) {
        this(database, new MetaData(), new HashSet<>());
    }

    public ParserResult(BibDatabase database,
                        MetaData metaData,
                        Set<BibEntryType> entryTypes) {
        this.databaseContext = new BibDatabaseContext(database, metaData);
        this.entryTypes = entryTypes;
        this.warnings = MultimapBuilder.hashKeys().hashSetValues().build();
    }

    public static ParserResult fromErrorMessage(String message) {
        ParserResult parserResult = new ParserResult();
        parserResult.addWarning(Range.NULL_RANGE, message);
        parserResult.setInvalid(true);
        return parserResult;
    }

    private static String getErrorMessage(Exception exception) {
        String errorMessage = getMessageOrType(exception);
        if (exception.getCause() != null) {
            errorMessage += " Caused by: " + getMessageOrType(exception.getCause());
        }
        return errorMessage;
    }

    /// Exceptions do not need to have a message, for example most [NullPointerException]s and [java.io.EOFException]s.
    private static String getMessageOrType(Throwable throwable) {
        return Optional.ofNullable(throwable.getLocalizedMessage()).orElseGet(throwable::toString);
    }

    public static ParserResult fromError(Exception exception) {
        return fromErrorMessage(getErrorMessage(exception));
    }

    public BibDatabase getDatabase() {
        return databaseContext.getDatabase();
    }

    public MetaData getMetaData() {
        return databaseContext.getMetaData();
    }

    /// A context cannot exchange its metadata, so this starts a new context. Meant for the parser, which sets the
    /// metadata before anyone asks for the context.
    public void setMetaData(MetaData md) {
        Optional<Path> path = getPath();
        databaseContext = new BibDatabaseContext(databaseContext.getDatabase(), md);
        path.ifPresent(this::setPath);
    }

    public Set<BibEntryType> getEntryTypes() {
        return entryTypes;
    }

    public Optional<Path> getPath() {
        return databaseContext.getDatabasePath();
    }

    public void setPath(Path path) {
        databaseContext.setDatabasePath(path);
    }

    /// Add a parser warning.
    ///
    /// @param s String Warning text. Must be pre-translated. Only added if there isn't already a dupe.
    public void addWarning(String s) {
        addWarning(Range.NULL_RANGE, s);
    }

    public void addWarning(Range range, String s) {
        warnings.put(range, s);
    }

    public void addException(Range range, Exception exception) {
        String errorMessage = getErrorMessage(exception);
        addWarning(range, errorMessage);
    }

    public boolean hasWarnings() {
        return !warnings.isEmpty();
    }

    public List<String> warnings() {
        return new ArrayList<>(warnings.values());
    }

    public Multimap<Range, String> getWarningsMap() {
        return warnings;
    }

    public void addSkippedEntryWarning(Range range, String message) {
        addWarning(range, message);
        skippedEntries = true;
    }

    public boolean hasSkippedEntries() {
        return skippedEntries;
    }

    public boolean isInvalid() {
        return invalid;
    }

    public void setInvalid(boolean invalid) {
        this.invalid = invalid;
    }

    public String getErrorMessage() {
        return String.join("\n", warnings());
    }

    public BibDatabaseContext getDatabaseContext() {
        return databaseContext;
    }

    public void setDatabaseContext(BibDatabaseContext bibDatabaseContext) {
        databaseContext = bibDatabaseContext;
    }

    public boolean isEmpty() {
        return !this.getDatabase().hasEntries() &&
                this.getDatabase().hasNoStrings() &&
                this.getDatabase().getPreamble().isEmpty() &&
                this.getMetaData().isEmpty();
    }

    public boolean getChangedOnMigration() {
        return changedOnMigration;
    }

    public void setChangedOnMigration(boolean wasChangedOnMigration) {
        this.changedOnMigration = wasChangedOnMigration;
    }

    /// @return the state of the file just before it was parsed; empty if the result was not read from a file or the state is unknown
    public Optional<FileSnapshot> getLoadedFileState() {
        return Optional.ofNullable(loadedFileState);
    }

    public void setLoadedFileState(@Nullable FileSnapshot loadedFileState) {
        this.loadedFileState = loadedFileState;
    }

    public Map<BibEntry, Map<Field, Range>> getFieldRanges() {
        return fieldRanges;
    }

    public Map<BibEntry, Range> getArticleRanges() {
        return articleRanges;
    }

    public record Range(
            int startLine,
            int startColumn,
            int endLine,
            int endColumn) {
        public static final Range NULL_RANGE = new Range(0, 0, 0, 0);

        public Range(int startLine, int startColumn) {
            this(startLine, startColumn, startLine, startColumn);
        }
    }

    /// Returns a `Range` indicating that a complete entry is hit. We use the line of the key. No key is found, the complete entry range is used.
    public Range getFieldRange(BibEntry entry, Field field) {
        Map<Field, Range> rangeMap = fieldRanges.getOrDefault(entry, Map.of());

        Range range = rangeMap.get(field);
        if (range != null) {
            return range;
        }

        return field.getAlias()
                    .map(rangeMap::get)
                    .orElseGet(() -> getCompleteEntryIndicator(entry));
    }

    /// Returns a `Range` indicating that a complete entry is hit. We use the line of the key. No key is found, the complete entry range is used.
    public Range getCompleteEntryIndicator(BibEntry entry) {
        Map<Field, Range> rangeMap = fieldRanges.getOrDefault(entry, Map.of());
        Range range = rangeMap.get(InternalField.KEY_FIELD);
        if (range != null) {
            // this ensures that the line is highlighted from the beginning of the entry so it highlights "@Article{key," (but only if on the same line) and not just the citation key
            return new Range(range.startLine(), 0, range.endLine(), range.endColumn());
        }

        return articleRanges.getOrDefault(entry, Range.NULL_RANGE);
    }
}
