package org.jabref.model.database;

import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/// An enum which contains the possible [BibDatabase] Modes.
/// Possible are BibTeX and biblatex.
public enum BibDatabaseMode {
    BIBTEX,
    BIBLATEX;

    private static final Logger LOGGER = LoggerFactory.getLogger(BibDatabaseMode.class);

    /// @return the name of the current mode as String
    public String getFormattedName() {
        if (this == BIBTEX) {
            return "BibTeX";
        } else {
            return "biblatex";
        }
    }

    /// Returns the opposite mode of the current mode as [BibDatabaseMode].
    ///
    /// @return biblatex if the current mode is BIBTEX, BibTeX else
    public BibDatabaseMode getOppositeMode() {
        if (this == BIBTEX) {
            return BIBLATEX;
        } else {
            return BIBTEX;
        }
    }

    /// Returns the [BibDatabaseMode] that equals the given string. The use of capital and small letters
    /// in the string doesn't matter. If neither "bibtex" nor "biblatex" is the given string, a warning is
    /// logged and [BibDatabaseMode#BIBTEX] is returned.
    ///
    /// @return BIBTEX, if the string is bibtex or invalid; BIBLATEX, if the string is biblatex
    public static BibDatabaseMode parse(String data) {
        try {
            return BibDatabaseMode.valueOf(data.toUpperCase(Locale.ENGLISH));
        } catch (IllegalArgumentException e) {
            LOGGER.warn("Ignoring unknown database type: {}, falling back to BibTeX", data, e);
            return BIBTEX;
        }
    }

    /// @return The current mode as String in lowercase
    public String getAsString() {
        return getFormattedName().toLowerCase(Locale.ENGLISH);
    }
}
