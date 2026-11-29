package org.jabref.logic.preferences;

import java.net.URI;
import java.util.Optional;

import org.jabref.model.entry.identifier.DOI;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

@NullMarked
class DOIPreferencesTest {

    private static final DOI DOI_10_1145 = new DOI("10.1145/354401.354407");

    @Test
    void externalUriUsesDoiOrgByDefault() {
        assertEquals(Optional.of(URI.create("https://doi.org/10.1145/354401.354407")),
                DOIPreferences.getDefault().getExternalURI(DOI_10_1145));
    }

    @Test
    void externalUriUsesCustomBaseWhenEnabled() {
        DOIPreferences preferences = new DOIPreferences(true, "https://resolver.example.org");

        assertEquals(Optional.of(URI.create("https://resolver.example.org/10.1145/354401.354407")),
                preferences.getExternalURI(DOI_10_1145));
    }

    @Test
    void externalUriKeepsPortAndPathOfCustomBase() {
        DOIPreferences preferences = new DOIPreferences(true, "https://resolver.example.org:8443/resolve/");

        assertEquals(Optional.of(URI.create("https://resolver.example.org:8443/resolve/10.1145/354401.354407")),
                preferences.getExternalURI(DOI_10_1145));
    }

    @Test
    void externalUriIgnoresCustomBaseWhenDisabled() {
        DOIPreferences preferences = new DOIPreferences(false, "https://resolver.example.org");

        assertEquals(Optional.of(URI.create("https://doi.org/10.1145/354401.354407")),
                preferences.getExternalURI(DOI_10_1145));
    }
}
