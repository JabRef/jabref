---
parent: Requirements
---
# Groups

## Search groups must reflect entry changes with in-memory search
`req~groups.search-membership-updates~1`

Editing, adding, or removing entries updates Search group membership and the entry table filtered by a Search group.
This also applies to changes merged from a library file.

Needs: impl, utest

## Moving a search group must preserve its membership
`req~groups.search-moves.preserve-membership~1`

A move within the library tree reuses existing search membership and preserves membership updates in progress.
Counts and selections that depend on the group hierarchy are evaluated in the new location.

Needs: impl, utest

## Full search group refreshes must evaluate queries in the background
`req~groups.search-refresh.background~1`

Loading search groups or rebuilding the search index must leave the JavaFX thread free while queries run.
Publishing the results must preserve newer updates to individual entries.

Needs: impl, utest

## Union counts must use the same hierarchy rules as table filters
`req~groups.union-count.hierarchy~1`

A refining subgroup contributes its own matches when evaluated as part of a union.
When selected directly, it still intersects with its parent.

Needs: impl, utest

## Union counts must follow search subgroup membership changes
`req~groups.union-count.search-updates~1`

When an entry changes search subgroup membership, the union count includes it if any of the union's groups still match it.

Needs: impl, utest

## Saving a search group must evaluate its query once in the background
`req~groups.search-save.single-query~1`

The dialog saves the group definition, and the displayed group requests the initial membership calculation.

Needs: impl, utest

## Sorting subgroups must preserve group membership
`req~groups.sorting.preserves-membership~1`

Sorting a selected union must only change subgroup order, without refreshing sidebar counts or reevaluating table membership.

Needs: impl, utest

## Automatic keyword group must offer subgroup for entries without value
`req~groups.automatic-keyword.missing-value-subgroup~1`

An automatic group based on a keyword field (for example, `ranking`) lists one subgroup per value.
Entries that have no value in that field, or only delimiters, appear in an additional subgroup "No value", so they can be found without a manual search.
The subgroup is only shown when at least one entry has no value.

See <https://github.com/JabRef/jabref/issues/10264>.

Needs: impl, utest

## User can assign selected entries to a group using the keyboard only
`feat~groups.assign-entries-by-keyboard~1`

While the main table has the focus, a keyboard shortcut opens a dialog listing the groups that accept entries.
Typing filters the groups by their path, the arrow keys move the selection, and <kbd>Enter</kbd> assigns the selected entries to the selected group.
The dialog preselects the group used last, so that sorting entries one by one during a systematic literature review takes one shortcut and <kbd>Enter</kbd> per entry.
The assignment can be undone in one step.

Selecting a group in the groups panel is no alternative, because it filters the main table to the entries of that group.

See [#10889](https://github.com/JabRef/jabref/issues/10889).

Needs: impl, utest

## Editing an explicit group must remove obsolete explicit assignments
`req~groups.edit.remove-obsolete-explicit-assignments~1`

When an explicit group is converted to another group type, its old name is removed from the `groups` field of its entries.
This applies whether the user chooses to assign the original entries to the new group or not.
If another group has the same old name, the assignment is preserved.
Unrelated group assignments are preserved.
Cancelling the edit leaves both the group definition and its entry assignments unchanged.

Assigning entries to the replacement group follows its existing rules: explicit and word keyword groups can modify fields to retain entries;
regular expression, search, automatic, and TeX groups determine membership from their criteria.
Old keyword-group search terms are not removed from bibliographic fields when changing grouping methods.

See <https://github.com/JabRef/jabref/issues/8824#issuecomment-1169216030>.

Needs: impl, utest

## Group appearance edits must preserve entry assignments without scanning the library
`req~groups.edit.preserve-unchanged-assignments~1`

Changing a group's color, icon, or description leaves entry fields untouched when its assignment rule stays the same.

Needs: impl, utest

## Group drops must work without native object-graph deserialization
`req~groups.drag-drop.no-native-deserialization~1`

Dragging groups within JabRef must work with JavaFX's default clipboard settings for all group-drop targets:
the group tree, another library tab, and an entry's Groups editor.
All targets use the same application-local group paths; the native GROUP format only signals the drag.
A native marker without local group paths must not cause paths to be read from the native clipboard.

Rationale: JavaFX 27.0.1 disables clipboard and drag-and-drop object-graph deserialization by default
(JDK-8383252, non-public; see the [JavaFX release notes](https://docs.oracle.com/en/java/java-components/javafx/27/release-notes/)).
Custom serialized objects such as `List<String>` are returned as a `ByteBuffer`, so casting the native payload to a list causes a `ClassCastException`.
Keeping paths in the typed local dragboard avoids depending on the compatibility setting `javafx.dnd.deserializeObjectGraph=true`.
This behavior change is not limited to GTK or Linux.

See <https://github.com/JabRef/jabref/pull/18034>.

Needs: impl, utest

<!-- markdownlint-disable-file MD022 -->
