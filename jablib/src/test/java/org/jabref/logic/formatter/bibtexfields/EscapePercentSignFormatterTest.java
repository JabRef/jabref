package org.jabref.logic.formatter.bibtexfields;

import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

class EscapePercentSignFormatterTest {

    private EscapePercentSignFormatter formatter;

    @BeforeEach
    void setUp() {
        formatter = new EscapePercentSignFormatter();
    }

    @ParameterizedTest
    @MethodSource
    void correctlyFormatsPercentSigns(String expected, String input) {
        assertEquals(expected, formatter.format(input));
    }

    private static Stream<Arguments> correctlyFormatsPercentSigns() {
        return Stream.of(
                Arguments.of("plain text", "plain text"),
                Arguments.of("50\\%", "50%"),
                Arguments.of("50\\% and 25\\%", "50% and 25%"),
                Arguments.of("50\\%", "50\\%"),
                Arguments.of("\\%", "%")
        );
    }
}
