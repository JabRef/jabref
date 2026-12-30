package org.jabref.logic.importer.fetcher.citation.semanticscholar;

import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

/// Used for GSON
public class CitationsResponse {
    private int offset;
    private int next;

    // Gson sets the fields directly, and the API may omit a value or send it as null
    private @Nullable List<CitationDataItem> data;

    public int getOffset() {
        return offset;
    }

    public void setOffset(int offset) {
        this.offset = offset;
    }

    public int getNext() {
        return next;
    }

    public void setNext(int next) {
        this.next = next;
    }

    public List<CitationDataItem> getData() {
        return Objects.requireNonNullElse(data, List.of());
    }

    public void setData(List<CitationDataItem> data) {
        this.data = data;
    }
}
