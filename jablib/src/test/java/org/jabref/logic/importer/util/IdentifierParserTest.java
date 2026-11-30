package org.jabref.logic.importer.util;

import java.net.URI;
import java.util.Optional;

import org.jabref.logic.preferences.DOIPreferences;
import org.jabref.logic.preferences.ISBNPreferences;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.StandardField;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

@NullMarked
class IdentifierParserTest {

    private final DOIPreferences doiPreferences = new DOIPreferences(true, "https://resolver.example.org");
    private final ISBNPreferences isbnPreferences = new ISBNPreferences(true, "https://www.worldcat.org/isbn");

    @Test
    void parseLinkUsesDoiPreferences() {
        // [utest->req~ux.identifier-links.selected-service~1]
        BibEntry entry = new BibEntry().withField(StandardField.DOI, "10.1145/354401.354407");

        assertEquals(Optional.of(URI.create("https://resolver.example.org/10.1145/354401.354407")),
                new IdentifierParser(entry).parseLink(StandardField.DOI, doiPreferences, isbnPreferences));
    }

    @Test
    void parseLinkUsesIsbnPreferences() {
        // [utest->req~ux.identifier-links.selected-service~1]
        BibEntry entry = new BibEntry().withField(StandardField.ISBN, "978-0-306-40615-7");

        assertEquals(Optional.of(URI.create("https://www.worldcat.org/isbn/9780306406157")),
                new IdentifierParser(entry).parseLink(StandardField.ISBN, doiPreferences, isbnPreferences));
    }

    @Test
    void parseLinkOfArxivEprint() {
        BibEntry entry = new BibEntry().withField(StandardField.EPRINT, "1603.06570")
                                       .withField(StandardField.EPRINTTYPE, "arXiv");

        assertEquals(Optional.of(URI.create("https://arxiv.org/abs/1603.06570")),
                new IdentifierParser(entry).parseLink(StandardField.EPRINT, doiPreferences, isbnPreferences));
    }

    @Test
    void parseLinkOfInvalidIsbnIsEmpty() {
        BibEntry entry = new BibEntry().withField(StandardField.ISBN, "not an isbn");

        assertEquals(Optional.empty(),
                new IdentifierParser(entry).parseLink(StandardField.ISBN, doiPreferences, isbnPreferences));
    }
}
