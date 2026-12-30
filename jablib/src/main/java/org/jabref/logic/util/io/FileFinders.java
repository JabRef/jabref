package org.jabref.logic.util.io;

import org.jabref.model.database.BibDatabase;

public class FileFinders {
    /// Creates a preconfigured file finder based on the given AutoLink preferences.
    public static FileFinder constructFromConfiguration(AutoLinkPreferences autoLinkPreferences, BibDatabase library) {
        return switch (autoLinkPreferences.getCitationKeyDependency()) {
            case START ->
                    new CitationKeyBasedFileFinder(false);
            case EXACT ->
                    new CitationKeyBasedFileFinder(true);
            case REGEX ->
                    new RegExpBasedFileFinder(autoLinkPreferences.getRegularExpression(), autoLinkPreferences.getKeywordSeparator(), library);
        };
    }

    /// The constructed file finder is based on broken linked file names.
    public static FileFinder constructBrokenLinkedFileNameBasedFileFinder() {
        return new BrokenLinkedFileNameBasedFileFinder();
    }
}
