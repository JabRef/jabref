package org.jabref.logic.layout.format;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

@NullMarked
class Iso690FormatDateTest {

    private final Iso690FormatDate formatter = new Iso690FormatDate();

    @Test
    void formatYearOnly() {
        assertEquals("2020", formatter.format("2020"));
    }

    @Test
    void formatMonthAndYearWithDeSeparator() {
        assertEquals("2020-diciembre", formatter.format("diciembre de 2020"));
    }

    @Test
    void formatDayMonthYearWithDeSeparator() {
        assertEquals("2020-diciembre-15", formatter.format("15 de diciembre de 2020"));
    }

    @Test
    void formatDoesNotSplitSubstringDe() {
        assertEquals("15 december 2020", formatter.format("15 december 2020"));
    }

    @Test
    void formatPreservesInputWithMoreThanThreeParts() {
        assertEquals("1 de 2 de 3 de 4", formatter.format("1 de 2 de 3 de 4"));
    }
}
