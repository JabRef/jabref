package org.jabref.logic.jabrefonline;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.jabref.model.entry.Author;
import org.jabref.model.entry.AuthorList;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.field.FieldFactory;
import org.jabref.model.entry.field.InternalField;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.types.EntryType;
import org.jabref.model.entry.types.EntryTypeFactory;
import org.jabref.model.entry.types.StandardEntryType;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/// Converts entries to documents of JabRef Online and back.
///
/// A document has typed properties (title, authors, journal, ...), which the other clients of JabRef Online work
/// with, and `fields`. The typed properties neither cover every field nor every entry type, and they do not keep
/// a value as it is written (`Donald E. Knuth` becomes the person `Knuth, Donald E.`). Therefore, the `fields` hold
/// whatever the typed properties do not reproduce exactly - with an empty value if the typed properties produce a
/// field the entry does not have. That way, an entry comes back as it was sent, and a change another client made to
/// a typed property is seen here as long as that property was exact.
@NullMarked
class DocumentMapper {

    /// In `fields`: the entry type, if the type of the document does not tell it
    static final String TYPE = InternalField.TYPE_HEADER.getName();
    /// In `fields`: the comments in front of the entry
    static final String COMMENTS = "_jabref_comments";

    private static final String JOURNAL_ARTICLE = "JournalArticle";
    private static final String PROCEEDINGS_ARTICLE = "ProceedingsArticle";
    private static final String THESIS = "Thesis";
    private static final String OTHER = "Other";

    private static final Map<EntryType, String> DOCUMENT_TYPES = Map.of(
            StandardEntryType.Article, JOURNAL_ARTICLE,
            StandardEntryType.InProceedings, PROCEEDINGS_ARTICLE,
            StandardEntryType.Conference, PROCEEDINGS_ARTICLE,
            StandardEntryType.PhdThesis, THESIS,
            StandardEntryType.MastersThesis, THESIS,
            StandardEntryType.Thesis, THESIS);

    private static final Map<String, EntryType> ENTRY_TYPES = Map.of(
            JOURNAL_ARTICLE, StandardEntryType.Article,
            PROCEEDINGS_ARTICLE, StandardEntryType.InProceedings,
            THESIS, StandardEntryType.PhdThesis);

    /// The properties of every document that hold the value of one field as it is
    private static final Map<String, Field> PLAIN_PROPERTIES = Map.of(
            "title", StandardField.TITLE,
            "subtitle", StandardField.SUBTITLE,
            "titleAddon", StandardField.TITLEADDON,
            "abstract", StandardField.ABSTRACT,
            "note", StandardField.NOTE,
            "doi", StandardField.DOI,
            "publicationState", StandardField.PUBSTATE);

    /// What JabRef Online understands as publication date - no ranges, no seasons
    private static final Pattern PUBLISHED = Pattern.compile("\\d{4}(-\\d{2}(-\\d{2})?)?");

    /// `97--111`, also written with one hyphen
    private static final Pattern PAGE_RANGE = Pattern.compile("--?");

    private DocumentMapper() {
    }

    /// @return the input of the mutations `addUserDocument` and `updateUserDocument` - without the id of the document
    static JsonObject toInput(BibEntry entry) {
        String documentType = DOCUMENT_TYPES.getOrDefault(entry.getType(), OTHER);
        JsonObject properties = toProperties(entry, documentType);

        Map<String, String> exact = toFields(entry);
        Map<String, String> reproduced = toFields(toEntry(documentType, properties));
        Set<String> names = new TreeSet<>(exact.keySet());
        names.addAll(reproduced.keySet());
        JsonArray fields = new JsonArray();
        for (String name : names) {
            String value = exact.getOrDefault(name, "");
            if (!value.equals(reproduced.get(name))) {
                JsonObject field = new JsonObject();
                field.addProperty("field", name);
                field.addProperty("value", value);
                fields.add(field);
            }
        }

        JsonObject input = new JsonObject();
        input.add(Character.toLowerCase(documentType.charAt(0)) + documentType.substring(1), properties);
        input.add("fields", fields);
        return input;
    }

    /// @param document a document as JabRef Online returns it, with its `__typename`
    static BibEntry toEntry(JsonObject document) {
        BibEntry entry = toEntry(document.get("__typename").getAsString(), document);
        for (JsonElement element : array(document, "fields")) {
            JsonObject field = element.getAsJsonObject();
            String name = field.get("field").getAsString();
            String value = field.get("value").getAsString();
            if (TYPE.equals(name)) {
                entry.setType(EntryTypeFactory.parse(value));
            } else if (COMMENTS.equals(name)) {
                entry.setCommentsBeforeEntry(value);
            } else {
                // An empty value removes the field
                entry.setField(FieldFactory.parseField(name), value);
            }
        }
        return entry;
    }

    private static Map<String, String> toFields(BibEntry entry) {
        Map<String, String> fields = new TreeMap<>();
        entry.getFieldMap().forEach((field, value) -> fields.put(field.getName(), value));
        // ponytail: replaces a field that is itself named "entrytype"; another name for the type, if such entries show up
        fields.put(TYPE, entry.getType().getName());
        if (!entry.getUserComments().isEmpty()) {
            fields.put(COMMENTS, entry.getUserComments());
        }
        return fields;
    }

    /// The typed properties. All of them are set, `null` if the entry has nothing for them: JabRef Online keeps
    /// the stored value of a property that is left out.
    private static JsonObject toProperties(BibEntry entry, String documentType) {
        JsonObject properties = new JsonObject();
        properties.add("citationKeys", toArray(entry.getCitationKey().stream()));
        PLAIN_PROPERTIES.forEach((property, field) -> properties.addProperty(property, entry.getField(field).orElse(null)));

        JsonArray authors = new JsonArray();
        for (Author author : AuthorList.parse(entry.getField(StandardField.AUTHOR).orElse(""))) {
            JsonObject person = new JsonObject();
            person.addProperty("family", author.getFamilyName().orElse(null));
            person.addProperty("given", author.getGivenName().orElse(null));
            person.addProperty("suffix", author.getNameSuffix().orElse(null));
            person.addProperty("nonDroppingParticle", author.getNamePrefix().orElse(null));
            JsonObject entity = new JsonObject();
            entity.add("person", person);
            authors.add(entity);
        }
        properties.add("authors", authors);

        properties.add("keywords", toArray(Arrays.stream(entry.getField(StandardField.KEYWORDS).orElse("").split(","))
                                                 .map(String::strip)
                                                 .filter(keyword -> !keyword.isEmpty())));

        if (JOURNAL_ARTICLE.equals(documentType) || PROCEEDINGS_ARTICLE.equals(documentType)) {
            String[] pages = PAGE_RANGE.split(entry.getField(StandardField.PAGES).orElse(""), 2);
            properties.addProperty("pageStart", pages[0].isEmpty() ? null : pages[0]);
            properties.addProperty("pageEnd", (pages.length > 1) ? pages[1] : null);
            properties.addProperty("electronicId", entry.getField(StandardField.EID).orElse(null));
        }
        if (JOURNAL_ARTICLE.equals(documentType)) {
            properties.addProperty("published", entry.getField(StandardField.DATE).or(() -> entry.getField(StandardField.YEAR))
                                                     .filter(date -> PUBLISHED.matcher(date).matches())
                                                     .orElse(null));
            properties.add("in", entry.getField(StandardField.JOURNAL).or(() -> entry.getField(StandardField.JOURNALTITLE)).<JsonElement>map(name -> {
                JsonObject journal = new JsonObject();
                journal.addProperty("name", name);
                JsonObject issue = new JsonObject();
                issue.add("journal", journal);
                issue.addProperty("volume", entry.getField(StandardField.VOLUME).orElse(null));
                issue.addProperty("number", entry.getField(StandardField.NUMBER).orElse(null));
                return issue;
            }).orElse(JsonNull.INSTANCE));
        }
        return properties;
    }

    /// The entry the typed properties stand for
    ///
    /// @param properties as sent to JabRef Online or as returned by it - the two differ in how they tell a person from an organization
    private static BibEntry toEntry(String documentType, JsonObject properties) {
        BibEntry entry = new BibEntry(ENTRY_TYPES.getOrDefault(documentType, StandardEntryType.Misc));
        if (!array(properties, "citationKeys").isEmpty()) {
            entry.setCitationKey(array(properties, "citationKeys").get(0).getAsString());
        }
        PLAIN_PROPERTIES.forEach((property, field) -> entry.setField(field, string(properties, property)));

        List<Author> authors = new ArrayList<>();
        for (JsonElement element : array(properties, "authors")) {
            JsonObject author = element.getAsJsonObject();
            if (author.has("person")) {
                author = author.getAsJsonObject("person");
            }
            if (author.has("name")) {
                // An organization
                authors.add(new Author(null, null, null, "{" + string(author, "name") + "}", null));
            } else {
                String particle = string(author, "nonDroppingParticle");
                authors.add(new Author(string(author, "given"), null, (particle == null) ? string(author, "droppingParticle") : particle, string(author, "family"), string(author, "suffix")));
            }
        }
        entry.setField(StandardField.AUTHOR, AuthorList.of(authors).getAsLastFirstNamesWithAnd(false));

        entry.setField(StandardField.KEYWORDS, array(properties, "keywords").asList().stream().map(JsonElement::getAsString).collect(Collectors.joining(", ")));
        entry.setField(StandardField.PAGES, Stream.of(string(properties, "pageStart"), string(properties, "pageEnd")).filter(Objects::nonNull).collect(Collectors.joining("--")));
        entry.setField(StandardField.EID, string(properties, "electronicId"));
        entry.setField(StandardField.DATE, string(properties, "published"));
        if (properties.get("in") instanceof JsonObject issue) {
            if (issue.get("journal") instanceof JsonObject journal) {
                entry.setField(StandardField.JOURNAL, string(journal, "name"));
            }
            entry.setField(StandardField.VOLUME, string(issue, "volume"));
            entry.setField(StandardField.NUMBER, string(issue, "number"));
        }
        return entry;
    }

    private static JsonArray toArray(Stream<String> values) {
        JsonArray array = new JsonArray();
        values.forEach(array::add);
        return array;
    }

    private static JsonArray array(JsonObject object, String name) {
        return (object.get(name) instanceof JsonArray array) ? array : new JsonArray();
    }

    private static @Nullable String string(JsonObject object, String name) {
        JsonElement value = object.get(name);
        return ((value == null) || value.isJsonNull()) ? null : value.getAsString();
    }
}
