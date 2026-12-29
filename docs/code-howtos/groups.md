---
parent: Code Howtos
---
# Groups

Diagram showing aspects of groups: [Groups.uml](https://github.com/JabRef/jabref/tree/3b3716b1e05a0d3273c886e102a8efe5e96472e0/docs/Groups.uml).

## Search group membership

A move within the displayed tree transfers the existing view model to its new parent.
The membership cache and in-flight entry updates move with it.
The source and destination ancestors update their hierarchy-dependent counts, and moved intersection groups recalculate against their new ancestors.

Initial and index-rebuild queries execute in the background.
The dialog saves the search definition and lets the displayed group start the query.
The JavaFX callback applies the result together with any newer per-entry updates before refreshing the group.
Entry-level membership changes update the affected union ancestors.
When counting a union, a refining subgroup contributes its own matches, as it does in the table filter.
Subgroup sorting emits a permutation at each changed level, preserving existing group view models and their membership.

## Editing grouping methods

Changing an explicit group to any other grouping method removes its old name from the entries' `groups` fields.
The old assignment is preserved if another group has the same name.
Other group assignments are preserved.

Cleanup is independent of the choice to assign the original entries to the replacement group:

- **Assign** adds the entries when the replacement supports assignment, potentially changing its target field.
- **Do not assign** changes the group definition and removes obsolete explicit assignments without adding entries to the replacement.
- **Cancel** leaves the group definition and entry assignments unchanged.

Word keyword groups support assignment by adding the required search term to their configured field.
Regular expression, search, automatic, and TeX groups derive membership from their criteria and cannot force entries to match.
Converting a keyword group preserves its old search terms in bibliographic fields, such as `keywords` or `author`.

For example, converting explicit group `1` into a word keyword group searching `groups` for `2`, then choosing **Assign**,
changes `groups = {1}` to `groups = {2}` when the original group name is unique.
Both entry-field changes and the group definition are recorded in one undo step.
