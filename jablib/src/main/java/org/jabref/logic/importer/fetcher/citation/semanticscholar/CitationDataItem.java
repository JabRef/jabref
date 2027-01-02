package org.jabref.logic.importer.fetcher.citation.semanticscholar;

import java.util.Optional;

import org.jspecify.annotations.Nullable;

/// Used for GSON
public class CitationDataItem {
    // Gson sets the fields directly, and the API may omit a value or send it as null
    private @Nullable PaperDetails citingPaper;

    public Optional<PaperDetails> getCitingPaper() {
        return Optional.ofNullable(citingPaper);
    }

    public void setCitingPaper(PaperDetails citingPaper) {
        this.citingPaper = citingPaper;
    }
}
