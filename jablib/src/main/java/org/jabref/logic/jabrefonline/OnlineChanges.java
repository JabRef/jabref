package org.jabref.logic.jabrefonline;

import java.time.Instant;
import java.util.List;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/// The answer of JabRef Online to the question what has changed.
///
/// @param userId     the user whose documents these are
/// @param checkpoint everything changed up to this point in time is contained; `null` if the user never had a document
/// @param documents  the changed (and deleted) documents, oldest change first
@NullMarked
public record OnlineChanges(
        String userId,
        @Nullable Instant checkpoint,
        List<OnlineDocument> documents) {
}
