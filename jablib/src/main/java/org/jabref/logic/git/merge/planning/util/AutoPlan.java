package org.jabref.logic.git.merge.planning.util;

import java.util.List;
import java.util.Map;

import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.Field;

import org.jspecify.annotations.Nullable;

public final class AutoPlan {
    /// Generate the safe auto-merge plan for a single citation key.
    /// Precondition: this key has passed the semantic conflict gate.
    ///
    /// Rules:
    ///
    ///  - base == null:
    ///      B0) only local added -> NO-OP (remote − base is empty)
    ///      B1) both added & no overlapping-field disagreement -> add union entry
    ///      B2) only remote added -> add remote entry
    ///  - base != null:
    ///      B3) remote deleted -> accept deletion if local kept base OR local also deleted
    ///      B4) otherwise field-level patch: (remote − base) applied where local == base
    ///
    /// Notes:
    ///
    ///  - We mutate the supplied collections (fieldPatches/newEntries/deletedEntryKeys).
    ///  - This method is side-effect free for all other state.
    public static void generateAutoPlanForKey(String key,
                                              @Nullable BibEntry baseEntry,
                                              @Nullable BibEntry localEntry,
                                              @Nullable BibEntry remoteEntry,
                                              Map<String, Map<Field, @Nullable String>> fieldPatches,
                                              List<BibEntry> newEntries,
                                              List<String> deletedEntryKeys) {

        // base == null cases:
        if (baseEntry == null) {
            if (remoteEntry == null) {
                // B0: only local added -> no-op (keep local as-is)
                return;
            }
            if (localEntry == null) {
                // B2: only remote added -> add remote entry
                newEntries.add(remoteEntry);
                return;
            }
            // B1: both added the same key -> safe union if no overlapping-field disagreement
            addPatch(key, FieldPatchComputer.compute(new BibEntry(), localEntry, remoteEntry), fieldPatches);
            return;
        }

        // base exists
        // B3: remote deletion -> accept if local kept base OR local also deleted
        if (remoteEntry == null) {
            if (localEntry == null || baseEntry.getFieldMap().equals(localEntry.getFieldMap())) {
                deletedEntryKeys.add(key);
            }
            return;
        }

        // B4: field-level patch (remote − base), only where local == base
        // If local deleted the entry, remote kept base (otherwise, it is a conflict), and the deletion stays.
        if (localEntry != null) {
            addPatch(key, FieldPatchComputer.compute(baseEntry, localEntry, remoteEntry), fieldPatches);
        }
    }

    private static void addPatch(String key, Map<Field, @Nullable String> patch, Map<String, Map<Field, @Nullable String>> fieldPatches) {
        if (!patch.isEmpty()) {
            fieldPatches.put(key, patch);
        }
    }
}
