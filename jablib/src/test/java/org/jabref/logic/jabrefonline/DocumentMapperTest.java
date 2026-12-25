package org.jabref.logic.jabrefonline;

import java.util.stream.Stream;

import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.field.UnknownField;
import org.jabref.model.entry.types.StandardEntryType;
import org.jabref.model.entry.types.UnknownEntryType;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DocumentMapperTest {

    static Stream<BibEntry> entryComesBackAsItWasSent() {
        return Stream.of(
                // Authors and pages not as the typed properties write them, a field the typed properties name differently
                new BibEntry(StandardEntryType.Article)
                        .withCitationKey("Knuth1984")
                        .withField(StandardField.AUTHOR, "Donald E. Knuth and {Beehive Press}")
                        .withField(StandardField.TITLE, "Literate {P}rogramming")
                        .withField(StandardField.JOURNALTITLE, "The Computer Journal")
                        .withField(StandardField.VOLUME, "27")
                        .withField(StandardField.NUMBER, "2")
                        .withField(StandardField.PAGES, "97-111")
                        .withField(StandardField.YEAR, "1984")
                        .withField(StandardField.KEYWORDS, "honey,chocolate"),
                new BibEntry(StandardEntryType.Article)
                        .withField(StandardField.AUTHOR, "van Beethoven, Jr., Ludwig and others")
                        .withField(StandardField.JOURNAL, "Bee World")
                        .withField(StandardField.PAGES, "1--2")
                        .withField(StandardField.EID, "e42")
                        .withField(StandardField.DATE, "2019-05-01")
                        .withField(StandardField.DOI, "10.1000/honey")
                        .withField(StandardField.KEYWORDS, "honey, chocolate"),
                // Nothing a journal article can hold besides the volume
                new BibEntry(StandardEntryType.Article)
                        .withField(StandardField.VOLUME, "3")
                        .withField(StandardField.DATE, "2019/2020")
                        .withField(StandardField.YEAR, "2019"),
                new BibEntry(StandardEntryType.Book)
                        .withCitationKey("moon")
                        .withField(StandardField.EDITOR, "Armstrong, Neil")
                        .withField(StandardField.PUBLISHER, "Sea of Tranquility Press")
                        .withField(StandardField.PAGES, "1--2")
                        .withUserComments("% A comment in front of the entry\n"),
                new BibEntry(StandardEntryType.MastersThesis)
                        .withField(StandardField.TITLE, "Tempering chocolate")
                        .withField(StandardField.SCHOOL, "University of Cocoa"),
                new BibEntry(StandardEntryType.Conference)
                        .withField(StandardField.BOOKTITLE, "Proceedings of the Hive")
                        .withField(StandardField.PAGES, "12"),
                new BibEntry(new UnknownEntryType("recipe"))
                        .withField(new UnknownField("ingredient"), "cocoa"),
                new BibEntry());
    }

    @ParameterizedTest
    @MethodSource
    void entryComesBackAsItWasSent(BibEntry entry) {
        JsonObject stored = FakeJabRefOnline.toDocument(DocumentMapper.toInput(entry));
        assertEquals(entry, DocumentMapper.toEntry(stored));
    }

    @Test
    void fieldsHoldWhatTheTypedPropertiesDoNotReproduce() {
        BibEntry entry = new BibEntry(StandardEntryType.Article)
                .withCitationKey("Knuth1984")
                .withField(StandardField.AUTHOR, "Knuth, Donald E.")
                .withField(StandardField.TITLE, "Literate Programming")
                .withField(StandardField.JOURNAL, "The Computer Journal")
                .withField(StandardField.VOLUME, "27")
                .withField(StandardField.PAGES, "97--111")
                .withField(StandardField.YEAR, "1984");

        JsonObject expected = JsonParser.parseString("""
                {
                  "journalArticle": {
                    "citationKeys": ["Knuth1984"],
                    "title": "Literate Programming",
                    "subtitle": null,
                    "titleAddon": null,
                    "abstract": null,
                    "note": null,
                    "doi": null,
                    "publicationState": null,
                    "authors": [{"person": {"family": "Knuth", "given": "Donald E.", "suffix": null, "nonDroppingParticle": null}}],
                    "keywords": [],
                    "pageStart": "97",
                    "pageEnd": "111",
                    "electronicId": null,
                    "published": "1984",
                    "in": {"journal": {"name": "The Computer Journal"}, "volume": "27", "number": null}
                  },
                  "fields": [{"field": "date", "value": ""}, {"field": "year", "value": "1984"}]
                }
                """).getAsJsonObject();
        assertEquals(expected, DocumentMapper.toInput(entry));
    }

    @Test
    void documentOfAnotherClientBecomesEntry() {
        JsonObject document = JsonParser.parseString("""
                {
                  "__typename": "JournalArticle",
                  "id": "ckondtcaf000101mh7x9g4y1f",
                  "revision": {"generation": 1},
                  "citationKeys": ["Cocoa2020"],
                  "title": "Cocoa butter",
                  "subtitle": null,
                  "keywords": ["chocolate", "fat"],
                  "authors": [
                    {"__typename": "Person", "family": "Cacao", "given": "Theo", "suffix": null, "nonDroppingParticle": "van", "droppingParticle": null},
                    {"__typename": "Organization", "name": "Chocolate Makers"}
                  ],
                  "fields": [],
                  "pageStart": "5",
                  "pageEnd": null,
                  "published": "2020-02-29",
                  "in": {"journal": {"name": "Journal of Sweets"}, "volume": "7", "number": "1"}
                }
                """).getAsJsonObject();

        BibEntry expected = new BibEntry(StandardEntryType.Article)
                .withCitationKey("Cocoa2020")
                .withField(StandardField.TITLE, "Cocoa butter")
                .withField(StandardField.KEYWORDS, "chocolate, fat")
                .withField(StandardField.AUTHOR, "van Cacao, Theo and {Chocolate Makers}")
                .withField(StandardField.PAGES, "5")
                .withField(StandardField.DATE, "2020-02-29")
                .withField(StandardField.JOURNAL, "Journal of Sweets")
                .withField(StandardField.VOLUME, "7")
                .withField(StandardField.NUMBER, "1");
        assertEquals(expected, DocumentMapper.toEntry(document));
    }
}
