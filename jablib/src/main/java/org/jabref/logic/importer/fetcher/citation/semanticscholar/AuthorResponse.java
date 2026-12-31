package org.jabref.logic.importer.fetcher.citation.semanticscholar;

import java.util.Optional;

import org.jspecify.annotations.Nullable;

/// Used for GSON
public class AuthorResponse {
    // Gson sets the fields directly, and the API may omit a value or send it as null
    private @Nullable String authorId;
    private @Nullable String name;

    public Optional<String> getAuthorId() {
        return Optional.ofNullable(authorId);
    }

    public void setAuthorId(String authorId) {
        this.authorId = authorId;
    }

    public Optional<String> getName() {
        return Optional.ofNullable(name);
    }

    public void setName(String name) {
        this.name = name;
    }
}
