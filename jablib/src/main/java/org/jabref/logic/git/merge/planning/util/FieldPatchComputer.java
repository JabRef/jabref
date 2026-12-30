package org.jabref.logic.git.merge.planning.util;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Stream;

import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.Field;

import org.jspecify.annotations.Nullable;

import static org.jabref.logic.git.merge.planning.util.MergeFieldUtil.isMetaField;

public final class FieldPatchComputer {
    /// Compares base and remote and constructs a patch at the field level. null == the field is deleted.
    ///
    /// - Apply remote change when local kept base value (including deletions: null);
    /// - If both sides changed to the same value, no patch needed;
    /// - Fallback: if a divergence is still observed, do not override local; skip this field,
    ///
    /// @param base   base version
    /// @param local  local version
    /// @param remote remote version
    /// @return A map from field to new value
    public static Map<Field, @Nullable String> compute(BibEntry base, BibEntry local, BibEntry remote) {
        return compute(base, local, remote, field -> !isMetaField(field));
    }

    /// Computes a field patch for a local library file, where underscore-prefixed fields can hold user data.
    public static Map<Field, @Nullable String> computeAllFields(BibEntry base, BibEntry local, BibEntry remote) {
        return compute(base, local, remote, _ -> true);
    }

    private static Map<Field, @Nullable String> compute(BibEntry base, BibEntry local, BibEntry remote, Predicate<Field> includeField) {
        Map<Field, @Nullable String> patch = new LinkedHashMap<>();

        Stream.concat(base.getFields().stream(), remote.getFields().stream())
              .distinct()
              .filter(includeField)
              .forEach(field -> {
                  Optional<String> baseValue = base.getField(field);
                  Optional<String> remoteValue = remote.getField(field);
                  Optional<String> localValue = local.getField(field);

                  if (!remoteValue.equals(baseValue) && localValue.equals(baseValue)) {
                      patch.put(field, remoteValue.orElse(null));
                  }
              });
        return patch;
    }
}
