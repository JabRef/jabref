package org.jabref.logic.l10n;

import java.net.URL;
import java.net.URLClassLoader;
import java.util.Locale;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

import static org.junit.jupiter.api.Assertions.assertEquals;

@ResourceLock("Localization.lang")
class LocalizationTest {

    private Locale locale;

    @BeforeEach
    void storeDefaultLocale() {
        locale = Locale.getDefault();
    }

    @AfterEach
    void restoreDefaultLocale() {
        Localization.setLanguage(Language.ENGLISH);
        Locale.setDefault(locale);
    }

    @Test
    void setKnownLanguage() {
        Locale.setDefault(Locale.CHINA);
        Localization.setLanguage(Language.ENGLISH);
        assertEquals("en", Locale.getDefault().toString());
    }

    @Test
    void knownTranslationWithGroups() {
        Localization.setLanguage(Language.ENGLISH);
        assertEquals("Groups", Localization.lang("Groups"));
    }

    @Test
    void knownEnglishTranslationOfUndo() {
        Localization.setLanguage(Language.ENGLISH);
        assertEquals("Undo", Localization.lang("Undo"));
    }

    @Test
    void knownGermanTranslation() {
        Localization.setLanguage(Language.GERMAN);
        assertEquals("Zeige Einstellungen", Localization.lang("Show preferences"));
    }

    @Test
    void newLineIsAvailableAndKeptUnescaped() {
        Localization.setLanguage(Language.ENGLISH);
        assertEquals("Hint: To search specific fields only, enter for example:\n<tt>author=smith and title=electrical</tt>", Localization.lang("Hint: To search specific fields only, enter for example:\n<tt>author=smith and title=electrical</tt>"));
    }

    @Test
    void knownTranslationWithCountryModifier() {
        Localization.setLanguage(Language.BRAZILIAN_PORTUGUESE);
        assertEquals("Grupos", Localization.lang("Groups"));
    }

    @Test
    void unknownTranslation() {
        Localization.setLanguage(Language.ENGLISH);
        assertEquals("WHATEVER", Localization.lang("WHATEVER"));
    }

    @Test
    void firstLookupUsesEnglishWithoutChangingJvmLocale() throws Exception {
        Locale.setDefault(Locale.GERMAN);
        String localizationClassName = Localization.class.getName();
        URL classes = Localization.class.getProtectionDomain().getCodeSource().getLocation();
        // Load a fresh copy of the localization state without depending on test order.
        try (URLClassLoader loader = new URLClassLoader(new URL[] {classes}, Localization.class.getClassLoader()) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (!name.equals(localizationClassName) && !name.startsWith(localizationClassName + "$")) {
                    return super.loadClass(name, resolve);
                }
                Class<?> type = findLoadedClass(name);
                if (type == null) {
                    type = findClass(name);
                }
                if (resolve) {
                    resolveClass(type);
                }
                return type;
            }
        }) {
            Class<?> localization = loader.loadClass(localizationClassName);
            assertEquals("Groups", localization.getMethod("lang", String.class, Object[].class)
                                               .invoke(null, "Groups", new Object[0]));
            assertEquals(Locale.GERMAN, Locale.getDefault());
        }
    }

    @Test
    void placeholderIsKeptWhenNoParameter() {
        // This behavior is required when %0 should be transformed to a hyperlink in the UI.
        assertEquals("Groups %0", Localization.lang("Groups %0"));
    }
}
