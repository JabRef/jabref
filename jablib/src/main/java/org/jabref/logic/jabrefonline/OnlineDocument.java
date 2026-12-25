package org.jabref.logic.jabrefonline;

import org.jabref.model.entry.BibEntry;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/// A revision of a document as JabRef Online holds it.
///
/// @param id         given by the client that added the document
/// @param generation counts the revisions of the document, starting with 1
/// @param entry      `null` if the document has been deleted
@NullMarked
public record OnlineDocument(
        String id,
        int generation,
        @Nullable BibEntry entry) {
}
