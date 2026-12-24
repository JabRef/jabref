package org.jabref.logic.formatter.bibtexfields;

import org.jabref.logic.formatter.Formatter;
import org.jabref.logic.l10n.Localization;

import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/// Trim all whitespace characters (as defined in Java) in the beginning and at the end of the string.
public class TrimWhitespaceFormatter extends Formatter {

    private static final Logger LOGGER = LoggerFactory.getLogger(TrimWhitespaceFormatter.class);

    private static boolean hasEscapedTrailingSpace(String value, String trimmed) {
        if (!trimmed.endsWith("\\")) {
            return false;
        }

        int lastBackslashIndex = value.lastIndexOf('\\');
        if (lastBackslashIndex + 1 >= value.length()
                || value.charAt(lastBackslashIndex + 1) != ' ') {
            return false;
        }

        int backslashCount = 0;
        for (int i = trimmed.length() - 1; i >= 0 && trimmed.charAt(i) == '\\'; i--) {
            backslashCount++;
        }

        return backslashCount % 2 == 1;
    }

    @Override
    public String getName() {
        return Localization.lang("Trim whitespace characters");
    }

    @Override
    public String getKey() {
        return "trim_whitespace";
    }

    @Override
    public String format(@NonNull String value) {
        String result = value.trim();
        if (hasEscapedTrailingSpace(value, result)) {
            result += " ";
        }
        LOGGER.trace("Formatted '{}' to '{}'", value, result);
        return result;
    }

    @Override
    public String getDescription() {
        return Localization.lang("Trim all whitespace characters in the field content.");
    }

    @Override
    public String getExampleInput() {
        return "\r\n InCDMA\n\r ";
    }
}
