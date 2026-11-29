package org.jabref.logic.util.strings;

import java.util.function.IntConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.NullMarked;

/// Finds unescaped LaTeX special characters in bibliography text.
@NullMarked
public final class LatexSpecialCharacters {
    private static final String MATH_ENVIRONMENT = "(?:equation|align|alignat|flalign|gather|multline|eqnarray|math|displaymath|"
            + "split|aligned|alignedat|gathered|cases|matrix|pmatrix|bmatrix|Bmatrix|vmatrix|Vmatrix)\\*?";

    // Match backslash pairs and control symbols before considering their characters as text.
    private static final Pattern TOKEN = Pattern.compile(
            "\\\\(?:verb\\*?+(?<delimiter>[^A-Za-z\\s]).*?\\k<delimiter>"
                    + "|(?:url|nolinkurl|href)\\s*+\\{[^{}]*+\\}"
                    + "|(?:begin|end)\\{" + MATH_ENVIRONMENT + "\\}"
                    + "|[^\\r\\n])|\\$\\$?|[%&_]");

    private LatexSpecialCharacters() {
    }

    public static String escapePercents(String value) {
        Matcher tokens = TOKEN.matcher(value);
        StringBuilder escaped = new StringBuilder(value.length());
        while (tokens.find()) {
            if (value.charAt(tokens.start()) == '%') {
                tokens.appendReplacement(escaped, "\\\\%");
            }
        }
        return tokens.appendTail(escaped).toString();
    }

    /// Reports the offsets of unescaped percent signs, text-mode ampersands and underscores,
    /// and unmatched or misplaced dollar delimiters.
    public static void forEachUnescaped(String value, IntConsumer report) {
        Matcher tokens = TOKEN.matcher(value);
        String mathEnd = "";
        int dollarStart = -1;
        while (tokens.find()) {
            String token = tokens.group();
            if (token.equals(mathEnd)) {
                mathEnd = "";
                dollarStart = -1;
            } else if ("$".equals(mathEnd) && "$$".equals(token)) {
                // Adjacent inline formulas can close and reopen math without intervening text.
                dollarStart = tokens.start() + 1;
            } else if (mathEnd.isEmpty()) {
                switch (token) {
                    case "%",
                         "&",
                         "_" ->
                            report.accept(tokens.start());
                    case "$",
                         "$$" -> {
                        mathEnd = token;
                        dollarStart = tokens.start();
                    }
                    case "\\(" ->
                            mathEnd = "\\)";
                    case "\\[" ->
                            mathEnd = "\\]";
                    default -> {
                        if (token.startsWith("\\begin{")) {
                            mathEnd = "\\end" + token.substring("\\begin".length());
                        }
                    }
                }
            } else if ("%".equals(token) || token.startsWith("$")
                    || ("&".equals(token) && !mathEnd.startsWith("\\end{"))) {
                report.accept(tokens.start());
            }
        }
        if (dollarStart >= 0) {
            report.accept(dollarStart);
        }
    }
}
