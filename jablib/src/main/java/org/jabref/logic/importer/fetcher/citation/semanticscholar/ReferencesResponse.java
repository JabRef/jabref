package org.jabref.logic.importer.fetcher.citation.semanticscholar;

import java.util.List;
import java.util.Optional;

import org.jspecify.annotations.Nullable;

/// Used for GSON
public class ReferencesResponse {
    private int offset;
    private int next;

    // Gson sets the fields directly, and the API may omit a value or send it as null
    private @Nullable List<ReferenceDataItem> data;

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

    /// Empty if the API sent no list at all, for instance because the publisher withholds the references.
    /// A paper without references has an empty list instead.
    public Optional<List<ReferenceDataItem>> getData() {
        return Optional.ofNullable(data);
    }

    public void setData(List<ReferenceDataItem> data) {
        this.data = data;
    }
}
