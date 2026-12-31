package org.jabref.logic.msbib;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.Month;
import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.field.UnknownField;
import org.jabref.model.entry.types.EntryType;
import org.jabref.model.entry.types.EntryTypeFactory;

public class BibTeXConverter {

    private static final String MSBIB_PREFIX = "msbib-";
    private static final String BIBTEX_ENTRY = "BIBTEX_Entry";

    private static final Pattern STANDARD_NUMBER_KEY = Pattern.compile("(ISBN|ISSN|LCCN|MRN|DOI)\\s*:", Pattern.CASE_INSENSITIVE);
    private static final Map<String, Field> STANDARD_NUMBER_FIELDS = Map.of(
            "ISBN", StandardField.ISBN,
            "ISSN", StandardField.ISSN,
            "LCCN", new UnknownField("lccn"),
            "MRN", StandardField.MR_NUMBER,
            "DOI", StandardField.DOI);

    private BibTeXConverter() {
    }

    /// Converts an [MSBibEntry] to a [BibEntry] for import
    public static BibEntry convert(MSBibEntry entry) {
        BibEntry result;
        Map<Field, String> fieldValues = new HashMap<>();

        // The export memorizes the original entry type, because several types share one SourceType
        EntryType bibTexEntryType = Optional.ofNullable(entry.fields.get(BIBTEX_ENTRY))
                                            .map(String::trim)
                                            .filter(type -> !type.isEmpty())
                                            .map(EntryTypeFactory::parse)
                                            .orElseGet(() -> MSBibMapping.getBiblatexEntryType(entry.getType()));
        result = new BibEntry(bibTexEntryType);

        // add String fields
        entry.fields.forEach((msField, value) ->
                MSBibMapping.getBibTeXField(msField).ifPresent(field -> fieldValues.put(field, value)));

        // Value must be converted
        fieldValues.computeIfPresent(StandardField.LANGUAGE, (_, lcid) -> MSBibMapping.getLanguage(lcid));

        addAuthor(fieldValues, StandardField.AUTHOR, entry.authors);
        addAuthor(fieldValues, StandardField.BOOKAUTHOR, entry.bookAuthors);
        addAuthor(fieldValues, StandardField.EDITOR, entry.editors);
        addAuthor(fieldValues, StandardField.TRANSLATOR, entry.translators);
        addAuthor(fieldValues, new UnknownField(MSBIB_PREFIX + "producername"), entry.producerNames);
        addAuthor(fieldValues, new UnknownField(MSBIB_PREFIX + "composer"), entry.composers);
        addAuthor(fieldValues, new UnknownField(MSBIB_PREFIX + "conductor"), entry.conductors);
        addAuthor(fieldValues, new UnknownField(MSBIB_PREFIX + "performer"), entry.performers);
        addAuthor(fieldValues, new UnknownField(MSBIB_PREFIX + "writer"), entry.writers);
        addAuthor(fieldValues, new UnknownField(MSBIB_PREFIX + "director"), entry.directors);
        addAuthor(fieldValues, new UnknownField(MSBIB_PREFIX + "compiler"), entry.compilers);
        addAuthor(fieldValues, new UnknownField(MSBIB_PREFIX + "interviewer"), entry.interviewers);
        addAuthor(fieldValues, new UnknownField(MSBIB_PREFIX + "interviewee"), entry.interviewees);
        addAuthor(fieldValues, new UnknownField(MSBIB_PREFIX + "inventor"), entry.inventors);
        addAuthor(fieldValues, new UnknownField(MSBIB_PREFIX + "counsel"), entry.counsels);

        String pages = entry.pages.toString("--");
        if (!pages.isEmpty()) {
            fieldValues.put(StandardField.PAGES, pages);
        }

        parseStandardNumber(entry.standardNumber, fieldValues);

        if (!entry.address.isEmpty()) {
            fieldValues.put(StandardField.LOCATION, entry.address);
        }
        // The export writes booktitle also as ConferenceName, so only a different ConferenceName carries extra information
        if (!entry.conferenceName.isEmpty() && !entry.conferenceName.equals(entry.fields.get("BookTitle"))) {
            fieldValues.put(StandardField.ORGANIZATION, entry.conferenceName);
        }

        if (!entry.dateAccessed.isEmpty()) {
            fieldValues.put(new UnknownField(MSBIB_PREFIX + "accessed"), entry.dateAccessed);
        }

        if (!entry.journalName.isEmpty()) {
            fieldValues.put(StandardField.JOURNAL, entry.journalName);
        }
        Month.parse(entry.month).ifPresent(result::setMonth);
        if (!entry.number.isEmpty()) {
            fieldValues.put(StandardField.NUMBER, entry.number);
        }
        // The export writes a default thesis type for some entry types, which should not become a field
        if (!entry.thesisType.isEmpty()
                && !MSBibMapping.getDefaultThesisType(bibTexEntryType).map(entry.thesisType::equals).orElse(false)) {
            fieldValues.put(StandardField.TYPE, entry.thesisType);
        }

        // set all fields
        result.setField(fieldValues);

        return result;
    }

    private static void addAuthor(Map<Field, String> map, Field field, List<MsBibAuthor> authors) {
        if (authors.isEmpty()) {
            return;
        }
        String allAuthors = authors.stream().map(MsBibAuthor::getLastFirst).collect(Collectors.joining(" and "));

        map.put(field, allAuthors);
    }

    /// Reads `ISBN: 978-3-16-148410-0 ISSN: 1234-5678` as well as the older form `:ISBN:978-3-16-148410-0`
    private static void parseStandardNumber(String standardNum, Map<Field, String> map) {
        Matcher matcher = STANDARD_NUMBER_KEY.matcher(standardNum);
        List<MatchResult> keys = matcher.results().toList();
        for (int i = 0; i < keys.size(); i++) {
            MatchResult key = keys.get(i);
            int valueEnd = (i + 1 < keys.size()) ? keys.get(i + 1).start() : standardNum.length();
            String value = standardNum.substring(key.end(), valueEnd).replaceAll("^[\\s:]+|[\\s:;,]+$", "");
            Field field = STANDARD_NUMBER_FIELDS.get(key.group(1).toUpperCase(Locale.ROOT));
            if (!value.isEmpty()) {
                map.put(field, value);
            }
        }
    }
}
