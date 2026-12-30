package org.jabref.logic.git.model;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.Field;

import org.jspecify.annotations.Nullable;

/// A data structure representing the result of semantic diffing between base and remote entries.
///
/// The idea is: library A and then this patch leads to library B (if this patch is calculated between A and B)
/// This is a bit different from [org.jabref.logic.bibtex.comparator.BibEntryDiff], which "just" contains two entries on any field diff, but leaves "computation" on the caller.
/// Thus, the data structure is different, because here, only the patches are contained, not any source or target.
/// "patch" in the sense of "commands" to be applied to the source to get the target
///
/// @param fieldPatches contains field-level modifications per citation key. citationKey -> field -> newValue (null = delete)
/// @param newEntries   entries present in remote but not in base/local
public record MergePlan(
        Map<String, Map<Field, @Nullable String>> fieldPatches,
        List<BibEntry> newEntries,
        List<String> deletedEntryKeys
) {
    public static MergePlan empty() {
        return new MergePlan(Map.of(), List.of(), List.of());
    }

    public boolean isEmpty() {
        return fieldPatches.isEmpty() && newEntries.isEmpty() && deletedEntryKeys.isEmpty();
    }

    /// This plan without the entries of the given citation keys, which are then left as they are.
    public MergePlan without(Set<String> citationKeys) {
        Map<String, Map<Field, @Nullable String>> remainingPatches = new LinkedHashMap<>(fieldPatches);
        remainingPatches.keySet().removeAll(citationKeys);
        return new MergePlan(
                remainingPatches,
                newEntries.stream().filter(entry -> entry.getCitationKey().filter(citationKeys::contains).isEmpty()).toList(),
                deletedEntryKeys.stream().filter(key -> !citationKeys.contains(key)).toList());
    }
}
