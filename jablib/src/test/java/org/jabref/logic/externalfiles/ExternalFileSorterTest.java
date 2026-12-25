package org.jabref.logic.externalfiles;

import org.jabref.logic.l10n.Localization;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

import static org.junit.jupiter.api.Assertions.assertEquals;

@NullMarked
@ResourceLock("Localization.lang")
class ExternalFileSorterTest {

    @Test
    void defaultSorterDisplaysGroupedByDirectory() {
        assertEquals(Localization.lang("Grouped by directory"), ExternalFileSorter.DEFAULT.getSorter());
    }
}
