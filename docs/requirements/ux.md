---
parent: Requirements
---
# UX

This page collects general UX requirements.

## Inactive actions must be displayed as disabled rather than hidden
`req~ux.disabled-vs-hidden~1`

When there is functionality generally available but cannot be executed at the present time, it is shown as disabled.

Example: Button to open a link. If there is no link, the button should be shown but not enabled.

Needs: impl

## Confirmation dialogs must label confirm button with action name
`req~ui.dialogs.confirmation.naming~1`

In confirmation dialogs, the confirm button must be labeled with the specific action name (e.g., "Download full text documents") rather than a generic label such as "OK" or "Yes".

Rationale: Action-specific labels eliminate ambiguity about the consequence of the button press and reduce the risk of accidental confirmation.

Needs: impl

## Merge entries dialog must close automatically when single source remains
`req~ux.auto-close.merge-entries~1`

The merge entries dialog collects and merges data from multiple sources.
In case there is only one source, it should not be shown.
Since some data fetchers take time, we need to open the dialog and wait until all sources are available.
[As soon as only one source is available, the dialog should be closed to speed up the user's workflow](https://github.com/JabRef/jabref/issues/13262).

Needs: impl

## Main table must maintain focus when switching tabs or adding libraries
`req~maintable.focus~1`

The main table maintains focus when adding a new library or switching between library tabs.

Rationale: Retaining focus enables immediate keyboard interaction (such as Ctrl+V paste shortcuts) without requiring the user to click with the mouse first.

Needs: impl

## Main table column headers must display user-friendly titles
`req~maintable.column-headers.user-friendly~1`

Column headers of the main table show readable names, not raw BibTeX field names.
JabRef-internal fields such as the entry type and the citation key are shown as "Entry Type" and "Citation Key".
Headers use Title Case, as an exception to the sentence-case rule for UI text, so they read like the other headers ("Author/Editor").

Needs: impl

## Main table must update inherited values when cross-referenced entries change
`req~maintable.crossref.updates~1`

Updates include parent field changes and a previously missing parent becoming available.
Changing a child's `crossref` must make subsequent updates follow its new parent.
Inherited values must also update through `xdata` chains, including a cross-referenced parent's `xdata` and renamed sources in comma-separated lists.
Updates must terminate even when `xdata` references form cycles.
Bulk deletion must refresh inherited values only for parents whose entries changed or were removed.
See <https://github.com/JabRef/jabref/issues/7730>.

Needs: impl, utest

## GUI must display error dialog upon critical startup failure
`req~ux.startup.critical-error-dialog~1`

If a critical error occurs before the main window is fully constructed, JabRef displays a visible error dialog in addition to logging the error.

Rationale: Digging through log files is not accessible or obvious to non-technical users ([#14967](https://github.com/JabRef/jabref/issues/14967)).

Needs: impl

## JabRef must load citation style sources on demand
`req~ux.citation-styles.lazy-source-loading~1`

JabRef must load built-in citation-style metadata at startup without retaining every CSL source in memory. A style's source is loaded only when that style is used.

Needs: impl, utest

## Merge entries dialog must allow selecting empty field values
`req~ux.merge-entries.select-empty-field~1`

When the merge entries dialog shows a field that is missing in one of the source entries, the user must be able to explicitly select that empty value so the merged entry is cleared for that field.

Needs: impl

## Entry update workflow must apply confirmed merge result atomically
`req~ux.update-entry-web-info.apply-merge-result~1`

When a user chooses `Update with bibliographic information via entry data` and confirms the merge dialog, the selected merged values must be written back to the original entry as one undoable update.

Needs: impl

## Library activation must keep entry preview rendering responsive
`req~ux.active-library.preview-responsiveness~1`

When a user activates a large library, automatic group construction and group-count evaluation must not delay rendering the selected entry preview.

Needs: impl

## Consistency reports must be prepared outside JavaFX application thread
`req~ux.consistency.report-background~1`

Report preparation includes computing the table columns and field-presence symbols before the dialog is shown.

Needs: impl, utest

## Consistency exports must run outside JavaFX application thread
`req~ux.consistency.export-background~1`

The user chooses a destination in the GUI before the TXT or CSV report is written in the background.

Needs: impl, utest

## Consistency exports must preserve results shown in dialog
`req~ux.consistency.export-snapshot~1`

Entry edits or entry-type customizations after the check must not change an exported report.

Needs: impl, utest

## Consistency dialog actions must navigate to original library entries
`req~ux.consistency.entry-navigation~1`

The dialog uses snapshots to prepare its report without replacing the entries selected for editing.

Needs: impl, utest

## Consistency dialog must display fields missing from every entry
`req~ux.consistency.missing-field-columns~1`

Reported columns remain visible even when all entries of the selected type have the same field-presence symbol.

Context: [Consistency-check output fixes](https://github.com/JabRef/jabref/pull/17454).

Needs: impl, utest

## Consistency dialog can restrict field columns to a BibTeX style
`req~ux.consistency.bst-field-columns~2`

The user chooses a `.bst` file and can switch between all columns and the fields its `ENTRY` command declares, their supported aliases, and the implicit `crossref` field. Switching back and forth keeps the chosen style. A pending style load preserves a later choice to show all fields. Entry type and citation key stay visible; entry types without a visible column are not offered.

Needs: impl, utest

## Consistency check must compare only entries selected by an AUX file
`req~ux.consistency.aux-entry-selection~2`

The user chooses a LaTeX `.aux` file to select cited entries, including citations from nested AUX files. If exactly one `.aux` file lies next to the library file, it is chosen by default after the consistency dialog opens. The decision to open the dialog uses the full-library findings, regardless of the default AUX subset. A wildcard citation selects all library entries. The check recomputes differences within the selected entries and preserves the chosen field restriction. The user switches between all entries and the cited ones; switching keeps the chosen `.aux` file. Unknown citation keys do not select entries; a valid selection without matching entries produces an empty report. Uncited cross-reference parents do not participate in the comparison.

Reading and checking run in the background. Superseded loads stop cooperatively when the selection changes or the dialog closes. Reports share immutable field-presence snapshots and derive cell symbols on demand. A read failure preserves the previous report. Automatic-load failures are logged without opening an error dialog; explicitly selected file failures are shown to the user. An older request cannot replace a newer selection. Exports use the selected-entry report, while entry navigation targets the original library entries.

Context: [AUX selection for consistency checks](https://github.com/JabRef/jabref-issue-melting-pot/issues/1403).

Needs: impl, utest

## Group creation must allow populating new explicit group from selection
`req~ux.groups.create-explicit-from-selection~1`

When a user creates a new explicit group, JabRef should allow reusing the currently selected entries for that group and should keep the newly created group selected afterwards.

Needs: impl

## The "Close dialog" key binding closes the dialog
`req~ux.dialogs.close-key-binding~1`

Pressing the "Close dialog" key binding in a dialog closes it ([#8888](https://github.com/JabRef/jabref/issues/8888), [#15133](https://github.com/JabRef/jabref/issues/15133)).
Its default is <kbd>Esc</kbd>; users can change it in the key binding preferences.
Heavy-weight dialogs whose content the user builds up over time are exempt, so that a stray key press does not throw that state away.
Currently, this is only the PDF viewer ("Document viewer") and the Citation Entry Review.

Needs: impl, utest

## Open combo box popup must close without closing enclosing dialog on Escape
`req~ux.combobox.escape-closes-popup-only~1`

When a `combobox` or drop-down list (such as a `CheckComboBox`, `ComboBox`, or `ChoiceBox`) is open within a dialog and the user presses Escape, only the drop-down popup must be closed.
The enclosing dialog must remain open ([#16596](https://github.com/JabRef/jabref/issues/16596)).

## Accepted external entry change must update the existing entry in place when its citation key is unchanged
`req~ux.external-library-changes.entry-in-place~1`

When an external change to an entry is accepted and the citation key stays the same, the entry in the open library keeps its identity, so an open entry editor shows the accepted content and the main table keeps its selection.
Undoing the change restores the previous content.
A change of the citation key replaces the entry instead (`req~ux.external-library-changes.preserve-entry-links~1`), and so does any accepted change in a shared library (`req~shared-database.atomic-entry-replacement~1`).
Origin: <https://github.com/JabRef/jabref/issues/8901>

Needs: impl, utest

## Library save must maintain filesystem change detection after completion
`req~ux.external-library-changes.after-save~1`

When JabRef saves a library, it must keep observing filesystem changes, defer change detection until the save has finished, and then inspect the resulting file for external changes that require conflict resolution.
Since inspecting a library file means parsing it completely, the inspection is skipped when the file's size and modification time show that it has not changed since the last state known to match the in-memory library.

A comparison with the file that finishes while a save is running must not change the library; it is repeated after the save, unless the save succeeded.

Needs: impl, utest

## Automatically merging external changes into a library
`req~ux.external-library-changes.automatic-merge~1`

While a local library is set to automatically merge external changes (a per-library setting with a global default, off unless enabled), JabRef must merge changes made to the file outside JabRef without asking unless review is required. Unsaved in-memory changes must not be reported as external changes.
Review is required when an external edit empties the monitored library or when an item (entry field, entry type, metadata, groups, preamble, string) was changed differently in memory and in the file, or was deleted on one side and changed on the other.
Fields changed only in the file are taken over even when other fields of the same entry were changed in memory.

Needs: impl, utest

## An external edit that empties the monitored library must require review before deleting entries
`req~ux.external-library-changes.review-empty-library~1`

If the file at the library's original path contains no bibliography entries and the open library still has entries, JabRef must offer the deletions for review and keep the entries until the user accepts their deletion. This also applies when automatic merging is enabled, because an interrupted write can leave an empty file.

Needs: impl, utest

## External comparisons must report BibTeX entries skipped by the parser
`req~ux.external-library-changes.skipped-entries~1`

If the parser skips an entry after a parse error, JabRef reports the file as unreadable and defers merging until it can compare the complete file.

Needs: impl, utest

## Automatic library synchronization must merge changes to underscore-prefixed fields
`req~ux.external-library-changes.underscore-fields~1`

In a local library, automatic synchronization must take over a field addition, edit, or removal made only on disk even if the field name begins with an underscore and another field of the same entry was edited in memory.

Needs: impl, utest

## The external change monitor must track comparison progress in one explicit state
`req~ux.external-library-changes.comparison-state~1`

Each monitor must be in exactly one comparison state: due, recheck scheduled, running, failed, awaiting review, accounted for, or closed.
A running comparison or pending review must identify its file snapshot and the undo history revision at which the comparison began.
A stale result must leave the current comparison intact, and a closed monitor must stay closed.
A failed comparison must report the problem and allow a later filesystem event to retry.
Save suspension and the last file version eligible for autosave must be tracked independently of comparison progress.

See [PR #18210](https://github.com/JabRef/jabref/pull/18210#follow-up-requirements).

Needs: impl, utest

## External change review must apply only to the latest file version
`req~ux.external-library-changes.current-review~1`

If the file changes again before a review is completed, JabRef must discard the older decisions, inform the user that none of them were applied, and offer the latest comparison.
If a save is in progress, JabRef must leave the pending review available until the save finishes.
If the user saved the library over the version under review, JabRef must still apply the decisions while its saved version is current, because the file no longer contains the external changes.
If part of that review cannot be applied, JabRef must keep the unapplied edits available for another review using the changes it captured before the save.
A save over an intervening external version must not make an older review actionable.
If the review leaves the just-saved library unchanged, JabRef must keep the library marked as saved.
Closing a notification without a review decision must leave the changes eligible for review on a subsequent autosave attempt.
When the library is closed or saved to a different file, JabRef must withdraw a pending review, because its decisions could not be applied anymore.

Needs: impl, utest

## A comparison with an unverified file snapshot must be retried
`req~ux.external-library-changes.retry-unverified-scan~1`

When JabRef cannot confirm the file snapshot before or after a comparison, it must recheck the file even if the watcher reports no further events.

Needs: impl, utest

## Accepting an external entry edit must preserve links in other entries
`req~ux.external-library-changes.preserve-entry-links~1`

When accepting, undoing, or redoing an external entry replacement, preserve links to its original citation key even if the replacement uses a different key.
When the citation key remains the same, dependent entries must resolve inherited values from the accepted or restored version.

Needs: impl, utest

## Saving must not silently overwrite unreviewed external changes
`req~ux.external-library-changes.save-with-pending-review~1`

While external changes are offered for review, saving the library to the same file must first ask whether to review the changes, overwrite them, or cancel saving.
This also applies to saving when closing a library and before a Git commit, and does not depend on whether external changes are merged automatically.
Autosave must wait until the review is completed or dismissed.
A library file that cannot be parsed after an external change, for example because it contains merge conflict markers, must be reported and treated like a pending review. While the comparison fails, the save prompt offers overwrite or cancel.

Needs: impl, utest

## Refused external changes must be offered for review again
`req~ux.external-library-changes.refused-changes~1`

An accepted external change is refused if the library no longer holds what the change was compared with, for example because the user edited the entry meanwhile, or an edit of another client was pulled from the shared database.
The other accepted changes are applied. The library must not be marked as saved, the user is told, and the remaining differences to the file on disk are presented again.

Needs: impl, utest

## Edits made after a comparison must keep the library marked as changed
`req~ux.external-library-changes.later-edits~1`

A review only shows the differences found when the library was compared with the file.
If the library was edited after that comparison started, accepting all external changes must not mark the library as saved, because closing it would then discard the edit without asking.
If an in-memory edit makes a comparison outdated, automatic merging must compare again in the background using the parsed file before advancing the baseline.

Needs: impl, utest

## Conflicted copies left by sync clients are merged
`req~ux.external-library-changes.conflicted-copies~2`

When a file synchronization client (Dropbox, Nextcloud, ownCloud, OneDrive, Syncthing) leaves a conflicted copy next to a library that is set to automatically merge external changes and to have such copies merged (a per-library setting with a global default, off unless enabled), JabRef must merge apparent additions and offer a review before replacing or removing existing content. Entries or strings that match a recorded deletion also require review. JabRef must record known deletions when saving the library so they can be recognized after reopening.

For example, if A deletes an entry and saves while B's conflicted copy still contains it, JabRef must ask whether to keep the deletion or restore B's version. It must not restore the entry automatically based on its presence in only one file. If both versions omit the entry, there is nothing to review.

The merge destination is the library with its original filename. The common ancestor is the last version shared by both computers before either edited it. For example, if A creates a library and only B edits it after syncing, A's unchanged version is the ancestor and the sync client can normally propagate B's edit directly. If both edit before syncing, the file at the original name may already contain one side's changes. The copy's filename and dates help identify and check the copy, but do not identify the shared version it came from. [JabRef's Git integration](../code-howtos/git.md) can use the merge-base commit when both versions are in Git history.

JabRef must offer to delete the copy after review is complete and the merged library has been saved.
Deleting is the user's decision; JabRef must not remove the copy on its own.
JabRef must ignore a copy with no bibliography entries, leaving both the open library and the copy intact.
JabRef must warn only once per unreadable copy version in an application session, even if the library is reopened.
JabRef must discover copies on opening and when a matching sibling is created or modified. Discovery and snapshot reads must run in the background, and parsing must accept only regular files without following symbolic links.
Once a copy has been fully merged or reviewed, the next library save must record its version so the same copy is skipped on reopen.
Undoing a copy review must also undo its recorded version. A changed copy remains eligible for review.

Needs: impl, utest

## Library comparison must use customized entry types to match modified entries
`req~ux.external-library-changes.custom-entry-types~1`

When JabRef compares a library with another version of it (the file on disk, a backup, a library to merge, or a Git revision), it must judge whether two entries are the same publication by the required fields of the entry types configured by the user.
Otherwise, a modified entry of a custom or modified entry type is reported as removed and added instead of as changed.

When the snapshots use different modes, matching must consider the entry types of both modes.
A candidate matching a configured entry type must be considered even when another candidate shares more fields.
Each entry in the other snapshot may be matched only once.

See <https://github.com/JabRef/jabref/issues/9566>.

Needs: impl, utest

## Library comparison must run outside the JavaFX application thread
`req~ux.library-comparison.background~1`

Saved-file previews, Git previews, and backup reviews must compute their differences in the background.
Dialogs must be created and shown on the JavaFX application thread.
Saved-file previews must compare a detached snapshot of the in-memory library.
Progress must start before live-state capture; constructing entries and installing the detached library's indexes must run on a worker.

Needs: impl, utest

## Diff preview buttons must indicate progress while rejecting repeated requests
`req~ux.library-comparison.progress~1`

While a saved-file or Git preview is being calculated, its initiating button must show an indeterminate progress indicator and a calculation message.
The button must be disabled until success or failure, then regain its original label and graphic.

Needs: impl, utest

## Library comparison must use entry types customized after the library was opened
`req~ux.external-library-changes.updated-entry-types~1`

Saving the entry types in the preferences must take effect for libraries that are already open, without restarting JabRef.

See <https://github.com/JabRef/jabref/issues/9566>.

Needs: impl, utest

## Links must follow every change of the linked entry's citation key
`req~ux.entry-links.follow-linked-entry~1`

When the citation key of an entry changes, all entries linking to it, for example with `crossref`, link to the new key.
When the entry is deleted, these links are removed.
This also applies to linking entries with identical content.
See <https://github.com/JabRef/jabref/issues/18199>.

Needs: impl, utest

## Bulk entry deletion must keep main table responsive
`req~ux.large-library.bulk-entry-removal~1`

When a user deletes many entries from a large library, JabRef must keep the main table responsive.

Needs: impl

## Text input dialogs must focus primary text field upon opening
`req~ux.textdialogs.focus~1`

When a dialog with text input as a main component is opened, the text field should be focused.

Needs: impl

## Textual list filtering must be case-insensitive and separator-aware
`req~ux.text-filtering.case-insensitive-separators~1`

When users filter textual lists, matching must ignore case and treat punctuation or whitespace separators as equivalent.
For example, a search for `Springer lecture` or `SPRINGER LECTURE` or `springer lecture` should match `Springer - Lecture Notes in Computer Science`.

Needs: impl

## Save before closing dialog must offer diff view of unsaved changes
`req~ux.close.show-diff~1`

When closing a modified library, the "Save before closing" dialog should offer to show the unsaved changes compared to the file on disk, so the user can decide between saving and discarding on an informed basis.

Needs: impl

## Text input dialogs must auto-paste relevant clipboard content on open
`req~ux.textdialogs.autopaste~1`

When a dialog with text input as a main component is opened, and it is expected that while working with it, the user will paste from clipboard, JabRef should already automatically paste it.

Example: new entry dialog by ID. It is expected that user would copy some paper ID (from browser, PDF, etc.), and then paste it in the dialog. As said above, JabRef automatically pastes the ID into the text field.

Needs: impl

### New entry dialog must auto-detect clipboard identifier and focus field
`req~newentry.clipboard.autofocus~1`

When the "New Entry" dialog is opened:

- If the clipboard contains a valid identifier (e.g., DOI, ISBN, ArXiv, RFC):

  - The dialog automatically switches to the "Enter Identifier" tab.
  - The identifier input field is automatically filled with the clipboard content.
  - The field receives keyboard focus and its content is selected.
  - The corresponding fetcher (e.g., DOI, ISBN) is automatically selected based on the detected identifier type.

Rationale: Pre-filling and auto-focusing the detected identifier eliminates repetitive mouse clicks and tab switching when creating entries from copied DOIs or ISBNs.

Needs: impl

## JabRef must bundle dual-scheme community themes out of the box
`req~ux.themes.bundled-community-themes~1`

The themes from <https://themes.jabref.org/> that cover both color schemes are bundled with JabRef and appear in the theme selection next to the built-in themes, without the user having to download a CSS file.

Needs: impl

## Library tabs must display icon indicating library storage format
`req~ux.tabs.library-kind-icon~1`

Every library tab carries an icon: one for a BibTeX library, one for a BibLaTeX library, and one for a shared database. A shared database shows the database icon regardless of its mode.

Needs: impl, utest

## Preferences walkthroughs must open preferences dialog directly
`req~ux.walkthrough.preferences-direct~1`

Walkthroughs that require preferences must open the preferences dialog directly, so they can start regardless of the platform menu presentation.

Needs: impl

## Library tabs must display number of entries in library
`req~ux.tabs.library-entry-count~1`

Every library tab shows the number of entries in its library after the library's title. The number follows additions and removals of entries. It always counts the whole library; it does not change with the selection or the search. The user can switch the number off in the preferences ([JabRef issue #15246](https://github.com/JabRef/jabref/issues/15246)).

Needs: impl

## Preferences search must bring the first visible match in the selected tab into view
`req~ux.preferences.search-scroll~1`

When a selected tab contains visible matches for the search, the first match is brought into view, including on the first visit to the tab.

See <https://github.com/JabRef/jabref/pull/17012>.

Needs: impl, utest

## Preferences side pane must list the tabs in collapsible groups
`req~ux.preferences.grouped-navigation~1`

The side pane lists every tab under the heading of its group. A group heading is no page of its own: clicking it, or pressing Enter or Space while it is selected, opens or closes the group; while it is selected, the tab shown before stays shown.
Closing the group of the shown tab keeps that tab shown.
While a search filters the side pane, all groups holding a match are open; once the search is cleared, the groups the user closed are closed again.

Needs: impl, utest

## API-key test results must apply only to the tested key
`req~ux.preferences.api-key-test-result~1`

In Web search preferences, a test result must not change the validation state or report a result for a different current key.
Clearing the key remains allowed even if an earlier test fails.

Needs: impl, utest

## Groups walkthrough must prepare example library and groups UI state
`req~ux.walkthrough.groups-preparation~1`

The groups walkthrough must open its bundled example library, display the Groups pane, and clear the current search before guiding the user.

Needs: impl

## Text editing shortcuts must respect line boundaries
`req~ux.text-editing.line-boundaries~2`

In multiline entry fields, beginning-of-line and end-of-line shortcuts move within the current newline-delimited line.
Document navigation shortcuts continue to move to the beginning or end of the whole field.
In entry fields and the source editor, kill-line removes text from the caret to the next newline, preserving subsequent lines.
At a line end, kill-line removes the newline and joins the following line; at the document end, it leaves the text unchanged.

Needs: impl, utest

## Vertical text navigation shortcuts must move across visible lines
`req~ux.text-editing.visual-line-navigation~1`

In multiline entry fields and the source editor, up and down shortcuts move the caret to the adjacent visible line, including within wrapped text.

Needs: impl, utest

## Donation prompt returns every six months
`req~ux.donation.recurring-prompt~1`

JabRef asks for a donation six months after the first launch and every six months afterwards.
Dismissing the prompt hides it until the next time; "Dismiss forever" stops it for good.

Needs: impl
## Library tab switches must preserve each library's selected groups
`req~ux.groups.library-switch-preserves-selection~1`

Rationale: The user must be able to switch between libraries and still see the same groups selected ([#1104](https://github.com/JabRef/jabref/issues/1104)).

Needs: impl, utest

## Shared library group updates must preserve selected groups
`req~ux.groups.shared-update-preserves-selection~1`

When a shared library receives a group-tree update, groups that remain in the updated tree must remain selected.

Needs: impl, utest

## Suggested groups must be recognized independently of their name
`req~ux.groups.suggested-groups-recognized-by-expression~1`

"Add JabRef suggested groups" recognizes a group under the expected parent when its search expression, search options, and hierarchy mode match the suggestion.
Its name is not used: it is translated when the group is created and the user may rename it.
If a user changes the expression, search options, or hierarchy mode, the action preserves the customized group and adds the missing suggestion.
Thus, running the action again after changing the language or renaming a suggested group adds no duplicates ([#16147](https://github.com/JabRef/jabref/issues/16147)).
If another group of the library has the name of the added suggestion, the suggestion gets a number appended to its name.

Needs: impl, utest

## Suggested groups must offer one group per special field value
`req~ux.groups.suggested-marking-groups~1`

"Add JabRef suggested groups" adds the group "Marking and grading" with one group per special field (rank, relevance, quality, print status, priority, read status) and below it one group per value of the field.
The "Print status" group contains "Printed" and "Not printed". Its name must differ from "Printed" because group names are unique within a library.
For a field with a single value, such as relevance, a second group holds the entries without that value, including the entries without the field ([#16147](https://github.com/JabRef/jabref/issues/16147)).

Needs: impl, utest

## Suggested groups must not be added before the search groups are migrated
`req~ux.groups.suggested-groups-need-current-syntax~1`

"Add JabRef suggested groups" adds no group to a library whose search groups were not migrated to the current syntax, and asks the user to migrate them first.
The migration rewrites every search group of the library, so it would also rewrite the suggested groups, which use the current syntax.
A library whose only search groups are suggested groups is marked as using the current syntax.

Needs: impl, utest

## Assigning an already used keyboard shortcut must require confirmation
`req~ux.keybindings.duplicate-warning~1`

When a user assigns a keyboard shortcut that is already used by other actions, JabRef warns the user, names these actions and lets the user cancel,
keep both or replace the existing assignments ([#17240](https://github.com/JabRef/jabref/issues/17240)).

Needs: impl, utest

## Finished tasks do not look like they are still running
`req~ux.notifications.finished-task~1`

A task notification never keeps a running progress bar after its task ended:

- A successful task keeps its notification with full progress until the user dismisses it.
- A failed task whose own error message is already shown to the user loses its notification.
- Any other failed task turns into an error notification, without the exception text.
- A cancelled task, and a finished task without a title, loses its notification.

Needs: impl, utest

## The default failure handler must log each failed UI background task once
`req~ux.background-tasks.default-failure-logging~1`

When a UI background task has no custom failure handler, the executor must leave logging to the default handler.

Needs: impl, utest

## The UI task executor must log the original stack trace for tasks with a custom failure handler
`req~ux.background-tasks.custom-failure-logging~1`

The stack trace must be available in the event log even when the custom handler only displays a dialog.

Needs: impl, utest

## macOS text inputs must provide native Control-key editing shortcuts by default
`req~macos.text-editing-shortcuts~1`

On macOS, text fields, text areas, and the BibTeX source editor must offer the standard macOS text-editing shortcuts as default key bindings: Control+A and Control+E (start and end of line), Control+F and Control+B (forward and backward one character), Control+P and Control+N (up and down one line), Control+O (insert a line break after the caret without moving the caret), Control+L (center the caret line in multi-line entry fields), and Control+T (transpose the characters around the caret).
The default key bindings on other platforms remain unchanged.
On macOS, the "macOS" key binding preset restores these shortcuts.
Existing macOS settings receive these defaults for editor key bindings that are still unassigned, unless another action already uses the key combination.
See <https://github.com/JabRef/jabref/issues/16529>.

Needs: impl, utest

### Display names in extended format
`req~ui.names.display-extended~1`

The main table displays the name `Jane Doe` for the BibLaTeX extended name `family=Doe, given=Jane`.

Needs: impl

<!-- markdownlint-disable-file MD022 -->
