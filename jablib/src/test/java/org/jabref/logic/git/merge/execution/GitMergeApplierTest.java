package org.jabref.logic.git.merge.execution;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import org.jabref.logic.git.model.MergePlan;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.database.event.EntriesRemovedEvent;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.StandardField;

import com.google.common.eventbus.Subscribe;
import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

@NullMarked
class GitMergeApplierTest {
    @NullMarked
    private static class RemovalListener {
        private final List<List<BibEntry>> removedBatches = new ArrayList<>();

        @Subscribe
        public void entriesRemoved(EntriesRemovedEvent event) {
            removedBatches.add(List.copyOf(event.getBibEntries()));
        }
    }

    @Test
    void deletesEntriesInOneBatchInRequestedOrder() {
        List<BibEntry> entries = IntStream.range(0, 1000)
                                          .mapToObj(index -> new BibEntry().withCitationKey("Entry" + index))
                                          .toList();
        BibDatabase database = new BibDatabase(entries);
        RemovalListener listener = new RemovalListener();
        database.registerListener(listener);
        List<BibEntry> deleted = entries.subList(500, 1000).reversed();
        List<String> deletedKeys = deleted.stream().map(entry -> entry.getCitationKey().orElseThrow()).toList();

        GitMergeApplier.applyAutoPlan(new BibDatabaseContext(database), new MergePlan(Map.of(), List.of(), deletedKeys));

        assertEquals(entries.subList(0, 500), database.getEntries());
        assertEquals(List.of(deleted), listener.removedBatches);
    }

    @Test
    void missingDeletionKeysLeaveTheDatabaseUnchanged() {
        BibEntry entry = new BibEntry().withCitationKey("Retained");
        BibDatabase database = new BibDatabase(List.of(entry));
        RemovalListener listener = new RemovalListener();
        database.registerListener(listener);

        GitMergeApplier.applyAutoPlan(new BibDatabaseContext(database), new MergePlan(Map.of(), List.of(), List.of("Missing")));

        assertEquals(List.of(entry), database.getEntries());
        assertEquals(List.of(), listener.removedBatches);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3})
    void repeatedDeletionKeysRemoveSuccessiveMatchingEntries(int requestedCount) {
        BibEntry first = new BibEntry().withCitationKey("Duplicate").withField(StandardField.TITLE, "First");
        BibEntry second = new BibEntry().withCitationKey("Duplicate").withField(StandardField.TITLE, "Second");
        BibEntry retained = new BibEntry().withCitationKey("Retained");
        List<BibEntry> duplicates = List.of(first, second);
        BibDatabase database = new BibDatabase(List.of(first, second, retained));
        RemovalListener listener = new RemovalListener();
        database.registerListener(listener);
        List<String> deletedKeys = IntStream.range(0, requestedCount).mapToObj(_ -> "Duplicate").toList();

        GitMergeApplier.applyAutoPlan(new BibDatabaseContext(database), new MergePlan(Map.of(), List.of(), deletedKeys));

        List<BibEntry> expectedRemaining = new ArrayList<>(duplicates.subList(Math.min(requestedCount, 2), 2));
        expectedRemaining.add(retained);
        assertEquals(expectedRemaining, database.getEntries());
        assertEquals(List.of(duplicates.subList(0, Math.min(requestedCount, 2))), listener.removedBatches);
    }
}
