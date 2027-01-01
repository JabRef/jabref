package org.jabref.logic.bst.util;

import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BstPurifierTest {

    @ParameterizedTest
    @MethodSource("provideTestStrings")
    void purify(String expected, String toBePurified) {
        assertEquals(expected, BstPurifier.purify(toBePurified));
    }

    private static Stream<Arguments> provideTestStrings() {
        return Stream.of(
                Arguments.of("i", "i"),
                Arguments.of("0I  ", "0I~ "),
                Arguments.of("Hi Hi ", "Hi Hi "),
                Arguments.of("oe", "{\\oe}"),
                Arguments.of("Hi oeHi ", "Hi {\\oe   }Hi "),
                Arguments.of("Jonathan Meyer and Charles Louis Xavier Joseph de la Vallee Poussin", "Jonathan Meyer and Charles Louis Xavier Joseph de la Vall{\\'e}e Poussin"),
                Arguments.of("e", "{\\'e}"),
                Arguments.of("Edouard Masterly", "{\\'{E}}douard Masterly"),
                Arguments.of("Ulrich Underwood and Ned Net and Paul Pot", "Ulrich {\\\"{U}}nderwood and Ned {\\~N}et and Paul {\\={P}}ot"),
                Arguments.of("On the Origin", "On the {\\it Origin}"),
                Arguments.of("Large Text", "Large {\\Large Text}")
        );
    }
}
