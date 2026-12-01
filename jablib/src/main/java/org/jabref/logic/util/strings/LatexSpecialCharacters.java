package org.jabref.logic.util.strings;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.IntConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.NullMarked;

/// Finds unescaped LaTeX special characters in bibliography text.
@NullMarked
public final class LatexSpecialCharacters {
    private static final String MATH_ENVIRONMENT = "(?:equation|align|alignat|flalign|gather|multline|eqnarray|math|displaymath|"
            + "split|aligned|alignedat|gathered|cases|array|matrix|pmatrix|bmatrix|Bmatrix|vmatrix|Vmatrix)\\*?";

    // Match backslash pairs and control symbols before considering their characters as text.
    private static final Pattern TOKEN = Pattern.compile(
            "\\\\(?:verb\\*?+(?<delimiter>[^A-Za-z\\s]).*?\\k<delimiter>"
                    + "|(?<url>(?:url|nolinkurl|href)\\s*+\\{)"
                    + "|(?<text>text\\s*+\\{)"
                    + "|(?<mathcommand>begin|end)\\s*+\\{(?<environment>" + MATH_ENVIRONMENT + ")\\}"
                    + "|[^\\r\\n])|\\$\\$?|[%#&_{}]");

    @NullMarked
    private record Scope(String end, int openingDollar, int braceDepth) {
        private boolean isMath() {
            return !end.isEmpty() && !"}".equals(end);
        }
    }

    private LatexSpecialCharacters() {
    }

    public static String escapePercents(String value) {
        StringBuilder escaped = new StringBuilder(value.length());
        int copiedThrough = 0;
        TokenScanner scanner = new TokenScanner(value);
        Matcher tokens = scanner.tokens;
        while (scanner.find()) {
            if (value.charAt(tokens.start()) != '%') {
                continue;
            }
            escaped.append(value, copiedThrough, tokens.start()).append("\\%");
            copiedThrough = tokens.end();
        }
        return escaped.append(value, copiedThrough, value.length()).toString();
    }

    /// Reports the offsets of unescaped percent and hash signs, misplaced ampersands and underscores,
    /// and unmatched or misplaced dollar delimiters.
    public static void forEachUnescaped(String value, IntConsumer report) {
        TokenScanner scanner = new TokenScanner(value);
        Matcher tokens = scanner.tokens;
        Deque<Scope> scopes = new ArrayDeque<>();
        scopes.push(new Scope("", -1, 0));
        int braceDepth = 0;
        while (scanner.find()) {
            String token = tokens.start("mathcommand") >= 0
                           ? "\\" + tokens.group("mathcommand") + "{" + tokens.group("environment") + "}"
                           : tokens.group();
            Scope scope = scopes.getFirst();
            if (tokens.start("text") >= 0) {
                scopes.push(new Scope("}", -1, ++braceDepth));
            } else if ("{".equals(token)) {
                braceDepth++;
            } else if ("}".equals(token)) {
                if (token.equals(scope.end()) && braceDepth == scope.braceDepth()) {
                    scopes.pop();
                }
                braceDepth = Math.max(0, braceDepth - 1);
            } else if (token.equals(scope.end())) {
                scopes.pop();
            } else if ("$".equals(scope.end()) && "$$".equals(token)) {
                // Adjacent inline formulas can close and reopen math without intervening text.
                scopes.pop();
                scopes.push(new Scope("$", tokens.start() + 1, braceDepth));
            } else if (token.startsWith("\\begin{")) {
                scopes.push(new Scope("\\end" + token.substring("\\begin".length()), -1, braceDepth));
            } else if (!scope.isMath()) {
                scanTextToken(tokens, scopes, braceDepth, report);
            } else if ("%".equals(token) || "#".equals(token) || token.startsWith("$")
                    || ("&".equals(token) && !scope.end().startsWith("\\end{"))) {
                report.accept(tokens.start());
            }
        }
        for (Scope scope : scopes.reversed()) {
            if (scope.openingDollar() >= 0) {
                report.accept(scope.openingDollar());
            }
        }
    }

    private static void scanTextToken(Matcher tokens, Deque<Scope> scopes, int braceDepth, IntConsumer report) {
        switch (tokens.group()) {
            case "%",
                 "#",
                 "&",
                 "_" ->
                    report.accept(tokens.start());
            case "$",
                 "$$" ->
                    scopes.push(new Scope(tokens.group(), tokens.start(), braceDepth));
            case "\\(" ->
                    scopes.push(new Scope("\\)", -1, braceDepth));
            case "\\[" ->
                    scopes.push(new Scope("\\]", -1, braceDepth));
            default -> {
            }
        }
    }

    @NullMarked
    private static final class TokenScanner {
        private final String value;
        private final Matcher tokens;
        private int[] braceEnds = new int[0];

        private TokenScanner(String value) {
            this.value = value;
            this.tokens = TOKEN.matcher(value);
        }

        private boolean find() {
            while (tokens.find()) {
                if (tokens.start("url") < 0) {
                    return true;
                }
                int openingBrace = tokens.end() - 1;
                if (braceEnds.length == 0) {
                    braceEnds = indexBraceEnds(openingBrace);
                }
                int end = braceEnds[openingBrace];
                if (end > 0) {
                    tokens.region(end, value.length());
                }
            }
            return false;
        }

        private int[] indexBraceEnds(int start) {
            // Index once so unterminated arguments cannot repeatedly scan the rest of the field.
            int[] ends = new int[value.length()];
            Deque<Integer> openingBraces = new ArrayDeque<>();
            for (int position = start; position < value.length(); position++) {
                switch (value.charAt(position)) {
                    case '\\' ->
                            position++;
                    case '{' ->
                            openingBraces.push(position);
                    case '}' -> {
                        if (!openingBraces.isEmpty()) {
                            ends[openingBraces.pop()] = position + 1;
                        }
                    }
                    default -> {
                    }
                }
            }
            return ends;
        }
    }
}
