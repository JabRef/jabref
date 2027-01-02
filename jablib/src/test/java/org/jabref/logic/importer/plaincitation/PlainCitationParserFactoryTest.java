package org.jabref.logic.importer.plaincitation;

import org.jabref.logic.citationkeypattern.CitationKeyPatternPreferences;
import org.jabref.logic.importer.ImportFormatPreferences;
import org.jabref.logic.importer.util.GrobidPreferences;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Answers;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.mockito.Mockito.mock;

// [utest->req~import.plain-citation.doi-lookup~1]
class PlainCitationParserFactoryTest {

    private static PlainCitationParser create(PlainCitationParserChoice choice) {
        return PlainCitationParserFactory.getPlainCitationParser(
                choice,
                mock(CitationKeyPatternPreferences.class),
                mock(GrobidPreferences.class),
                mock(ImportFormatPreferences.class, Answers.RETURNS_DEEP_STUBS));
    }

    @Test
    void doiLookupChoiceCreatesDoiLookupParser() {
        assertInstanceOf(DoiLookupPlainCitationParser.class, create(PlainCitationParserChoice.DOI_LOOKUP));
    }

    @ParameterizedTest
    @EnumSource(value = PlainCitationParserChoice.class, names = {"RULE_BASED_GENERAL", "RULE_BASED_IEEE"})
    void ruleBasedChoicesDoNotLookUpDois(PlainCitationParserChoice choice) {
        assertFalse(create(choice) instanceof DoiLookupPlainCitationParser);
    }
}
