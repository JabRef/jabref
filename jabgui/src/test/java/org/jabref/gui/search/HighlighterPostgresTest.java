package org.jabref.gui.search;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.stream.Stream;

import org.jabref.logic.search.sqlbased.PostgresServer;
import org.jabref.model.util.Range;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

@NullMarked
@ResourceLock("embeddedPostgres")
class HighlighterPostgresTest {

    private static PostgresServer postgres;

    @BeforeAll
    static void startPostgres() {
        postgres = new PostgresServer();
    }

    @AfterAll
    static void stopPostgres() {
        postgres.close();
    }

    // [utest->req~entry-editor.source-tab.postgres-match-positions~1]
    @ParameterizedTest
    @MethodSource("matches")
    void findsExactMatchesInUtf16(String text, String pattern, List<Range> expected) throws SQLException {
        try (Connection connection = postgres.getConnection()) {
            assertNotNull(connection);
            assertEquals(expected, Highlighter.findPostgresMatchPositions(connection, text, pattern));
        }
    }

    /// Each case supplies the source text, the PostgreSQL regular expression, and the expected match ranges, in that order.
    /// The ranges use 1-based, inclusive UTF-16 offsets.
    private static Stream<Arguments> matches() {
        String textWithMarker = "x" + Character.toString(1) + Character.toString(2) + "alpha";
        return Stream.of(
                Arguments.of("alpha alpha", "alpha$", List.of(new Range(7, 11))),
                Arguments.of("alpha alpha beta alpha beta", "alpha(?= beta)", List.of(new Range(7, 11), new Range(18, 22))),
                // PostgreSQL counts 😀 as one character. Java needs both UTF-16 code units to highlight it.
                Arguments.of("😀", "^😀$", List.of(new Range(1, 2))),
                Arguments.of("😀 😀 alpha 😀", "😀", List.of(new Range(1, 2), new Range(4, 5), new Range(13, 14))),
                Arguments.of("😀 alpha", "alpha", List.of(new Range(4, 8))),
                Arguments.of("aA", "a", List.of(new Range(1, 1), new Range(2, 2))),
                Arguments.of("ab", "(?=a)|b", List.of(new Range(2, 2))),
                Arguments.of(textWithMarker, ".+", List.of(new Range(1, 8))),
                Arguments.of("abc", "xyz", List.of()));
    }
}
