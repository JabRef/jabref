package org.jabref.logic.msbib;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MsBibMappingTest {
    @Test
    void getLanguage() {
        String lang = MSBibMapping.getLanguage(1609);
        assertEquals("basque", lang);
    }

    @ParameterizedTest
    @CsvSource({
            "1031, german",
            "0, english",
            "de-DE, german",
            "en-US, english",
            "fr, french",
            "'', english",
            "not a language, english"
    })
    void getLanguageFromText(String lcid, String expected) {
        assertEquals(expected, MSBibMapping.getLanguage(lcid));
    }

    @Test
    void getLCID() {
        int lcid = MSBibMapping.getLCID("basque");
        assertEquals(1609, lcid);
    }

    @Test
    void getInvalidLanguage() {
        String lang = MSBibMapping.getLanguage(1234567);
        assertEquals("english", lang);
    }

    @Test
    void invalidLCID() {
        int lcid = MSBibMapping.getLCID("not a language");
        assertEquals(1033, lcid);
    }
}
