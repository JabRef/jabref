package org.jabref.logic.search.inmemory;

import java.time.Duration;
import java.util.EnumSet;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import org.jabref.logic.search.AccentFolding;
import org.jabref.logic.search.query.SearchFieldConstants;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.field.FieldFactory;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.search.SearchFlags;
import org.jabref.model.search.query.SearchQuery;
import org.jabref.model.strings.LatexToUnicodeAdapter;
import org.jabref.search.SearchBaseVisitor;
import org.jabref.search.SearchParser;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/// Walks a Search.g4 parse tree against a single [BibEntry] and returns whether the entry matches.
///
/// Operator semantics mirror [org.jabref.logic.search.query.SearchToSqlVisitor].
/// Pseudo-fields supported: `any` / `anyfield`, `key`, `entrytype`, `anykeyword`.
class BibEntryMatchVisitor extends SearchBaseVisitor<Boolean> {

    private static final Logger LOGGER = LoggerFactory.getLogger(BibEntryMatchVisitor.class);
    private static final String GROUPS_FIELD_NAME = StandardField.GROUPS.getName();

    /// Compiled regexes shared across all visitor instances (one instance is created per [BibEntry],
    /// so an instance-level cache would not help when scanning a library). Keyed by pattern + case mode.
    private static final Cache<RegexKey, Pattern> COMPILED_PATTERNS =
            Caffeine.newBuilder()
                    .expireAfterWrite(Duration.ofMinutes(15))
                    .expireAfterAccess(Duration.ofMinutes(15))
                    .build();

    private record RegexKey(String pattern, boolean caseSensitive) {
    }

    private final BibEntry entry;
    private final EnumSet<SearchFlags> searchBarFlags;
    private final Character keywordSeparator;

    BibEntryMatchVisitor(BibEntry entry, EnumSet<SearchFlags> searchBarFlags, Character keywordSeparator) {
        this.entry = entry;
        this.searchBarFlags = searchBarFlags;
        this.keywordSeparator = keywordSeparator;
    }

    @Override
    public Boolean visitStart(SearchParser.StartContext ctx) {
        // start : EOF | andExpression EOF — empty query matches everything
        if (ctx.andExpression() == null) {
            return true;
        }
        return visit(ctx.andExpression());
    }

    @Override
    public Boolean visitImplicitAndExpression(SearchParser.ImplicitAndExpressionContext ctx) {
        return ctx.expression().stream().allMatch(expr -> Boolean.TRUE.equals(visit(expr)));
    }

    @Override
    public Boolean visitParenExpression(SearchParser.ParenExpressionContext ctx) {
        return visit(ctx.andExpression());
    }

    @Override
    public Boolean visitNegatedExpression(SearchParser.NegatedExpressionContext ctx) {
        return !Boolean.TRUE.equals(visit(ctx.expression()));
    }

    @Override
    public Boolean visitBinaryExpression(SearchParser.BinaryExpressionContext ctx) {
        boolean left = Boolean.TRUE.equals(visit(ctx.left));
        if (ctx.bin_op.getType() == SearchParser.AND) {
            return left && Boolean.TRUE.equals(visit(ctx.right));
        }
        return left || Boolean.TRUE.equals(visit(ctx.right));
    }

    @Override
    public Boolean visitComparisonExpression(SearchParser.ComparisonExpressionContext ctx) {
        return visit(ctx.comparison());
    }

    @Override
    public Boolean visitComparison(SearchParser.ComparisonContext ctx) {
        String term = SearchQuery.unescapeSearchValue(ctx.searchValue());

        if (ctx.FIELD() == null) {
            // Unfielded bareword: apply search-bar flags
            boolean caseSensitive = searchBarFlags.contains(SearchFlags.CASE_SENSITIVE);
            SearchFlags matchKind = searchBarFlags.contains(SearchFlags.REGULAR_EXPRESSION)
                                    ? SearchFlags.REGULAR_EXPRESSION
                                    : SearchFlags.INEXACT_MATCH;
            return matchAnyField(term, matchKind, caseSensitive);
        }

        String fieldName = ctx.FIELD().getText().toLowerCase(Locale.ROOT);
        int operator = ctx.operator().getStart().getType();
        OperatorFlags flags = mapOperator(operator);

        // field = "" / field != "" — presence/absence
        if (term.isEmpty()) {
            boolean present = isFieldPresent(fieldName);
            return flags.negation ? present : !present;
        }

        boolean matched = matchField(fieldName, term, flags.matchKind, flags.caseSensitive);
        return flags.negation != matched;
    }

    private boolean isFieldPresent(String fieldName) {
        return switch (fieldName) {
            case SearchFieldConstants.KEY,
                 SearchFieldConstants.CITATION_KEY ->
                    entry.getCitationKey().isPresent();
            case SearchFieldConstants.ENTRY_TYPE ->
                    true; // every entry has a type
            case SearchFieldConstants.ANY_FIELD,
                 SearchFieldConstants.ANY_FIELD_ALIAS ->
                    entry.getFields().stream()
                         .anyMatch(f -> !GROUPS_FIELD_NAME.equals(f.getName()));
            case SearchFieldConstants.ANY_KEYWORD ->
                    entry.getField(StandardField.KEYWORDS).isPresent();
            default ->
                    entry.getFields().stream()
                         .anyMatch(f -> f.getName().equalsIgnoreCase(fieldName));
        };
    }

    private boolean matchField(String fieldName, String term, SearchFlags matchKind, boolean caseSensitive) {
        return switch (fieldName) {
            case SearchFieldConstants.KEY,
                 SearchFieldConstants.CITATION_KEY ->
                    entry.getCitationKey()
                         .map(v -> matchRawValue(v, term, matchKind, caseSensitive))
                         .orElse(false);
            case SearchFieldConstants.ENTRY_TYPE ->
                    matchRawValue(entry.getType().getName(), term, matchKind, caseSensitive);
            case SearchFieldConstants.ANY_FIELD,
                 SearchFieldConstants.ANY_FIELD_ALIAS ->
                    matchAnyField(term, matchKind, caseSensitive);
            case SearchFieldConstants.ANY_KEYWORD ->
                    matchAnyKeyword(term, matchKind, caseSensitive);
            default ->
                    matchNamedField(fieldName, term, matchKind, caseSensitive);
        };
    }

    private boolean matchNamedField(String fieldName, String term, SearchFlags matchKind, boolean caseSensitive) {
        for (Field field : entry.getFields()) {
            if (!field.getName().equalsIgnoreCase(fieldName)) {
                continue;
            }
            if (matchStoredField(field, term, matchKind, caseSensitive)) {
                return true;
            }
        }
        return false;
    }

    private boolean matchAnyField(String term, SearchFlags matchKind, boolean caseSensitive) {
        for (Field field : entry.getFields()) {
            if (GROUPS_FIELD_NAME.equals(field.getName())) {
                continue;
            }
            if (matchStoredField(field, term, matchKind, caseSensitive)) {
                return true;
            }
        }
        return false;
    }

    private boolean matchAnyKeyword(String term, SearchFlags matchKind, boolean caseSensitive) {
        for (var keyword : entry.getKeywords(keywordSeparator)) {
            String value = keyword.toString();
            if (matchRawValue(value, term, matchKind, caseSensitive)
                    || matchDecodedValue(value, keyword.toLatexFreeString(), term, matchKind, caseSensitive)) {
                return true;
            }
        }
        return false;
    }

    private boolean matchStoredField(Field field, String term, SearchFlags matchKind, boolean caseSensitive) {
        return entry.getField(field)
                    .filter(value -> matchRawValue(value, term, matchKind, caseSensitive)
                            || (FieldFactory.isLatexField(field)
                            && entry.getFieldLatexFree(field)
                                    .filter(decodedValue -> matchDecodedValue(value, decodedValue, term, matchKind, caseSensitive))
                                    .isPresent()))
                    .isPresent();
    }

    // [impl->req~search.latex-unicode-equivalence~1]

    /// @param value        the original field text, which may contain LaTeX such as `D{\"{u}}sseldorf`
    /// @param decodedValue the LaTeX-free text, such as `Düsseldorf`. Plain Unicode text may be identical in both forms.
    /// @param matchKind    one of [SearchFlags#INEXACT_MATCH], [SearchFlags#EXACT_MATCH], [SearchFlags#REGULAR_EXPRESSION]
    private static boolean matchDecodedValue(String value, String decodedValue, String term, SearchFlags matchKind, boolean caseSensitive) {
        boolean valueChanged = !decodedValue.equals(value);
        if (valueChanged && matchRawValue(decodedValue, term, matchKind, caseSensitive)) {
            return true;
        }
        if (matchKind == SearchFlags.REGULAR_EXPRESSION) {
            return false;
        }

        String decodedTerm = LatexToUnicodeAdapter.format(term);
        return !decodedTerm.isEmpty() && !decodedTerm.equals(term)
                && (matchRawValue(value, decodedTerm, matchKind, caseSensitive)
                || (valueChanged && matchRawValue(decodedValue, decodedTerm, matchKind, caseSensitive)));
    }

    private static boolean matchRawValue(String value, String term, SearchFlags matchKind, boolean caseSensitive) {
        return switch (matchKind) {
            case INEXACT_MATCH ->
                    contains(value, term, caseSensitive);
            case EXACT_MATCH ->
                    caseSensitive ? value.equals(term) : value.equalsIgnoreCase(term);
            case REGULAR_EXPRESSION ->
                    matchRegex(value, term, caseSensitive);
            default ->
                    throw new IllegalArgumentException("matchKind must be INEXACT_MATCH, EXACT_MATCH, or REGULAR_EXPRESSION, got " + matchKind);
        };
    }

    // [impl->req~search.unaccented-contains~1]
    private static boolean contains(String value, String term, boolean caseSensitive) {
        String comparisonValue = caseSensitive ? value : value.toLowerCase(Locale.ROOT);
        String comparisonTerm = caseSensitive ? term : term.toLowerCase(Locale.ROOT);
        if (comparisonValue.contains(comparisonTerm)) {
            return true;
        }
        if (AccentFolding.isAscii(value) || AccentFolding.hasAccents(term)) {
            return false;
        }
        String foldedValue = AccentFolding.fold(value);
        if (foldedValue.equals(value)) {
            return false;
        }
        return caseSensitive
               ? foldedValue.contains(term)
               : foldedValue.toLowerCase(Locale.ROOT).contains(comparisonTerm);
    }

    private static boolean matchRegex(String value, String pattern, boolean caseSensitive) {
        try {
            Pattern compiled = COMPILED_PATTERNS.asMap().computeIfAbsent(
                    new RegexKey(pattern, caseSensitive),
                    key -> Pattern.compile(key.pattern(), key.caseSensitive() ? 0 : Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE));
            return compiled.matcher(value).find();
        } catch (PatternSyntaxException e) {
            LOGGER.debug("Invalid regex pattern '{}': {}", pattern, e.getMessage());
            return false;
        }
    }

    /// @param matchKind one of [SearchFlags#INEXACT_MATCH], [SearchFlags#EXACT_MATCH], [SearchFlags#REGULAR_EXPRESSION]
    private record OperatorFlags(SearchFlags matchKind, boolean caseSensitive, boolean negation) {
    }

    private static OperatorFlags mapOperator(int tokenType) {
        return switch (tokenType) {
            case SearchParser.EQUAL,
                 SearchParser.CONTAINS ->
                    new OperatorFlags(SearchFlags.INEXACT_MATCH, false, false);
            case SearchParser.CEQUAL ->
                    new OperatorFlags(SearchFlags.INEXACT_MATCH, true, false);
            case SearchParser.EEQUAL,
                 SearchParser.MATCHES ->
                    new OperatorFlags(SearchFlags.EXACT_MATCH, false, false);
            case SearchParser.CEEQUAL ->
                    new OperatorFlags(SearchFlags.EXACT_MATCH, true, false);
            case SearchParser.REQUAL ->
                    new OperatorFlags(SearchFlags.REGULAR_EXPRESSION, false, false);
            case SearchParser.CREEQUAL ->
                    new OperatorFlags(SearchFlags.REGULAR_EXPRESSION, true, false);
            case SearchParser.NEQUAL ->
                    new OperatorFlags(SearchFlags.INEXACT_MATCH, false, true);
            case SearchParser.NCEQUAL ->
                    new OperatorFlags(SearchFlags.INEXACT_MATCH, true, true);
            case SearchParser.NEEQUAL ->
                    new OperatorFlags(SearchFlags.EXACT_MATCH, false, true);
            case SearchParser.NCEEQUAL ->
                    new OperatorFlags(SearchFlags.EXACT_MATCH, true, true);
            case SearchParser.NREQUAL ->
                    new OperatorFlags(SearchFlags.REGULAR_EXPRESSION, false, true);
            case SearchParser.NCREEQUAL ->
                    new OperatorFlags(SearchFlags.REGULAR_EXPRESSION, true, true);
            default ->
                    new OperatorFlags(SearchFlags.INEXACT_MATCH, false, false);
        };
    }
}
