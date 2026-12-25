package org.jabref.logic.search;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.jabref.model.entry.BibEntry;
import org.jabref.model.search.query.SearchQuery;
import org.jabref.search.SearchBaseListener;
import org.jabref.search.SearchParser;

import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.misc.Interval;
import org.antlr.v4.runtime.tree.ParseTreeWalker;
import org.jspecify.annotations.NullMarked;

@NullMarked
public record SearchMatchExplanation(String expression, boolean matches, List<Condition> conditions) {
    public record Condition(String expression, boolean matches) {
    }

    // [impl->feat~groups.explain-search-match~1]
    public static Optional<SearchMatchExplanation> explain(SearchBackend backend, BibEntry entry, SearchQuery query) {
        String expression = query.getSearchExpression();
        if (!query.isValid() || expression.isBlank()) {
            return Optional.empty();
        }

        boolean matches = backend.isEntryMatched(entry, query);
        // A single DOI link can expand into several internal terms. Only show what the user wrote.
        if (!expression.equals(query.getNormalizedSearchExpression())) {
            return Optional.of(new SearchMatchExplanation(expression, matches, List.of()));
        }

        List<Condition> conditions = new ArrayList<>();
        ParseTreeWalker.DEFAULT.walk(new SearchBaseListener() {
            @Override
            public void enterNegatedExpression(SearchParser.NegatedExpressionContext ctx) {
                addCondition(ctx);
            }

            @Override
            public void enterComparisonExpression(SearchParser.ComparisonExpressionContext ctx) {
                addCondition(ctx);
            }

            private void addCondition(SearchParser.ExpressionContext ctx) {
                if (!isOperand(ctx)) {
                    return;
                }

                // getText() on the parse tree drops whitespace, including the space after NOT.
                Interval interval = Interval.of(ctx.getStart().getStartIndex(), ctx.getStop().getStopIndex());
                String text = ctx.getStart().getInputStream().getText(interval);
                // Parentheses keep a bare DOI inside a compound query from being normalized on its own.
                SearchQuery condition = new SearchQuery("( " + text + " )", query.getSearchFlags());
                conditions.add(new Condition(text, backend.isEntryMatched(entry, condition)));
            }
        }, query.getContext());
        return Optional.of(new SearchMatchExplanation(expression, matches, List.copyOf(conditions)));
    }

    private static boolean isOperand(SearchParser.ExpressionContext ctx) {
        // Parentheses around a single condition must not separate it from its NOT.
        ParserRuleContext parent = ctx.getParent();
        while (parent instanceof SearchParser.ParenExpressionContext
                || (parent instanceof SearchParser.ImplicitAndExpressionContext && parent.getChildCount() == 1)) {
            parent = parent.getParent();
        }
        return parent instanceof SearchParser.BinaryExpressionContext || parent instanceof SearchParser.ImplicitAndExpressionContext;
    }
}
