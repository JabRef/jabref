package org.jabref.logic.bibtex;

import java.io.IOException;
import java.io.StringWriter;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import org.jabref.logic.exporter.BibWriter;
import org.jabref.logic.os.OS;
import org.jabref.logic.util.strings.StringUtil;
import org.jabref.model.database.BibDatabaseMode;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.BibEntryType;
import org.jabref.model.entry.BibEntryTypesManager;
import org.jabref.model.entry.field.BibField;
import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.field.InternalField;
import org.jabref.model.entry.field.OrFields;
import org.jabref.model.util.Range;

import org.jooq.lambda.Unchecked;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/// Parsing is done at [org.jabref.logic.importer.fileformat.BibtexParser]
public class BibEntryWriter {

    private static final Logger LOGGER = LoggerFactory.getLogger(BibEntryWriter.class);

    private final Map<Field, Range> fieldPositions = new HashMap<>();
    private final BibEntryTypesManager entryTypesManager;
    private final FieldWriter fieldWriter;
    private final EntryBracket bracket;

    public BibEntryWriter(FieldWriter fieldWriter, BibEntryTypesManager entryTypesManager) {
        this(fieldWriter, entryTypesManager, EntryBracket.BRACES);
    }

    /// @param bracket what encloses an entry written anew; one written back as it was read keeps its own
    public BibEntryWriter(FieldWriter fieldWriter, BibEntryTypesManager entryTypesManager, EntryBracket bracket) {
        this.fieldWriter = fieldWriter;
        this.entryTypesManager = entryTypesManager;
        this.bracket = bracket;
    }

    public String write(List<BibEntry> entries, BibDatabaseMode databaseMode) throws IOException {
        StringWriter writer = new StringWriter();
        BibWriter bibWriter = new BibWriter(writer, OS.NEWLINE);
        for (BibEntry entry : entries) {
            write(entry, bibWriter, databaseMode);
        }
        return writer.toString();
    }

    public void write(BibEntry entry, BibWriter out, BibDatabaseMode bibDatabaseMode) throws IOException {
        write(entry, out, bibDatabaseMode, false);
    }

    /// Writes the given BibEntry using the given writer
    ///
    /// @param entry           The entry to write
    /// @param out             The writer to use
    /// @param bibDatabaseMode The database mode (bibtex or biblatex)
    /// @param reformat        Should the entry be in any case, even if no change occurred?
    public void write(BibEntry entry, BibWriter out, BibDatabaseMode bibDatabaseMode, boolean reformat) throws IOException {
        // An entry that was not read from BibTeX has no source to write back, even if it is marked as unchanged
        boolean hasSource = !entry.getParsedSerialization().isBlank();
        // if the entry has not been modified, write it as it was
        if (!reformat && !entry.hasChanged() && hasSource) {
            out.write(entry.getParsedSerialization());
            out.finishBlock();
            return;
        }

        writeUserComments(entry, out);
        writeRequiredFieldsFirstRemainingFieldsSecond(entry, out, bibDatabaseMode);
        out.finishBlock();
    }

    private void writeUserComments(BibEntry entry, BibWriter out) throws IOException {
        String userComments = entry.getUserComments();

        if (!userComments.isEmpty()) {
            out.write(userComments);
            // ensure that a line break appears after the comment
            out.finishLine();
        }
    }

    /// Writes fields in the order of requiredFields, optionalFields and other fields, but does not sort the fields.
    private void writeRequiredFieldsFirstRemainingFieldsSecond(BibEntry entry, BibWriter out,
                                                               BibDatabaseMode bibDatabaseMode) throws IOException {
        writeEntryType(entry, out, bibDatabaseMode);
        writeKeyField(entry, out);

        Set<Field> written = new HashSet<>();
        written.add(InternalField.KEY_FIELD);
        final int indent = getLengthOfLongestFieldName(entry);

        Optional<BibEntryType> type = entryTypesManager.enrich(entry.getType(), bibDatabaseMode);
        if (type.isPresent()) {
            // Write required fields first
            List<Field> requiredFields = type.get()
                                             .getRequiredFields()
                                             .stream()
                                             .map(OrFields::getFields)
                                             .flatMap(Collection::stream)
                                             .sorted(Comparator.comparing(Field::getName))
                                             .toList();
            for (Field field : requiredFields) {
                writeField(entry, out, field, indent);
            }
            written.addAll(requiredFields);

            // Then optional fields
            List<Field> optionalFields = type.get()
                                             .getOptionalFields()
                                             .stream()
                                             .map(BibField::field)
                                             .sorted(Comparator.comparing(Field::getName))
                                             .toList();
            for (Field field : optionalFields) {
                writeField(entry, out, field, indent);
            }
            written.addAll(optionalFields);
        }

        // Then write remaining fields in alphabetic order.
        SortedSet<Field> remainingFields = entry.getFields()
                                                .stream()
                                                .filter(key -> !written.contains(key))
                                                .collect(Collectors.toCollection(() -> new TreeSet<>(Comparator.comparing(Field::getName))));
        for (Field field : remainingFields) {
            writeField(entry, out, field, indent);
        }

        // Finally, end the entry.
        out.writeLine(bracket.getClosing());
    }

    private void writeEntryType(BibEntry entry, BibWriter out, BibDatabaseMode bibDatabaseMode) throws IOException {
        int start = out.getCurrentPosition();
        out.write('@' + entry.getType().getDisplayName());
        int end = out.getCurrentPosition();
        fieldPositions.put(InternalField.TYPE_HEADER, new Range(start, end));
        out.write(bracket.getOpening());
    }

    private void writeKeyField(BibEntry entry, BibWriter out) throws IOException {
        int start = out.getCurrentPosition();
        String keyField = StringUtil.shaveString(entry.getCitationKey().orElse(""));
        out.write(keyField);
        int end = out.getCurrentPosition();
        fieldPositions.put(InternalField.KEY_FIELD, new Range(start, end));
        out.writeLine(",");
    }

    /// Write a single field, if it has any content.
    ///
    /// @param entry the entry to write
    /// @param out   the target of the write
    /// @param field the field
    /// @throws IOException In case of an IO error
    // [impl->req~save.names.preserve-extended-parts~1]
    private void writeField(BibEntry entry, BibWriter out, Field field, int indent) throws IOException {
        try {
            entry.getField(field)
                 .filter(value -> !value.isBlank())
                 .ifPresent(Unchecked.consumer(value -> {
                     out.write("  ");
                     out.write(getFormattedFieldName(field, indent));
                     int start = out.getCurrentPosition();
                     out.write(fieldWriter.write(field, value));
                     int end = out.getCurrentPosition();
                     fieldPositions.put(field, new Range(start, end));
                     out.writeLine(",");
                 }));
        } catch (RuntimeException e) {
            // Unchecked.consumer wraps a thrown IOException into a RuntimeException; unwrap and rethrow it
            if (e.getCause() instanceof IOException ioException) {
                throw ioException;
            }
            throw e;
        }
    }

    static int getLengthOfLongestFieldName(BibEntry entry) {
        Predicate<Field> isNotCitationKey = field -> InternalField.KEY_FIELD != field;
        return entry.getFields()
                    .stream()
                    .filter(isNotCitationKey)
                    .mapToInt(field -> field.getName().length())
                    .max()
                    .orElse(0);
    }

    /// Get serializable version of field name with trailing spaces and the equal sign.
    ///
    /// @param field The name of the field.
    /// @return The display version of the field name.
    // [impl->adr~hardcode-fieldnames~1]
    static String getFormattedFieldName(Field field, int indent) {
        String fieldName = field.getName();
        return fieldName + " ".repeat(Math.max(0, indent - fieldName.length())) + " = ";
    }

    public Map<Field, Range> getFieldPositions() {
        return fieldPositions;
    }
}
