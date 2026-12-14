package org.jabref.logic.integrity;

import java.util.List;

import org.jabref.logic.l10n.Localization;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.InternalField;

import org.jspecify.annotations.NullMarked;

/// Checks if there is non-comment text before an entry that can break BibTeX or Biber compilation.
@NullMarked
public class CommentsBeforeEntryChecker implements EntryChecker {

    @Override
    public List<IntegrityMessage> check(BibEntry entry) {
        String comments = entry.getUserComments();
        if (comments.isBlank()) {
            return List.of();
        }

        boolean hasNonCommentText = comments.lines()
                                            .map(String::stripLeading)
                                            .filter(line -> !line.isEmpty())
                                            .anyMatch(line -> !line.startsWith("%"));
        if (hasNonCommentText) {
            return List.of(new IntegrityMessage(
                    Localization.lang("Unexpected non-comment text before entry"),
                    entry,
                    InternalField.KEY_FIELD));
        }
        return List.of();
    }
}
