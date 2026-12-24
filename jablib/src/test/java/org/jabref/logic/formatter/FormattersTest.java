package org.jabref.logic.formatter;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import io.github.classgraph.ClassGraph;
import io.github.classgraph.ScanResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FormattersTest {

    /// A formatter missing from [Formatters#getAll()] cannot be picked in the cleanup and save action dialogs,
    /// and a save action stored under its key in a `.bib` file does not resolve back to it.
    @Test
    void allFormattersAreRegistered() {
        try (ScanResult scanResult = new ClassGraph()
                .enableClasspath()
                .enableNonSystemModules()
                .enableClassInfo()
                .acceptPackages("org.jabref.logic")
                .scan()) {
            Set<String> expected = new HashSet<>(scanResult.getAllSubclasses(Formatter.class.getName())
                                                           .filter(classInfo -> !classInfo.isAbstract() && !classInfo.isAnonymousClass())
                                                           .getNames());
            expected.removeAll(Set.of(
                    // Need configuration
                    "org.jabref.logic.formatter.bibtexfields.RegexFormatter",
                    "org.jabref.logic.formatter.casechanger.CamelNFormatter",
                    "org.jabref.logic.formatter.casechanger.ProtectTermsFormatter",
                    "org.jabref.logic.formatter.minifier.TruncateFormatter",
                    "org.jabref.logic.layout.LayoutFormatterBasedFormatter",
                    // Used internally only, not offered to the user
                    "org.jabref.logic.formatter.IdentityFormatter",
                    "org.jabref.logic.formatter.bibtexfields.RemoveDigitsFormatter",
                    "org.jabref.logic.formatter.bibtexfields.RemoveHyphenatedNewlinesFormatter",
                    "org.jabref.logic.formatter.bibtexfields.RemoveNewlinesFormatter",
                    "org.jabref.logic.formatter.bibtexfields.RemoveRedundantSpacesFormatter",
                    "org.jabref.logic.formatter.bibtexfields.ReplaceTabsBySpaceFormatter",
                    "org.jabref.logic.formatter.bibtexfields.TrimWhitespaceFormatter"));

            assertEquals(expected, Formatters.getAll().stream().map(formatter -> formatter.getClass().getName()).collect(Collectors.toSet()));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"camelCase", "notcamel", "camel-1", "camelcamel", "camel99999999999", "truncate99999999999"})
    void getFormatterForModifierReturnsEmptyForMalformedModifier(String modifier) {
        assertEquals(Optional.empty(), Formatters.getFormatterForModifier(modifier));
    }
}
