package org.jabref.logic.integrity;

import java.util.List;
import java.util.Locale;

import org.jabref.logic.l10n.Localization;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.InternalField;

import org.jspecify.annotations.NullMarked;

/// Checks if there is non-comment text before an entry that can break BibTeX or Biber compilation.
@NullMarked
public class CommentsBeforeEntryChecker implements EntryChecker {

    private static final String AT_COMMENT_PREFIX = "@comment";

    @Override
    public List<IntegrityMessage> check(BibEntry entry) {
        String comments = entry.getUserComments();
        if (comments.isBlank()) {
            return List.of();
        }

        String remaining = stripAtCommentBlocks(comments);
        boolean hasNonCommentText = remaining.lines()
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

    /// Removes complete `@comment{...}` and `@comment(...)` blocks with balanced delimiters.
    private static String stripAtCommentBlocks(String text) {
        StringBuilder result = new StringBuilder(text.length());
        String lower = text.toLowerCase(Locale.ROOT);
        int index = 0;

        while (index < text.length()) {
            int start = lower.indexOf(AT_COMMENT_PREFIX, index);
            if (start < 0) {
                result.append(text, index, text.length());
                break;
            }

            int pos = start + AT_COMMENT_PREFIX.length();
            while (pos < text.length() && Character.isWhitespace(text.charAt(pos))) {
                pos++;
            }

            if (pos >= text.length() || (text.charAt(pos) != '{' && text.charAt(pos) != '(')) {
                result.append(text, index, start + AT_COMMENT_PREFIX.length());
                index = start + AT_COMMENT_PREFIX.length();
                continue;
            }

            char openDelim = text.charAt(pos);
            char closeDelim = openDelim == '{' ? '}' : ')';
            int depth = 1;
            int cursor = pos + 1;
            while (cursor < text.length() && depth > 0) {
                char current = text.charAt(cursor);
                if (current == openDelim) {
                    depth++;
                } else if (current == closeDelim) {
                    depth--;
                }
                cursor++;
            }

            if (depth == 0) {
                result.append(text, index, start);
                index = cursor;
            } else {
                result.append(text, index, start + AT_COMMENT_PREFIX.length());
                index = start + AT_COMMENT_PREFIX.length();
            }
        }

        return result.toString();
    }
}
