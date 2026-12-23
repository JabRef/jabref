package org.jabref.gui.maintable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import javafx.application.Platform;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleListProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleSetProperty;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.collections.FXCollections;

import org.jabref.gui.groups.GroupViewMode;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.testutils.JavaFxTest;
import org.jabref.logic.search.SearchContext;
import org.jabref.logic.util.CurrentThreadTaskExecutor;
import org.jabref.logic.util.OptionalObjectProperty;
import org.jabref.model.database.BibDatabase;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.OrFields;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.types.StandardEntryType;
import org.jabref.model.search.SearchDisplayMode;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Answers.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/// Profiles resolved year bindings for 100,000 entries. Run explicitly with `-PcrossrefProfile`.
@NullMarked
@EnabledIfSystemProperty(named = "crossrefProfile", matches = "true")
class MainTableCrossrefPerformanceTest extends JavaFxTest {
    private static final int ENTRY_COUNT = 100_000;
    private static final int SAMPLES = 20;
    private static final int WARMUP = 3;

    @ParameterizedTest
    @ValueSource(ints = {10_000, 1})
    void profilesInheritedUpdates(int parentCount) {
        System.out.printf("crossref-profile preparing entries=%d parents=%d java=%s os=%s arch=%s processors=%d maxHeapMiB=%d%n",
                ENTRY_COUNT, parentCount, Runtime.version(), System.getProperty("os.name"), System.getProperty("os.arch"),
                Runtime.getRuntime().availableProcessors(), Runtime.getRuntime().maxMemory() / (1024 * 1024));
        CompletableFuture<Fixture> ready = new CompletableFuture<>();
        long setupStarted = System.nanoTime();
        interact(() -> ready.complete(createFixture(parentCount)));
        Fixture fixture = ready.join();
        awaitEvents();
        System.out.printf(Locale.ROOT, "crossref-profile setupMs=%.3f%n", (System.nanoTime() - setupStarted) / 1_000_000.0);

        try {
            for (int edits : List.of(1, 100)) {
                for (int i = 0; i < WARMUP; i++) {
                    measureUpdate(fixture, edits);
                }
                long[] durations = new long[SAMPLES];
                for (int i = 0; i < SAMPLES; i++) {
                    durations[i] = measureUpdate(fixture, edits);
                }
                Arrays.sort(durations);
                double median = (durations[SAMPLES / 2 - 1] + durations[SAMPLES / 2]) / 2.0;
                System.out.printf(Locale.ROOT,
                        "crossref-profile entries=%d parents=%d children=%d affected=%d edits=%d samples=%d medianMs=%.3f p95Ms=%.3f maxMs=%.3f%n",
                        ENTRY_COUNT, parentCount, ENTRY_COUNT - parentCount, fixture.affectedYears().size(), edits, SAMPLES,
                        median / 1_000_000.0, durations[(int) Math.ceil(SAMPLES * 0.95) - 1] / 1_000_000.0,
                        durations[SAMPLES - 1] / 1_000_000.0);
            }
        } finally {
            interact(fixture.table()::unbind);
        }
    }

    private Fixture createFixture(int parentCount) {
        List<BibEntry> entries = new ArrayList<>(ENTRY_COUNT);
        int editedParentIndex = parentCount - 1;
        for (int i = 0; i < editedParentIndex; i++) {
            entries.add(new BibEntry(StandardEntryType.Book)
                    .withCitationKey("parent" + i)
                    .withField(StandardField.YEAR, "2020"));
        }
        if (parentCount == 1) {
            // Keep the shared parent first in the dense workload.
            entries.add(new BibEntry(StandardEntryType.Book)
                    .withCitationKey("parent0")
                    .withField(StandardField.YEAR, "2020"));
        }
        int firstChildIndex = entries.size();
        for (int i = 0; i < ENTRY_COUNT - parentCount; i++) {
            entries.add(new BibEntry(StandardEntryType.InBook)
                    .withCitationKey("child" + i)
                    .withField(StandardField.CROSSREF, "parent" + i % parentCount));
        }
        if (parentCount > 1) {
            BibEntry editedParent = new BibEntry(StandardEntryType.Book)
                    .withCitationKey("parent" + editedParentIndex)
                    .withField(StandardField.YEAR, "2020");
            entries.add(editedParent);
        }
        BibDatabase database = new BibDatabase(entries);
        assertEquals(ENTRY_COUNT, database.getEntryCount());
        int parentIndex = parentCount == 1 ? 0 : ENTRY_COUNT - 1;
        BibEntry editedParent = entries.get(parentIndex);
        assertEquals(parentIndex, database.indexOf(editedParent));

        GuiPreferences preferences = mock(GuiPreferences.class, RETURNS_DEEP_STUBS);
        var groupsPreferences = preferences.getGroupsPreferences();
        doReturn(EnumSet.of(GroupViewMode.INTERSECTION, GroupViewMode.FILTER)).when(groupsPreferences).getGroupViewMode();
        when(preferences.getGroupsPreferences().groupViewModeProperty()).thenReturn(
                new SimpleSetProperty<>(FXCollections.observableSet(GroupViewMode.INTERSECTION, GroupViewMode.FILTER)));
        when(preferences.getSearchPreferences().getSearchDisplayMode()).thenReturn(SearchDisplayMode.FILTER);
        when(preferences.getSearchPreferences().searchDisplayModeProperty()).thenReturn(new SimpleObjectProperty<>(SearchDisplayMode.FILTER));
        when(preferences.getNameDisplayPreferences().getDisplayStyle()).thenReturn(NameDisplayPreferences.DisplayStyle.NATBIB);
        when(preferences.getNameDisplayPreferences().getAbbreviationStyle()).thenReturn(NameDisplayPreferences.AbbreviationStyle.FULL);

        MainTableDataModel table = new MainTableDataModel(
                new BibDatabaseContext(database), preferences, new CurrentThreadTaskExecutor(), mock(SearchContext.class),
                new SimpleListProperty<>(FXCollections.observableArrayList()),
                OptionalObjectProperty.empty(), new SimpleIntegerProperty());
        AtomicInteger changes = new AtomicInteger();
        ChangeListener<String> listener = (_, _, _) -> changes.incrementAndGet();
        List<ObservableValue<String>> affectedYears = new ArrayList<>();
        for (int i = 0; i < ENTRY_COUNT - parentCount; i++) {
            ObservableValue<String> year = table.getViewModelByIndex(firstChildIndex + i).orElseThrow().getFields(new OrFields(StandardField.YEAR));
            assertEquals("2020", year.getValue());
            // Eager listeners exercise recomputation as well as invalidation, even for off-screen rows.
            year.addListener(listener);
            if (i % parentCount == editedParentIndex) {
                affectedYears.add(year);
            }
        }
        return new Fixture(table, editedParent, affectedYears, changes, new AtomicInteger(2020));
    }

    private long measureUpdate(Fixture fixture, int edits) {
        AtomicLong elapsed = new AtomicLong();
        interact(() -> {
            fixture.changes().set(0);
            long started = System.nanoTime();
            for (int i = 0; i < edits; i++) {
                fixture.parent().setField(StandardField.YEAR, Integer.toString(fixture.year().incrementAndGet()));
            }
            // Invalidation can queue a second callback to publish row changes.
            Platform.runLater(() -> Platform.runLater(() -> elapsed.set(System.nanoTime() - started)));
        });
        awaitEvents();
        interact(() -> {
            assertTrue(elapsed.get() > 0);
            assertEquals(fixture.affectedYears().size(), fixture.changes().get());
            String expected = Integer.toString(fixture.year().get());
            fixture.affectedYears().forEach(year -> assertEquals(expected, year.getValue()));
        });
        return elapsed.get();
    }

    @NullMarked
    private record Fixture(MainTableDataModel table,
                           BibEntry parent,
                           List<ObservableValue<String>> affectedYears,
                           AtomicInteger changes,
                           AtomicInteger year) {
    }
}
