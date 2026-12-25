package org.jabref.gui;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import org.jabref.model.entry.BibEntry;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/// Manages the chronological navigation history of viewed entry selections using two stacks.
/// Deleted entries remain in the stacks and are skipped during traversal so undoing a deletion
/// restores their position in history.
@NullMarked
public class NavigationHistory {

    /// Immutable snapshot of a selection group and the anchor entry that was last added to it.
    public record SelectionState(List<BibEntry> entries, BibEntry anchorEntry) {
        public SelectionState {
            entries = List.copyOf(entries);
        }

        public static SelectionState of(BibEntry entry) {
            return new SelectionState(List.of(entry), entry);
        }
    }

    private final List<SelectionState> previousSelections = new ArrayList<>();
    private final List<SelectionState> nextSelections = new ArrayList<>();
    private final Predicate<BibEntry> isEntryPresent;
    private @Nullable SelectionState currentSelection;

    public NavigationHistory() {
        this(_ -> true);
    }

    /// @param isEntryPresent returns whether the given entry currently exists in the backing library.
    public NavigationHistory(Predicate<BibEntry> isEntryPresent) {
        this.isEntryPresent = isEntryPresent;
    }

    /// Records a single selected entry in history.
    public void add(BibEntry entry) {
        add(List.of(entry), entry);
    }

    /// Records a selection group and its anchor entry in history.
    /// Incremental additions to (or single removals from a multi-entry) current group update it in place;
    /// replacing the selection pushes the previous group onto the back stack and clears the forward stack.
    public void add(List<BibEntry> entries, BibEntry anchorEntry) {
        List<BibEntry> distinctEntries = distinctById(entries);
        if (distinctEntries.isEmpty()) {
            return;
        }

        BibEntry effectiveAnchor = containsEntryWithId(distinctEntries, anchorEntry.getId())
                ? anchorEntry
                : distinctEntries.getLast();

        if (currentSelection == null) {
            nextSelections.clear();
            currentSelection = new SelectionState(distinctEntries, effectiveAnchor);
            return;
        }

        Set<String> currentIds = entryIds(currentSelection.entries());
        Set<String> newIds = entryIds(distinctEntries);
        if (currentIds.equals(newIds)) {
            return;
        }

        // A new user selection invalidates the forward stack.
        nextSelections.clear();

        if (isModifyingCurrentGroup(currentIds, newIds)) {
            boolean previousAnchorStillSelected = newIds.contains(currentSelection.anchorEntry().getId());
            boolean shrunk = newIds.size() < currentIds.size();
            BibEntry updatedAnchor = (shrunk && previousAnchorStillSelected)
                    ? currentSelection.anchorEntry()
                    : effectiveAnchor;
            currentSelection = new SelectionState(distinctEntries, updatedAnchor);
        } else {
            previousSelections.add(currentSelection);
            currentSelection = new SelectionState(distinctEntries, effectiveAnchor);
        }
    }

    /// Moves back to the most recent selection containing at least one entry still present in the library.
    /// Skipped selections remain on the forward stack so an undo makes them reachable again.
    public Optional<SelectionState> back() {
        if (!canGoBack()) {
            return Optional.empty();
        }

        Set<String> currentIds = resolveCurrentIds();
        if (currentSelection != null) {
            nextSelections.add(currentSelection);
        }

        while (!previousSelections.isEmpty()) {
            SelectionState candidate = previousSelections.removeLast();
            Optional<SelectionState> resolved = resolveAvailableState(candidate)
                    .filter(state -> !entryIds(state.entries()).equals(currentIds));
            if (resolved.isPresent()) {
                currentSelection = candidate;
                return resolved;
            }
            nextSelections.add(candidate);
        }

        return Optional.empty();
    }

    /// Moves forward to the next selection containing at least one entry still present in the library.
    /// Skipped selections remain on the back stack so an undo makes them reachable again.
    public Optional<SelectionState> forward() {
        if (!canGoForward()) {
            return Optional.empty();
        }

        Set<String> currentIds = resolveCurrentIds();
        if (currentSelection != null) {
            previousSelections.add(currentSelection);
        }

        while (!nextSelections.isEmpty()) {
            SelectionState candidate = nextSelections.removeLast();
            Optional<SelectionState> resolved = resolveAvailableState(candidate)
                    .filter(state -> !entryIds(state.entries()).equals(currentIds));
            if (resolved.isPresent()) {
                currentSelection = candidate;
                return resolved;
            }
            previousSelections.add(candidate);
        }

        return Optional.empty();
    }

    public boolean canGoBack() {
        return hasAvailableDistinctSelection(previousSelections);
    }

    public boolean canGoForward() {
        return hasAvailableDistinctSelection(nextSelections);
    }

    private boolean hasAvailableDistinctSelection(List<SelectionState> stack) {
        Set<String> currentIds = resolveCurrentIds();
        return stack.stream()
                    .map(this::resolveAvailableState)
                    .flatMap(Optional::stream)
                    .anyMatch(state -> !entryIds(state.entries()).equals(currentIds));
    }

    private Set<String> resolveCurrentIds() {
        if (currentSelection == null) {
            return Set.of();
        }
        return resolveAvailableState(currentSelection)
                .map(state -> entryIds(state.entries()))
                .orElseGet(Set::of);
    }

    private Optional<SelectionState> resolveAvailableState(SelectionState selection) {
        List<BibEntry> availableEntries = selection.entries().stream()
                                                   .filter(isEntryPresent)
                                                   .toList();
        if (availableEntries.isEmpty()) {
            return Optional.empty();
        }

        BibEntry anchor = containsEntryWithId(availableEntries, selection.anchorEntry().getId())
                ? selection.anchorEntry()
                : availableEntries.getLast();
        return Optional.of(new SelectionState(availableEntries, anchor));
    }

    private static boolean isModifyingCurrentGroup(Set<String> currentIds, Set<String> newIds) {
        boolean allCurrentRetained = newIds.containsAll(currentIds);
        if (allCurrentRetained) {
            return true;
        }
        boolean singleEntryDeselected = currentIds.containsAll(newIds)
                && (currentIds.size() - newIds.size() == 1)
                && (newIds.size() > 1);
        return singleEntryDeselected;
    }

    private static List<BibEntry> distinctById(List<BibEntry> entries) {
        Set<String> seenIds = new HashSet<>();
        List<BibEntry> result = new ArrayList<>();
        for (BibEntry entry : entries) {
            if (seenIds.add(entry.getId())) {
                result.add(entry);
            }
        }
        return result;
    }

    private static Set<String> entryIds(List<BibEntry> entries) {
        return entries.stream().map(BibEntry::getId).collect(Collectors.toSet());
    }

    private static boolean containsEntryWithId(List<BibEntry> entries, String id) {
        return entries.stream().anyMatch(entry -> entry.getId().equals(id));
    }
}
