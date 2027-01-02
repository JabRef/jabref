package org.jabref.logic.importer.fetcher.citation.semanticscholar;

import java.util.Optional;

import org.jspecify.annotations.Nullable;

/// Used for GSON
public class ReferenceDataItem {
    // Gson sets the fields directly, and the API may omit a value or send it as null
    private @Nullable PaperDetails citedPaper;

    public Optional<PaperDetails> getCitedPaper() {
        return Optional.ofNullable(citedPaper);
    }
}
