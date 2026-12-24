package org.jabref.logic.importer.fetcher.transformers;

import java.util.Locale;
import java.util.Optional;

/// Query transformer for the WorldCat Search API v2.
///
/// Index labels are listed at <https://help.oclc.org/Librarian_Toolbox/Searching_WorldCat_Indexes/Bibliographic_records/Bibliographic_record_indexes/Bibliographic_record_index_lists>.
/// The API rejects the year index (`yr:`) inside the query.
/// Thus, years are collected here and sent by the fetcher as the `datePublished` parameter.
public class WorldCatQueryTransformer extends YearAndYearRangeByFilteringQueryTransformer {

    @Override
    protected String getLogicalAndOperator() {
        return " AND ";
    }

    @Override
    protected String getLogicalOrOperator() {
        return " OR ";
    }

    @Override
    protected String getLogicalNotOperator() {
        return "NOT ";
    }

    @Override
    protected String handleAuthor(String author) {
        return createKeyValuePair("au", author);
    }

    @Override
    protected String handleTitle(String title) {
        return createKeyValuePair("ti", title);
    }

    @Override
    protected String handleJournal(String journalTitle) {
        return createKeyValuePair("so", journalTitle);
    }

    @Override
    protected String handleDoi(String doi) {
        return createKeyValuePair("sn", doi);
    }

    @Override
    protected Optional<String> handleOtherField(String fieldAsString, String term) {
        return switch (fieldAsString.toLowerCase(Locale.ROOT)) {
            case "isbn" ->
                    Optional.of(createKeyValuePair("bn", term));
            case "issn" ->
                    Optional.of(createKeyValuePair("in", term));
            case "publisher" ->
                    Optional.of(createKeyValuePair("pb", term));
            default ->
                    // WorldCat answers an unknown index with an error
                    handleUnFieldedTerm(term);
        };
    }
}
