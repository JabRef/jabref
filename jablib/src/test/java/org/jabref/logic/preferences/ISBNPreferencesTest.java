package org.jabref.logic.preferences;

import java.net.URI;
import java.util.Optional;

import org.jabref.model.entry.identifier.ISBN;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

@NullMarked
class ISBNPreferencesTest {

    private static final ISBN ISBN_978 = new ISBN("978-0-306-40615-7");

    @Test
    void externalUriUsesOpenLibraryByDefault() {
        assertEquals(Optional.of(URI.create("https://openlibrary.org/isbn/9780306406157")),
                ISBNPreferences.getDefault().getExternalURI(ISBN_978));
    }

    @Test
    void externalUriUsesCustomBaseWhenEnabled() {
        ISBNPreferences preferences = new ISBNPreferences(true, "https://www.worldcat.org/isbn/");

        assertEquals(Optional.of(URI.create("https://www.worldcat.org/isbn/9780306406157")),
                preferences.getExternalURI(ISBN_978));
    }

    @Test
    void externalUriIgnoresCustomBaseWhenDisabled() {
        ISBNPreferences preferences = new ISBNPreferences(false, "https://www.worldcat.org/isbn/");

        assertEquals(Optional.of(URI.create("https://openlibrary.org/isbn/9780306406157")),
                preferences.getExternalURI(ISBN_978));
    }
}
