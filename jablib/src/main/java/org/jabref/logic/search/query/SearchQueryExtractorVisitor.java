package org.jabref.logic.search.query;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import org.jabref.logic.search.query.SearchQueryConversion.ContainsTerm;
import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.field.FieldFactory;
import org.jabref.model.entry.field.InternalField;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.search.SearchFlags;
import org.jabref.model.search.query.SearchQuery;
import org.jabref.model.search.query.SearchQueryNode;
import org.jabref.search.SearchBaseVisitor;
import org.jabref.search.SearchParser;

/// Tests are located in `org.jabref.logic.search.query.SearchQueryExtractorConversionTest`.
public class SearchQueryExtractorVisitor extends SearchBaseVisitor<List<SearchQueryNode>> {

    private final boolean searchBarRegex;
    private final boolean searchBarCaseSensitive;
    private final List<ContainsTerm> containsTerms = new ArrayList<>();
    private boolean isNegated = false;

    public SearchQueryExtractorVisitor(EnumSet<SearchFlags> searchFlags) {
        searchBarRegex = searchFlags.contains(SearchFlags.REGULAR_EXPRESSION);
        searchBarCaseSensitive = searchFlags.contains(SearchFlags.CASE_SENSITIVE);
    }

    List<ContainsTerm> containsTerms() {
        return containsTerms;
    }

    @Override
    public List<SearchQueryNode> visitStart(SearchParser.StartContext ctx) {
        if (ctx.andExpression() == null) {
            return List.of();
        }
        return visit(ctx.andExpression());
    }

    @Override
    public List<SearchQueryNode> visitImplicitAndExpression(SearchParser.ImplicitAndExpressionContext ctx) {
        List<List<SearchQueryNode>> children = ctx.expression().stream().map(this::visit).toList();
        if (children.size() == 1) {
            return children.getFirst();
        } else {
            List<SearchQueryNode> terms = new ArrayList<>();
            for (List<SearchQueryNode> child : children) {
                terms.addAll(child);
            }
            return terms;
        }
    }

    @Override
    public List<SearchQueryNode> visitNegatedExpression(SearchParser.NegatedExpressionContext ctx) {
        isNegated = !isNegated;
        List<SearchQueryNode> terms = visit(ctx.expression());
        isNegated = !isNegated;
        return terms;
    }

    @Override
    public List<SearchQueryNode> visitBinaryExpression(SearchParser.BinaryExpressionContext ctx) {
        List<SearchQueryNode> terms = new ArrayList<>();
        terms.addAll(visit(ctx.left));
        terms.addAll(visit(ctx.right));
        return terms;
    }

    @Override
    public List<SearchQueryNode> visitParenExpression(SearchParser.ParenExpressionContext ctx) {
        return visit(ctx.andExpression());
    }

    @Override
    public List<SearchQueryNode> visitComparisonExpression(SearchParser.ComparisonExpressionContext ctx) {
        return visit(ctx.comparison());
    }

    @Override
    public List<SearchQueryNode> visitComparison(SearchParser.ComparisonContext ctx) {
        // ignore negated comparisons
        if (isNegated) {
            return List.of();
        }
        if (ctx.operator() != null) {
            int operator = ctx.operator().getStart().getType();
            if (operator == SearchParser.NEQUAL
                    || operator == SearchParser.NCEQUAL
                    || operator == SearchParser.NEEQUAL
                    || operator == SearchParser.NCEEQUAL
                    || operator == SearchParser.NREQUAL
                    || operator == SearchParser.NCREEQUAL) {
                return List.of();
            }
        }
        String term = SearchQuery.unescapeSearchValue(ctx.searchValue());

        // unfielded terms, check the search bar flags
        if (ctx.FIELD() == null) {
            if (!searchBarRegex) {
                containsTerms.add(new ContainsTerm(Optional.empty(), term, searchBarCaseSensitive));
                term = SearchQueryConversion.escapeRegexLiteral(term);
            }
            return List.of(new SearchQueryNode(Optional.empty(), term));
        }

        // TODO: Here, there is no unescaping of the field (e.g., field\=thing=value does not work as expected)
        String field = ctx.FIELD().getText().toLowerCase(Locale.ROOT);

        // Pseudo-fields
        field = switch (field) {
            case SearchFieldConstants.KEY ->
                    InternalField.KEY_FIELD.getName();
            case SearchFieldConstants.ANY_KEYWORD ->
                    StandardField.KEYWORDS.getName();
            case SearchFieldConstants.ANY_FIELD_ALIAS ->
                    SearchFieldConstants.ANY_FIELD;
            default ->
                    field;
        };

        Optional<Field> searchField = SearchFieldConstants.ANY_FIELD.equals(field)
                                      ? Optional.empty()
                                      : Optional.of(FieldFactory.parseField(field));
        int operator = ctx.operator().getStart().getType();
        if (operator == SearchParser.EQUAL || operator == SearchParser.CONTAINS || operator == SearchParser.CEQUAL) {
            containsTerms.add(new ContainsTerm(searchField, term, operator == SearchParser.CEQUAL));
        }
        if (operator != SearchParser.REQUAL && operator != SearchParser.CREEQUAL) {
            term = SearchQueryConversion.escapeRegexLiteral(term);
        }
        return List.of(new SearchQueryNode(searchField, term));
    }
}
