package org.jabref.logic.util.strings;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.IntConsumer;
import java.util.function.ObjIntConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.NullMarked;

/// Finds unescaped LaTeX special characters in bibliography text.
@NullMarked
public final class LatexSpecialCharacters {
    private static final String SCOPED_ENVIRONMENT = "(?:equation|gather|gathered|multline|math|displaymath|"
            + "(?<alignment>align|alignat|flalign|eqnarray|split|aligned|alignedat|cases|array|smallmatrix|"
            + "matrix|pmatrix|bmatrix|Bmatrix|vmatrix|Vmatrix)|(?<textalignment>tabular))\\*?";

    // Match backslash pairs and control symbols before considering their characters as text.
    private static final Pattern TOKEN = Pattern.compile(
            "\\\\(?:verb\\*?+(?<delimiter>[^A-Za-z\\s])"
                    + "|begin\\s*+\\{(?<verbatim>verbatim\\*?)\\}"
                    + "|(?<url>(?:url|nolinkurl|href)\\s*+\\{)"
                    + "|(?<hrefoptions>href\\s*+)(?=\\[)"
                    + "|(?:url|nolinkurl)(?![A-Za-z])\\s*+(?<urldelimiter>[^\\s{])"
                    + "|(?<keycommand>cite\\*?+|ref\\*?+|label)(?=\\s*+[\\[{])"
                    + "|(?<argumentmode>text|mbox|textrm|textbf|textit|textsf|texttt|textup|emph|ensuremath)\\s*+\\{"
                    + "|(?<environmentcommand>begin|end)\\s*+\\{(?<environment>" + SCOPED_ENVIRONMENT + ")\\}"
                    + "|[^\\r\\n])|\\$\\$?|[%#&_{}]");

    private static final IntConsumer IGNORE = _ -> {
    };
    private static final ObjIntConsumer<LiteralIssue> IGNORE_LITERAL_ISSUE = (_, _) -> {
    };

    @NullMarked
    public enum LiteralIssue {
        INLINE_URL_CHARACTER,
        INLINE_URL_DELIMITER,
        KEY_PERCENT
    }

    @NullMarked
    private enum Mode {
        TEXT,
        TEXT_ALIGNMENT,
        MATH,
        ALIGNMENT
    }

    @NullMarked
    private record Scope(String end, int openingDollar, int braceDepth, Mode mode) {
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
        forEachUnescaped(value, report, IGNORE);
    }

    /// Also reports the opening offsets of unmatched dollar scopes to a separate consumer.
    public static void forEachUnescaped(String value, IntConsumer report, IntConsumer unclosedDollar) {
        scan(new TokenScanner(value), report, unclosedDollar, IGNORE);
    }

    /// Also reports percent signs in keys and raw percent and hash signs in inline URLs.
    public static void forEachFieldIssue(String value, IntConsumer report, ObjIntConsumer<LiteralIssue> literalReport) {
        scan(new TokenScanner(value, literalReport), report, IGNORE, IGNORE);
    }

    /// Inserts spaces at boundaries between adjacent inline formulas for parsers that
    /// interpret the two dollar tokens at such a boundary as a single display delimiter.
    public static String separateAdjacentInlineMath(String value) {
        List<Integer> boundaries = new ArrayList<>();
        scan(new TokenScanner(value), IGNORE, IGNORE, boundaries::add);
        if (boundaries.isEmpty()) {
            return value;
        }

        StringBuilder separated = new StringBuilder(value.length() + boundaries.size());
        int copiedThrough = 0;
        for (int boundary : boundaries) {
            separated.append(value, copiedThrough, boundary).append(' ');
            copiedThrough = boundary;
        }
        return separated.append(value, copiedThrough, value.length()).toString();
    }

    private static void scan(TokenScanner scanner, IntConsumer report, IntConsumer unclosedDollar, IntConsumer adjacentInlineMath) {
        Matcher tokens = scanner.tokens;
        Deque<Scope> scopes = new ArrayDeque<>();
        scopes.push(new Scope("", -1, 0, Mode.TEXT));
        int braceDepth = 0;
        while (scanner.find()) {
            String token = tokens.start("environmentcommand") >= 0
                           ? "\\" + tokens.group("environmentcommand") + "{" + tokens.group("environment") + "}"
                           : tokens.group();
            Scope scope = scopes.getFirst();
            if (tokens.start("argumentmode") >= 0) {
                Mode mode = "ensuremath".equals(tokens.group("argumentmode")) ? Mode.MATH : Mode.TEXT;
                scopes.push(new Scope("}", -1, ++braceDepth, mode));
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
                adjacentInlineMath.accept(tokens.start() + 1);
                scopes.pop();
                scopes.push(new Scope("$", tokens.start() + 1, braceDepth, Mode.MATH));
            } else if (token.startsWith("\\begin{")) {
                Mode mode;
                if (tokens.start("textalignment") >= 0) {
                    mode = Mode.TEXT_ALIGNMENT;
                } else {
                    mode = tokens.start("alignment") >= 0 ? Mode.ALIGNMENT : Mode.MATH;
                }
                scopes.push(new Scope("\\end" + token.substring("\\begin".length()), -1, braceDepth, mode));
            } else if (scope.mode() == Mode.TEXT || scope.mode() == Mode.TEXT_ALIGNMENT) {
                scanTextToken(tokens, scopes, braceDepth, report);
            } else if ("%".equals(token) || "#".equals(token) || token.startsWith("$")
                    || ("&".equals(token) && scope.mode() != Mode.ALIGNMENT)) {
                report.accept(tokens.start());
            }
        }
        for (Scope scope : scopes.reversed()) {
            if (scope.openingDollar() >= 0) {
                report.accept(scope.openingDollar());
                unclosedDollar.accept(scope.openingDollar());
            }
        }
    }

    private static void scanTextToken(Matcher tokens, Deque<Scope> scopes, int braceDepth, IntConsumer report) {
        switch (tokens.group()) {
            case "%",
                 "#",
                 "_" ->
                    report.accept(tokens.start());
            case "&" -> {
                Scope scope = scopes.getFirst();
                if (scope.mode() != Mode.TEXT_ALIGNMENT || braceDepth != scope.braceDepth()) {
                    report.accept(tokens.start());
                }
            }
            case "$",
                 "$$" ->
                    scopes.push(new Scope(tokens.group(), tokens.start(), braceDepth, Mode.MATH));
            case "\\(" ->
                    scopes.push(new Scope("\\)", -1, braceDepth, Mode.MATH));
            case "\\[" ->
                    scopes.push(new Scope("\\]", -1, braceDepth, Mode.MATH));
            default -> {
            }
        }
    }

    @NullMarked
    private static final class TokenScanner {
        private final String value;
        private final Matcher tokens;
        private final ObjIntConsumer<LiteralIssue> literalReport;
        private final Set<Integer> keyArguments = new HashSet<>();
        private int[] argumentEnds = new int[0];
        private int[] verbatimEnds = new int[0];

        private TokenScanner(String value) {
            this(value, IGNORE_LITERAL_ISSUE);
        }

        private TokenScanner(String value, ObjIntConsumer<LiteralIssue> literalReport) {
            this.value = value;
            this.literalReport = literalReport;
            this.tokens = TOKEN.matcher(value);
        }

        private boolean find() {
            while (tokens.find()) {
                if (tokens.start("delimiter") >= 0) {
                    skipInlineVerbatim();
                } else if (tokens.start("verbatim") >= 0) {
                    String closing = "\\end{" + tokens.group("verbatim") + "}";
                    int end = value.indexOf(closing, tokens.end());
                    tokens.region(end < 0 ? value.length() : end + closing.length(), value.length());
                } else if (tokens.start("keycommand") >= 0) {
                    findKeyArgument();
                } else if (tokens.start("url") >= 0) {
                    skipBracedUrl(tokens.end() - 1);
                } else if (tokens.start("hrefoptions") >= 0) {
                    int openingBrace = skipWhitespace(argumentEnd(tokens.end()).orElse(value.length()));
                    if (openingBrace < value.length() && value.charAt(openingBrace) == '{') {
                        skipBracedUrl(openingBrace);
                    }
                } else if (tokens.start("urldelimiter") >= 0) {
                    skipDelimitedUrl();
                } else if (keyArguments.remove(tokens.start())) {
                    skipLiteralArgument(tokens.start());
                } else {
                    return true;
                }
            }
            return false;
        }

        private void skipBracedUrl(int openingBrace) {
            argumentEnd(openingBrace).ifPresent(end -> {
                reportInlineUrlCharacters(openingBrace + 1, end - 1);
                tokens.region(end, value.length());
            });
        }

        private void skipDelimitedUrl() {
            int delimiter = tokens.start("urldelimiter");
            int end = verbatimEnd(delimiter).orElse(delimiter);
            if (end > delimiter && literalReport != IGNORE_LITERAL_ISSUE) {
                char character = value.charAt(delimiter);
                if (character == '%' || character == '#') {
                    literalReport.accept(LiteralIssue.INLINE_URL_DELIMITER, delimiter);
                }
                int delimiterWidth = tokens.end() - delimiter;
                reportInlineUrlCharacters(tokens.end(), end - delimiterWidth);
            }
            tokens.region(end, value.length());
        }

        private void skipInlineVerbatim() {
            int delimiter = tokens.start("delimiter");
            // An unterminated command leaves its delimiter available for normal scanning.
            tokens.region(verbatimEnd(delimiter).orElse(delimiter), value.length());
        }

        private OptionalInt verbatimEnd(int delimiter) {
            if (verbatimEnds.length == 0) {
                verbatimEnds = indexVerbatimEnds(delimiter);
            }
            int end = verbatimEnds[delimiter];
            return end == 0 ? OptionalInt.empty() : OptionalInt.of(end);
        }

        private void reportInlineUrlCharacters(int start, int end) {
            if (literalReport == IGNORE_LITERAL_ISSUE) {
                return;
            }
            for (int position = start; position < end; position++) {
                switch (value.charAt(position)) {
                    case '\\' ->
                            position++;
                    case '%',
                         '#' ->
                            literalReport.accept(LiteralIssue.INLINE_URL_CHARACTER, position);
                    default -> {
                    }
                }
            }
        }

        private int[] indexVerbatimEnds(int start) {
            // Index once so distinct unterminated delimiters never rescan the same suffix.
            int[] ends = new int[value.length()];
            Map<Integer, Integer> nextEnds = new HashMap<>();
            for (int end = value.length(); end > start; ) {
                int character = value.codePointBefore(end);
                int position = end - Character.charCount(character);
                ends[position] = nextEnds.getOrDefault(character, 0);
                switch (character) {
                    case '\r',
                         '\n',
                         0x85,
                         0x2028,
                         0x2029 ->
                            nextEnds.clear();
                    default -> {
                    }
                }
                nextEnds.put(character, end);
                end = position;
            }
            return ends;
        }

        private void findKeyArgument() {
            int position = skipWhitespace(tokens.end());
            if (tokens.group("keycommand").startsWith("cite")) {
                for (int optional = 0; optional < 2 && position < value.length() && value.charAt(position) == '['; optional++) {
                    position = skipWhitespace(argumentEnd(position).orElse(value.length()));
                }
            }
            if (position < value.length() && value.charAt(position) == '{' && argumentEnd(position).isPresent()) {
                keyArguments.add(position);
            }
        }

        private int skipWhitespace(int position) {
            while (position < value.length() && Character.isWhitespace(value.charAt(position))) {
                position++;
            }
            return position;
        }

        private void skipLiteralArgument(int openingBrace) {
            argumentEnd(openingBrace).ifPresent(end -> {
                if (literalReport != IGNORE_LITERAL_ISSUE) {
                    for (int position = openingBrace + 1; position < end - 1; position++) {
                        if (value.charAt(position) == '%') {
                            literalReport.accept(LiteralIssue.KEY_PERCENT, position);
                        }
                    }
                }
                tokens.region(end, value.length());
            });
        }

        private OptionalInt argumentEnd(int openingDelimiter) {
            if (argumentEnds.length == 0) {
                argumentEnds = indexArgumentEnds(tokens.start());
            }
            int end = argumentEnds[openingDelimiter];
            return end == 0 ? OptionalInt.empty() : OptionalInt.of(end);
        }

        private int[] indexArgumentEnds(int start) {
            // Index once so unterminated arguments cannot repeatedly scan the rest of the field.
            int[] ends = new int[value.length()];
            Deque<Integer> openings = new ArrayDeque<>();
            for (int position = start; position < value.length(); position++) {
                char character = value.charAt(position);
                switch (character) {
                    case '\\' ->
                            position++;
                    case '{',
                         '[' ->
                            openings.push(position);
                    case '}',
                         ']' -> {
                        // A closing bracket ends optional arguments at the current brace depth.
                        // Crossing a closing brace instead leaves those arguments unterminated.
                        while (!openings.isEmpty() && value.charAt(openings.getFirst()) == '[') {
                            int opening = openings.pop();
                            if (character == ']') {
                                ends[opening] = position + 1;
                            }
                        }
                        if (character == '}' && !openings.isEmpty()) {
                            ends[openings.pop()] = position + 1;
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
