package org.jabref.logic.importer.fileformat.citavi;

import org.jspecify.annotations.Nullable;

public record Reference(
        String id,
        @Nullable String referenceType,
        @Nullable String title,
        @Nullable String year,
        @Nullable String abstractText,
        @Nullable String pageRange,
        @Nullable String pageCount,
        @Nullable String volume,
        @Nullable String doi,
        @Nullable String isbn,
        @Nullable String citationKey
) {
}
