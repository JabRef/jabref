package org.jabref.logic.importer.fileformat.citavi;

import org.jspecify.annotations.Nullable;

public record KnowledgeItem(
        @Nullable String referenceId,
        @Nullable String coreStatement,
        @Nullable String text,
        @Nullable String pageRangeNumber,
        @Nullable String quotationType,
        @Nullable String quotationIndex
) {
}
