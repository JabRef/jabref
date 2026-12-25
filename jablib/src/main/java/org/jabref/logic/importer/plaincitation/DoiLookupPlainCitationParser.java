package org.jabref.logic.importer.plaincitation;

import java.util.Optional;

import org.jabref.logic.importer.FetcherException;
import org.jabref.logic.importer.IdBasedFetcher;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.identifier.DOI;

import org.jspecify.annotations.NullMarked;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/// Uses the metadata registered for the DOI contained in a plain citation instead of guessing the fields from the text.
///
/// If the citation contains no DOI, the lookup fails, or it finds nothing, the fallback parser is used.
///
/// [impl->req~import.plain-citation.doi-lookup~1]
@NullMarked
public class DoiLookupPlainCitationParser implements PlainCitationParser {
    private static final Logger LOGGER = LoggerFactory.getLogger(DoiLookupPlainCitationParser.class);

    private final PlainCitationParser fallback;
    private final IdBasedFetcher doiFetcher;

    public DoiLookupPlainCitationParser(PlainCitationParser fallback, IdBasedFetcher doiFetcher) {
        this.fallback = fallback;
        this.doiFetcher = doiFetcher;
    }

    @Override
    public Optional<BibEntry> parsePlainCitation(String text) throws FetcherException {
        Optional<BibEntry> fetched = DOI.findInText(text).flatMap(this::fetch);
        if (fetched.isPresent()) {
            return fetched;
        }
        return fallback.parsePlainCitation(text);
    }

    private Optional<BibEntry> fetch(DOI doi) {
        try {
            return doiFetcher.performSearchById(doi.asString())
                             .map(entry -> {
                                 if (!entry.hasField(StandardField.DOI)) {
                                     entry.setField(StandardField.DOI, doi.asString());
                                 }
                                 return entry;
                             });
        } catch (FetcherException e) {
            LOGGER.info("Could not fetch entry for DOI {}, falling back to plain-citation parsing", doi.asString(), e);
            return Optional.empty();
        }
    }
}
