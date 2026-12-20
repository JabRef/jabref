package org.jabref.gui.collab.groupchange;

import java.util.Collections;
import java.util.List;

import org.jabref.logic.bibtex.comparator.GroupMembershipDiff;
import org.jabref.model.entry.BibEntry;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

@NullMarked
@ResourceLock("Localization.lang")
class GroupMembershipSummaryTest {
    @ParameterizedTest
    @CsvSource({
            "1, 0, '1 entry removed'",
            "2, 0, '2 entries removed'",
            "0, 1, '1 entry added'",
            "0, 2, '2 entries added'",
            "1, 1, '1 entry removed, 1 entry added'",
            "2, 1, '2 entries removed, 1 entry added'",
            "1, 2, '1 entry removed, 2 entries added'"
    })
    void describesMembershipChanges(int removed, int added, String expected) {
        GroupMembershipDiff diff = new GroupMembershipDiff("AI research", 3, 3 - removed + added,
                Collections.nCopies(added, new BibEntry()), Collections.nCopies(removed, new BibEntry()), List.of(), List.of());

        assertEquals(expected, GroupMembershipSummary.difference(diff));
    }
}
