package org.jabref.gui;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.jabref.gui.NavigationHistory.SelectionState;
import org.jabref.model.entry.BibEntry;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@NullMarked
class NavigationHistoryTest {

    @Test
    void backSkipsDeletedEntry() {
        Set<String> presentIds = new HashSet<>();
        NavigationHistory history = new NavigationHistory(entry -> presentIds.contains(entry.getId()));
        BibEntry tokede = new BibEntry().withCitationKey("Tokede_2011");
        BibEntry hooper = new BibEntry().withCitationKey("Hooper_2012");
        BibEntry richard = new BibEntry().withCitationKey("Richard_2017");
        presentIds.addAll(Set.of(tokede.getId(), hooper.getId(), richard.getId()));

        history.add(tokede);
        history.add(hooper);
        history.add(richard);
        history.add(hooper); // right-click on Hooper selects it again
        presentIds.remove(hooper.getId());

        assertEquals(Optional.of(SelectionState.of(richard)), history.back());
        assertEquals(Optional.of(SelectionState.of(tokede)), history.back());
    }

    @Test
    void forwardSkipsDeletedEntry() {
        Set<String> presentIds = new HashSet<>();
        NavigationHistory history = new NavigationHistory(entry -> presentIds.contains(entry.getId()));
        BibEntry first = new BibEntry().withCitationKey("First");
        BibEntry second = new BibEntry().withCitationKey("Second");
        BibEntry third = new BibEntry().withCitationKey("Third");
        presentIds.addAll(Set.of(first.getId(), second.getId(), third.getId()));

        history.add(first);
        history.add(second);
        history.add(third);
        history.back();
        history.back();
        presentIds.remove(second.getId());

        assertEquals(Optional.of(SelectionState.of(third)), history.forward());
    }

    @Test
    void backAndForwardSkipsMultipleDeletedEntries() {
        Set<String> presentIds = new HashSet<>();
        NavigationHistory history = new NavigationHistory(entry -> presentIds.contains(entry.getId()));
        BibEntry first = new BibEntry().withCitationKey("First");
        BibEntry second = new BibEntry().withCitationKey("Second");
        BibEntry third = new BibEntry().withCitationKey("Third");
        BibEntry fourth = new BibEntry().withCitationKey("Fourth");
        BibEntry fifth = new BibEntry().withCitationKey("Fifth");
        presentIds.addAll(Set.of(first.getId(), second.getId(), third.getId(), fourth.getId(), fifth.getId()));

        history.add(first);
        history.add(second);
        history.add(third);
        history.add(fourth);
        history.add(fifth);
        history.back();
        history.back();
        // current: Third, back: First and Second, forward: Fourth and Fifth
        presentIds.remove(second.getId());
        presentIds.remove(fourth.getId());

        assertEquals(Optional.of(SelectionState.of(first)), history.back());
        assertEquals(Optional.of(SelectionState.of(third)), history.forward());
        assertEquals(Optional.of(SelectionState.of(fifth)), history.forward());
    }

    @Test
    void undoRestoresDeletedEntryInForwardHistory() {
        Set<String> presentIds = new HashSet<>();
        NavigationHistory history = new NavigationHistory(entry -> presentIds.contains(entry.getId()));
        BibEntry first = new BibEntry().withCitationKey("First");
        BibEntry second = new BibEntry().withCitationKey("Second");
        BibEntry third = new BibEntry().withCitationKey("Third");
        presentIds.addAll(Set.of(first.getId(), second.getId(), third.getId()));

        history.add(first);
        history.add(second);
        history.add(third);
        presentIds.remove(second.getId());

        assertEquals(Optional.of(SelectionState.of(first)), history.back());
        presentIds.add(second.getId());
        assertEquals(Optional.of(SelectionState.of(second)), history.forward());
        assertEquals(Optional.of(SelectionState.of(third)), history.forward());
    }

    @Test
    void canGoBackAndForwardReflectAvailableEntries() {
        Set<String> presentIds = new HashSet<>();
        NavigationHistory history = new NavigationHistory(entry -> presentIds.contains(entry.getId()));
        BibEntry first = new BibEntry().withCitationKey("First");
        BibEntry second = new BibEntry().withCitationKey("Second");
        presentIds.addAll(Set.of(first.getId(), second.getId()));

        history.add(first);
        history.add(second);
        assertTrue(history.canGoBack());

        presentIds.remove(first.getId());
        assertFalse(history.canGoBack());
        assertEquals(Optional.empty(), history.back());

        presentIds.add(first.getId());
        assertTrue(history.canGoBack());
        assertEquals(Optional.of(SelectionState.of(first)), history.back());
        assertTrue(history.canGoForward());

        presentIds.remove(second.getId());
        assertFalse(history.canGoForward());
        assertEquals(Optional.empty(), history.forward());
    }

    @Test
    void multiSelectionGroupRestoredWithAnchorEntry() {
        NavigationHistory history = new NavigationHistory();
        BibEntry first = new BibEntry().withCitationKey("First");
        BibEntry second = new BibEntry().withCitationKey("Second");
        BibEntry third = new BibEntry().withCitationKey("Third");
        BibEntry fourth = new BibEntry().withCitationKey("Fourth");

        history.add(first);
        history.add(List.of(first, second), second);
        history.add(List.of(first, second, third), third);
        // normal click on a different entry ends the multi-selection group
        history.add(fourth);

        assertEquals(Optional.of(new SelectionState(List.of(first, second, third), third)), history.back());
        assertEquals(Optional.of(SelectionState.of(fourth)), history.forward());
    }

    @Test
    void deselectingOneEntryFromGroupUpdatesCurrentGroupAndPreservesAnchor() {
        NavigationHistory history = new NavigationHistory();
        BibEntry first = new BibEntry().withCitationKey("First");
        BibEntry second = new BibEntry().withCitationKey("Second");
        BibEntry third = new BibEntry().withCitationKey("Third");
        BibEntry fourth = new BibEntry().withCitationKey("Fourth");

        history.add(first);
        history.add(List.of(first, second), second);
        history.add(List.of(first, second, third), third);
        history.add(List.of(first, third), second);
        history.add(fourth);

        assertEquals(Optional.of(new SelectionState(List.of(first, third), third)), history.back());
        assertFalse(history.canGoBack());
    }

    @Test
    void singleClickInsideMultiSelectionStartsNewHistoryStep() {
        NavigationHistory history = new NavigationHistory();
        BibEntry first = new BibEntry().withCitationKey("First");
        BibEntry second = new BibEntry().withCitationKey("Second");
        BibEntry third = new BibEntry().withCitationKey("Third");

        history.add(first);
        history.add(List.of(first, second), second);
        history.add(List.of(first, second, third), third);
        history.add(first);

        assertEquals(Optional.of(new SelectionState(List.of(first, second, third), third)), history.back());
        assertEquals(Optional.of(SelectionState.of(first)), history.forward());
    }

    @Test
    void deletingAnchorFromGroupFallsBackAndUndoRestoresFullGroup() {
        Set<String> presentIds = new HashSet<>();
        NavigationHistory history = new NavigationHistory(entry -> presentIds.contains(entry.getId()));
        BibEntry first = new BibEntry().withCitationKey("First");
        BibEntry second = new BibEntry().withCitationKey("Second");
        BibEntry third = new BibEntry().withCitationKey("Third");
        BibEntry fourth = new BibEntry().withCitationKey("Fourth");
        presentIds.addAll(Set.of(first.getId(), second.getId(), third.getId(), fourth.getId()));

        history.add(first);
        history.add(List.of(first, second), second);
        history.add(List.of(first, second, third), third);
        history.add(fourth);

        presentIds.remove(third.getId());
        assertEquals(Optional.of(new SelectionState(List.of(first, second), second)), history.back());

        history.forward();
        presentIds.add(third.getId());
        assertEquals(Optional.of(new SelectionState(List.of(first, second, third), third)), history.back());
    }

    @Test
    void multiSelectionWithIdenticalContentEntriesKeepsAllEntriesById() {
        NavigationHistory history = new NavigationHistory();
        BibEntry first = new BibEntry();
        BibEntry second = new BibEntry();
        BibEntry third = new BibEntry();
        BibEntry fourth = new BibEntry();

        history.add(first);
        history.add(List.of(first, second), second);
        history.add(List.of(first, second, third), third);
        history.add(fourth);

        SelectionState restored = history.back().orElseThrow();
        assertEquals(3, restored.entries().size());
        assertEquals(List.of(first.getId(), second.getId(), third.getId()),
                restored.entries().stream().map(BibEntry::getId).toList());
        assertEquals(third.getId(), restored.anchorEntry().getId());
    }

    @Test
    void deletingEntryAndReSelectingPreviousDisablesNoOpBackUntilUndo() {
        Set<String> presentIds = new HashSet<>();
        NavigationHistory history = new NavigationHistory(entry -> presentIds.contains(entry.getId()));
        BibEntry first = new BibEntry().withCitationKey("First");
        BibEntry second = new BibEntry().withCitationKey("Second");
        presentIds.addAll(Set.of(first.getId(), second.getId()));

        history.add(first);
        history.add(second);
        presentIds.remove(second.getId());
        // TableView shifts selection to the remaining entry after deletion.
        history.add(first);

        assertFalse(history.canGoBack());
        assertFalse(history.canGoForward());

        presentIds.add(second.getId());
        assertTrue(history.canGoBack());
        assertEquals(Optional.of(SelectionState.of(second)), history.back());
    }
}
