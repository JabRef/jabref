package org.jabref.logic.integrity;

import java.util.List;

import org.jabref.logic.l10n.Localization;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.InternalField;

import org.jspecify.annotations.NullMarked;

/// Checks if there is non-comment text before an entry that can break BibTeX or Biber compilation.
@NullMarked
public class CommentsBeforeEntryChecker implements EntryChecker {

    private static final String COMMENT_KEYWORD = "comment";

    @Override
    public List<IntegrityMessage> check(BibEntry entry) {
        String comments = entry.getUserComments();
        if (hasNonCommentText(comments)) {
            return List.of(new IntegrityMessage(
                    Localization.lang("Unexpected non-comment text before entry"),
                    entry,
                    InternalField.KEY_FIELD));
        }
        return List.of();
    }

    private static boolean hasNonCommentText(String text) {
        int index = 0;
        int length = text.length();

        while (index < length) {
            char current = text.charAt(index);
            if (Character.isWhitespace(current)) {
                index++;
            } else if (current == '%') {
                int lineEnd = text.indexOf('\n', index);
                index = lineEnd < 0 ? length : lineEnd + 1;
            } else if (current == '@') {
                int afterBlock = matchAtCommentBlockEnd(text, index);
                if (afterBlock < 0) {
                    return true;
                }
                index = afterBlock;
            } else {
                return true;
            }
        }
        return false;
    }

    private static int matchAtCommentBlockEnd(String text, int atIndex) {
        int length = text.length();
        int pos = skipWhitespace(text, atIndex + 1);
        if (!text.regionMatches(true, pos, COMMENT_KEYWORD, 0, COMMENT_KEYWORD.length())) {
            return -1;
        }

        pos = skipWhitespace(text, pos + COMMENT_KEYWORD.length());
        if (pos >= length || (text.charAt(pos) != '{' && text.charAt(pos) != '(')) {
            return -1;
        }

        char openDelim = text.charAt(pos);
        char closeDelim = openDelim == '{' ? '}' : ')';
        int depth = 1;
        int cursor = pos + 1;

        while (cursor < length && depth > 0) {
            char ch = text.charAt(cursor);
            if (ch == '\\' && cursor + 1 < length) {
                cursor += 2;
                continue;
            }
            if (ch == openDelim) {
                depth++;
            } else if (ch == closeDelim) {
                depth--;
            }
            cursor++;
        }

        return depth == 0 ? cursor : -1;
    }

    private static int skipWhitespace(String text, int index) {
        int pos = index;
        while (pos < text.length() && Character.isWhitespace(text.charAt(pos))) {
            pos++;
        }
        return pos;
    }
}
