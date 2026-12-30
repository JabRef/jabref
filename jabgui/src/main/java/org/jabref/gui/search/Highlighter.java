package org.jabref.gui.search;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.logic.search.query.SearchQueryConversion;
import org.jabref.logic.search.sqlbased.PostgresServer;
import org.jabref.model.entry.field.Field;
import org.jabref.model.search.query.SearchQuery;
import org.jabref.model.search.query.SearchQueryNode;
import org.jabref.model.util.Range;

import com.airhacks.afterburner.injection.Injector;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class Highlighter {
    private static final Logger LOGGER = LoggerFactory.getLogger(Highlighter.class);

    /// Functions defined in [org.jabref.model.search.PostgresConstants#POSTGRES_FUNCTIONS]
    private static final String REGEXP_MARK = "SELECT regexp_mark(?, ?)";
    private static final String REGEXP_POSITIONS = "SELECT * FROM regexp_positions(?, ?)";
    private static Connection connection;
    private static GuiPreferences guiPreferences;

    private Highlighter() {
        // prevent instantiation
    }

    public static String highlightHtml(String htmlText, SearchQuery searchQuery) {
        Optional<String> searchTermsPattern = buildSearchPattern(searchQuery);
        if (searchTermsPattern.isEmpty()) {
            return htmlText;
        }

        Document document = Jsoup.parse(htmlText);
        highlightTextNodes(document.body(), searchTermsPattern.get());
        return document.outerHtml();
    }

    private static void highlightTextNodes(Element element, String searchPattern) {
        for (Node node : element.childNodes()) {
            if (node instanceof TextNode textNode) {
                String highlightedText = highlightNode(textNode.text(), searchPattern);
                textNode.text("");
                textNode.after(highlightedText);
            } else if (node instanceof Element element1) {
                highlightTextNodes(element1, searchPattern);
            }
        }
    }

    private static String highlightNode(String text, String searchPattern) {
        if (shouldUsePostgresSearch()) {
            try (PreparedStatement preparedStatement = getConnection().prepareStatement(REGEXP_MARK)) {
                preparedStatement.setString(1, text);
                preparedStatement.setString(2, searchPattern);

                try (ResultSet resultSet = preparedStatement.executeQuery()) {
                    if (resultSet.next()) {
                        return resultSet.getString(1);
                    }
                }
            } catch (SQLException e) {
                LOGGER.error("Postgres could not highlight search terms, highlighting in memory instead", e);
            }
        }
        return text.replaceAll(
                "(?i)(" + searchPattern + ")",
                "<mark style=\"background: orange\">$1</mark>"
        );
    }

    public static List<Range> findMatchPositions(String text, String pattern) {
        if (shouldUsePostgresSearch()) {
            try {
                return findPostgresMatchPositions(getConnection(), text, pattern);
            } catch (SQLException e) {
                LOGGER.error("Postgres could not find match positions, searching in memory instead", e);
            }
        }
        List<Range> positions = new ArrayList<>();
        Matcher matcher = Pattern.compile(pattern, Pattern.CASE_INSENSITIVE).matcher(text);
        while (matcher.find()) {
            positions.add(new Range(matcher.start() + 1, matcher.end())); // +1 for 1-based like Postgres
        }
        return positions;
    }

    // [impl->req~entry-editor.source-tab.postgres-match-positions~1]
    static List<Range> findPostgresMatchPositions(Connection connection, String text, String pattern) throws SQLException {
        try (PreparedStatement preparedStatement = connection.prepareStatement(REGEXP_POSITIONS)) {
            preparedStatement.setString(1, text);
            preparedStatement.setString(2, pattern);

            try (ResultSet resultSet = preparedStatement.executeQuery()) {
                List<Range> positions = new ArrayList<>();
                int previousCodePointEnd = 0;
                int previousUtf16End = 0;
                while (resultSet.next()) {
                    int codePointStart = resultSet.getInt(1) - 1;
                    int codePointEnd = resultSet.getInt(2);
                    // Convert successive offsets without rescanning the text before the last match.
                    int utf16Start = text.offsetByCodePoints(previousUtf16End, codePointStart - previousCodePointEnd);
                    int utf16End = text.offsetByCodePoints(utf16Start, codePointEnd - codePointStart);
                    positions.add(new Range(utf16Start + 1, utf16End));
                    previousCodePointEnd = codePointEnd;
                    previousUtf16End = utf16End;
                }
                return positions;
            }
        }
    }

    public static Map<Optional<Field>, List<String>> groupTermsByField(SearchQuery searchQuery) {
        if (!searchQuery.isValid()) {
            return Map.of();
        }

        List<SearchQueryNode> queryNodes = getSearchQueryNodes(searchQuery);
        Map<Optional<Field>, List<String>> searchTermsMap = new HashMap<>();
        for (SearchQueryNode searchTerm : queryNodes) {
            searchTermsMap.computeIfAbsent(searchTerm.field(), _ -> new ArrayList<>()).add(searchTerm.term());
        }
        return searchTermsMap;
    }

    private static Optional<String> buildSearchPattern(SearchQuery searchQuery) {
        if (!searchQuery.isValid()) {
            return Optional.empty();
        }

        List<String> terms = getSearchQueryNodes(searchQuery).stream()
                                                             .map(SearchQueryNode::term)
                                                             .toList();
        return buildSearchPattern(terms);
    }

    private static List<SearchQueryNode> getSearchQueryNodes(SearchQuery searchQuery) {
        return searchQuery.isValid() ? SearchQueryConversion.extractSearchTerms(searchQuery) : List.of();
    }

    public static Optional<String> buildSearchPattern(List<String> terms) {
        return terms.isEmpty() ? Optional.empty() : Optional.of(String.join("|", terms));
    }

    private static Connection getConnection() throws SQLException {
        if (connection == null) {
            connection = Injector.instantiateModelOrService(PostgresServer.class).getConnection();
        }
        return connection;
    }

    /// Also returns `false` if Postgres is enabled, but could not be started. The search then runs in memory, too.
    public static boolean shouldUsePostgresSearch() {
        if (guiPreferences == null) {
            guiPreferences = Injector.instantiateModelOrService(GuiPreferences.class);
        }
        return guiPreferences.getSearchPreferences().shouldUsePostgresSearch()
                && Injector.instantiateModelOrService(PostgresServer.class).isRunning();
    }
}
