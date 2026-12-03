package org.jabref.logic.layout.format;

import java.util.stream.Stream;

import org.jabref.logic.layout.LayoutFormatter;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FirstPageTest {

    private LayoutFormatter firstPageLayoutFormatter = new FirstPage();

    @ParameterizedTest
    @MethodSource("providePages")
    void formatPages(String formattedFirstPage, String originalPages) {
        assertEquals(formattedFirstPage, firstPageLayoutFormatter.format(originalPages));
    }

    private static Stream<Arguments> providePages() {
        return Stream.of(
                Arguments.of("", ""),
                Arguments.of("", null),
                Arguments.of("345", "345"),
                Arguments.of("345-", "345-"),
                Arguments.of("345-", "\u00A0345-\u202F"),
                Arguments.of("345", " 345 "),
                Arguments.of("345", "345-350"),
                Arguments.of("345", "345--350"),
                Arguments.of("13905", "13905\u201313911"),
                Arguments.of("13905", "13905\u201413911"),
                Arguments.of("13905", "13905 \u2013 13911"),
                Arguments.of("345", " 345-350"),
                Arguments.of("345", " 345"),
                Arguments.of("", "   "),
                Arguments.of("345", "\u00A0345-350"),
                Arguments.of("345", "\u00A0 \u00A0345 \u00A0-\u00A0 350"),
                Arguments.of("345", "\u202F345-350"),
                Arguments.of("345", "pp. 345-350")
        );
    }
}
