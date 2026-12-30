package org.jabref.logic.git.merge.planning.util;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.jabref.logic.git.conflicts.ThreeWayEntryConflict;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.Field;

import org.jspecify.annotations.Nullable;

public final class ConflictRules {

    private ConflictRules() {
        throw new UnsupportedOperationException("Cannot instantiate a utility class");
    }

    /// Detect entry-level conflicts among base, local, and remote versions of an entry.
    ///
    /// @param base   the entry in the common ancestor
    /// @param local  the entry in the local version
    /// @param remote the entry in the remote version
    /// @return optional conflict (if detected)
    public static Optional<ThreeWayEntryConflict> detectEntryConflict(@Nullable BibEntry base,
                                                                      @Nullable BibEntry local,
                                                                      @Nullable BibEntry remote) {
        return isConflict(base, local, remote)
               ? Optional.of(new ThreeWayEntryConflict(base, local, remote))
               : Optional.empty();
    }

    private static boolean isConflict(@Nullable BibEntry base, @Nullable BibEntry local, @Nullable BibEntry remote) {
        if (base == null) {
            // Both sides added the same citation key
            return (local != null) && (remote != null) && hasConflictingFields(new BibEntry(), local, remote);
        }
        // One side deleted the entry, the other one modified it
        if (local == null) {
            return (remote != null) && fieldsChanged(base, remote);
        }
        if (remote == null) {
            return fieldsChanged(base, local);
        }
        // Both sides modified the entry
        return fieldsChanged(base, local) && fieldsChanged(base, remote) && hasConflictingFields(base, local, remote);
    }

    private static boolean fieldsChanged(BibEntry base, BibEntry changed) {
        return !base.getFieldMap().equals(changed.getFieldMap());
    }

    public static boolean hasConflictingFields(BibEntry base, BibEntry local, BibEntry remote) {
        return entryTypeChangedDifferently(base, local, remote) || !conflictingFields(base, local, remote).isEmpty();
    }

    /// @return the fields changed differently on both sides
    public static Set<Field> conflictingFields(BibEntry base, BibEntry local, BibEntry remote) {
        Set<Field> allFields = Stream.of(base, local, remote)
                                     .flatMap(entry -> entry.getFields().stream())
                                     .collect(Collectors.toSet());

        Set<Field> conflicts = new HashSet<>();
        for (Field field : allFields) {
            Optional<String> baseValue = base.getField(field);
            Optional<String> localValue = local.getField(field);
            Optional<String> remoteValue = remote.getField(field);

            // An absent value counts as a value of its own. Thus, this covers fields added or deleted on one or both sides, too.
            if (!localValue.equals(baseValue) && !remoteValue.equals(baseValue) && !localValue.equals(remoteValue)) {
                conflicts.add(field);
            }
        }

        return conflicts;
    }

    public static boolean entryTypeChangedDifferently(BibEntry base, BibEntry local, BibEntry remote) {
        boolean localChanged = !base.getType().equals(local.getType());
        boolean remoteChanged = !base.getType().equals(remote.getType());
        boolean changedToDifferentTypes = !local.getType().equals(remote.getType());

        return localChanged && remoteChanged && changedToDifferentTypes;
    }
}
