---
parent: Requirements
---
# Entry Editor

## Entry editor must keep showing current entry until another entry is selected
`req~entry-editor.keep-showing~1`

The Entry Editor should "always" show a valid entry.

When users search or select a group not containing the entry shown in the Entry Editor, the Entry Editor should keep showing until user select a new entry explicitly.

This holds within one library only: switching to a library tab without a selected entry closes the Entry Editor instead of showing an entry of another library.

Needs: impl

## Entry table must reveal the selected edited entry after editing finishes
`req~entry-editor.reveal-edited-entry~1`

When the editor closes or focus returns to the table, reveal the edited entry after its sorted position has settled.
Scroll only enough to bring the entry into view.
If the user selected another entry, preserve that selection and its viewport.

See <https://github.com/JabRef/jabref/issues/11673>.

Needs: impl, utest

## Single-line entry fields must return focus to the editor when <kbd>Enter</kbd> accepts their value
`req~entry-editor.accept-single-line-value~1`

Applies to single-line text controls in the entry editor after their existing action handlers finish.
An <kbd>Enter</kbd> key handled by an autocomplete popup continues to select its suggestion.

See <https://github.com/JabRef/jabref/issues/17445>.

Needs: impl, utest

## GUI must initialize validation decoration during startup
`req~entry-editor.validation-decoration.startup~1`

ControlsFX validation decoration is initialized during GUI startup, so opening the first entry editor does not replace the JavaFX scene root and trigger a full CSS reapplication on the entry-editor interaction path.

Needs: impl

## Citations tab must show citation preview on click
`req~entry-editor.citations.click-preview~1`

When the user clicks the preview icon on a citation entry inside the Entry Editor's "Citations" tab, a tooltip containing the entry preview rendered in the currently selected style should be displayed.

Rationale: The preview is not shown automatically on hover because a large floating card popping up on every cursor pass is visually intrusive and disrupts navigation.

Needs: impl

## Citations tab BibTeX source window must highlight BibTeX syntax
`req~entry-editor.citations.source-highlighting~1`

Applies to the window opened with the BibTeX source button of a citation entry in the "Citations" tab.
It uses the same highlighting as the source tab of the entry editor.
See <https://github.com/JabRef/jabref/issues/17355>.

Needs: impl

## User can review citation entries one by one before adding them
`feat~entry-editor.citations.review-before-import~1`

Applies to the "Review and add selected entry(s) one by one" button in the "Citations" tab.
Each selected entry is shown with the entry editor's field editors and a preview, so that its metadata can be corrected before it becomes part of the library.
Only the entries chosen during the review are imported, once the review is finished.
See <https://github.com/JabRef/jabref/issues/13598>.

Needs: impl, utest

## Citation relation must be recorded when the reviewer keeps the existing duplicate
`req~entry-editor.citations.review-links-kept-duplicate~1`

Closing the duplicate dialog links nothing.
A kept entry without a citation key is reported and left unchanged.
A kept entry that is no longer in the library when the review ends is not linked.
An entry does not link to itself.
See <https://github.com/JabRef/jabref/pull/17690>.

Needs: impl, utest

## Citation link written to an existing library entry after the review must be undoable
`req~entry-editor.citations.review-link-undoable~1`

Applies to the `cites` field of the inspected entry and of kept entries.
Recording the write also marks the library as changed, even when the review imported nothing.
A link on an entry the review imported needs no step of its own, because undoing the import removes the entry.
See <https://github.com/JabRef/jabref/pull/17690>.

Needs: impl, utest

## Citation relation must not be recorded when the import replaced the inspected entry
`req~entry-editor.citations.review-inspected-entry-replaced~1`

Applies to a reviewed entry that duplicates the inspected entry and is resolved with "Keep from import" or "Keep merged", which removes the inspected entry from the library.
Its citation key then resolves to nothing, and the entry that took its place can have inherited that key, so a link would point at the entry itself.

See <https://github.com/JabRef/jabref/pull/17690>.

Needs: impl, utest

## Citation entry review must keep its edits out of the library's undo history
`req~entry-editor.citations.review-edits-outside-library-undo~1`

Applies to the field editors and to the entry type of the entry under review.
The entry under review is a copy that is not in the library, so a step on the library's journal would revert a field of an entry the library never held, and would mark the library as changed although nothing in it changed.
The review keeps an undo of its own for these edits.
See <https://github.com/JabRef/jabref/pull/17690>.

Needs: impl, utest

## Citations tab must sort entries by publication date
`req~entry-editor.citations.publication-date-sorting~1`

Both citation panels (cited by and cites) list publications from newest to oldest.
Entries without a usable publication date are placed at the end of the list.
Entries with the same publication date keep their original relative order.

See <https://github.com/JabRef/jabref/issues/17959>.

Needs: impl, utest

## Main tab must display fields in single scrollable list
`req~entry-editor.main-tab.single-list~1`

The "Main" tab shows the citation key, all required fields of the entry type (even when unset), and every set field of the entry in a single vertically scrolling list with natural row heights. Field order: citation key, required fields (entry-type order), set optional fields (important before secondary, each in entry-type order), remaining set fields sorted by name, then fields added by the user that are still empty. Multiline fields are one row when empty and grow with their content, showing at most five rows (with a scrollbar) until they are focused for the first time; from then on they show the complete text until another entry is opened.

Needs: impl

## Main tab must group fields into collapsible sections
`req~entry-editor.main-tab.sections~1`

Identifier fields (DOI, ISBN, ISSN, eprint variants, PMID, MR number), file and link fields (file, URL, URI, urldate), bibliometrics fields (citation count, ICORE ranking), comment fields (comment plus user-specific comment fields), and meta fields (crossref, groups, owner, timestamps, special fields — data about the library entry rather than the paper) are shown in their own always-present, collapsible sections in this order after the main fields. A section is collapsed by default when it contains no shown field and expanded when it contains at least one; a manual expand/collapse by the user survives rebuilds until another entry is opened.

Needs: impl

## Main tab must offer unset optional fields as one-click chips
`req~entry-editor.main-tab.add-chips~1`

The entry type's unset important-optional fields that belong to the main group are offered as one-click "+" chips directly below the main fields, followed by an "Abstract" chip for every entry type (no entry type lists the abstract as an optional field); a "Show more" toggle reveals chips for the unset secondary-optional fields ("Show less" hides them again). Clicking a chip shows an empty, focused editor for that field, removes the chip, and keeps the field visible — even while still empty — until another entry is opened.

Needs: impl

## Main tab collapsible sections must offer chips for unset member fields
`req~entry-editor.main-tab.section-chips~2`

Every section offers "+" chips for its unset member fields: the identifiers section collects all identifier fields, the files and links section its link fields (URL, URI, urldate — the file field is always shown instead), the bibliometrics section its fields, the comments section the general comment plus the current user's personal comment field (only when user-specific comment fields are enabled), and the meta section crossref, groups, owner, and the special fields (ranking, priority, read status, quality, relevance, printed). The automatically managed timestamp fields have no chip.

Needs: impl

## Main tab files and links section must always display file editor when expanded
`req~entry-editor.main-tab.file-editor-always-shown~1`

Whenever the files and links section is expanded, it shows the file editor as its first row, also when the entry has no file linked. The editor's own buttons add, search for, or download a file; no file dialog opens on its own.

Needs: impl, utest

## Main tab must allow adding arbitrary fields via field-name combo box
`req~entry-editor.main-tab.free-form-add~1`

Below the sections, an editable combo box pre-filled with all known field names plus an "Add" button (Enter works as well) adds an editor for any field name; unknown names create a custom field. Blank input is ignored.

Needs: impl

## Main tab must refresh on external field changes without disturbing typing
`req~entry-editor.main-tab.live-refresh~1`

When fields of the shown entry are set or unset outside the Main tab (source tab, fetchers, undo), the list updates to reflect the new field set. Typing inside a visible editor never rebuilds the list or steals focus; a visible field whose content is deleted stays visible until another entry is opened.

Needs: impl

## Main tab must allow removing focused empty non-required fields
`req~entry-editor.main-tab.remove-field~1`

A field's row shows a small gray "remove field" icon button pinned to its top-right corner while the field's editor is focused and the field is currently blank. Clicking it hides the row again. The citation key and the entry type's required fields never show this button, so they cannot be removed this way.

Needs: impl

## File editor must suggest unlinked files found in file directory
`req~entry-editor.main-tab.autolink-suggestions~1`

When "Automatically search and show unlinked files in the entry editor" is enabled and files in the file directory match the entry but are not linked in it, the file editor is shown in the files and links section even if the entry has no file field, listing those files as suggestions with a gray background and an accept button. This matches the file editor's behavior for entries that already have linked files.

Needs: impl, utest

## Custom tabs must display user-defined list of field patterns
`req~entry-editor.custom-tabs~1`

Users can define custom entry editor tabs in the preferences ("Entry editor" → "Editor tabs"): a "Tabs" column lists all tabs (built-in tabs with a visibility checkbox, custom tabs with a delete action) and supports adding custom tabs and reordering all tabs via drag and drop; a "Fields" column edits the selected custom tab's ordered field list, also reorderable via drag and drop. A field entry is either a plain field name (always shown on the tab, even while unset) or a regular expression (e.g. `comment-.*`), which shows every set field of the entry whose name matches. A field listed on more than one tab is marked with a warning sign. Custom tabs configured in JabRef versions before the "Main" tab rework are picked up again on upgrade — except stored tabs that are exactly one of the former default tabs "General", "Abstract", "Comments", or "Review" (localized name paired with the field set shipped in JabRef ≤ 5.x or a 6.0 alpha), which are dropped, since the "Main" tab already shows all their fields.

Needs: impl

## Main tab must exclude fields extracted to custom tabs
`req~entry-editor.custom-tabs.extract-field~1`

The "Fields" column offers an "Extract field" checkbox per field pattern, unchecked by default; its tooltip explains that a checked field is not shown in the "Main" tab anymore. The fields resolved by a checked pattern are moved to the custom tab: the "Main" tab shows neither an editor nor an add-chip for them. Unchecked patterns only mirror their fields on the custom tab, leaving the "Main" tab unchanged. The choice exists only for plain names of known fields — fields the "Main" tab shows on its own. A regular expression or an unknown field name is always extracted; its checkbox is shown checked and disabled, with a tooltip stating that the field is not contained in the "Main" tab.

Needs: impl, utest

## Entry editor must provide same icon controls for special fields as main table
`req~entry-editor.special-field-editors~1`

Special fields (ranking, priority, read status, printed, quality, relevance) are edited with the same icon-based controls the main table's special field columns use: a five-star rating for the ranking, one icon toggle per value for priority and read status (deselecting the active toggle clears the field), and a single icon toggle for the one-value fields printed, quality, and relevance. Field labels and add-chips show the localized special field name instead of the raw field name. Values changed elsewhere (main table, source tab, undo) are reflected live.

Needs: impl

## User can open PDF at position of selected annotation
`feat~entry-editor.file-annotations.open-at-annotation~1`

Triggered from the "File annotations" tab, by the open button or by double-clicking an annotation.

When the application configured for the PDF file type is a reader JabRef knows, that reader is
launched at the annotation's page. When it is configured but unknown, or on macOS, where no
command-line route to a page exists, the file opens without a position and the user is notified.
With no application configured, JabRef cannot tell which reader the operating system would pick, so
its own document viewer opens, marks the annotation and centers the viewport on it.

External readers are told the page only. They open a document with the page fitted into the window,
and a viewport that already shows the whole page has nothing left to scroll, so a position within
the page would only take effect after forcing a zoom level on the user.

<https://github.com/JabRef/jabref/issues/16585>

Needs: impl, utest

## Source tab must replace content atomically when entry selection changes
`req~entry-editor.source-tab.atomic-replacement~1`

When changing the selected entry, the Source tab replaces its full document in one operation so transient model states cannot prevent the newly selected entry's source from being displayed.
While a new selection is still settling, saving or leaving the Source tab writes the visible source back to the entry it was rendered from, not the newly selected one.

Needs: impl

## Source tab must preserve BibTeX layout when copying
`req~entry-editor.source-tab.copy-layout~1`

The HTML and RTF clipboard representations must preserve whitespace and use a monospace font so rich-text applications retain the source's indentation and alignment.
Originates from <https://github.com/JabRef/jabref/issues/17392>

Needs: impl, utest

## Source tab must preserve BibTeX syntax colors when copying
`req~entry-editor.source-tab.copy-syntax-colors~1`

The HTML and RTF clipboard representations must preserve the syntax colors of the current theme.
Originates from <https://github.com/JabRef/jabref/issues/17392>

Needs: impl, utest

## In-memory source highlighting must match field-specific regular expressions against the complete value
`req~entry-editor.source-tab.complete-field-highlights~1`

A match that spans several lines is highlighted on each line it overlaps.

Needs: impl, utest

## In-memory source highlighting must exclude BibTeX syntax from field-specific matches
`req~entry-editor.source-tab.field-content-highlights~1`

Field-specific matches include the contents of joined value parts. Delimiters and concatenation operators outside those parts are excluded. Originates from <https://github.com/JabRef/jabref/issues/18050>.

Needs: impl, utest

## In-memory source highlighting must use current field positions for field-specific matches
`req~entry-editor.source-tab.current-field-highlights~1`

While the source differs from the serialized entry, general query terms can still highlight text and field-specific highlights wait for current field positions.

Needs: impl, utest

## In-memory source highlighting must defer matching fields outside the rendered lines
`req~entry-editor.source-tab.visible-field-highlights~1`

The first rendered line that intersects a field triggers matching against the complete value. Only rendered lines need their own highlight ranges.

Needs: impl, utest

## PostgreSQL source highlighting must mark the exact matched text
`req~entry-editor.source-tab.postgres-match-positions~1`

Repeated text is highlighted at the occurrence selected by the regular expression. A match includes every UTF-16 code unit of each matched character.

Needs: impl, utest

<!-- markdownlint-disable-file MD022 -->

## Integrity checks must report unescaped LaTeX special characters in text fields
`req~entry-editor.latex-special-characters~6`

Report unescaped percent signs, hashes, misplaced ampersands, text-mode underscores, and
misplaced or unmatched dollar delimiters in LaTeX field values.
Expand recognized BibTeX string references before checking, including in multiline fields.
Report undefined BibTeX string references by name.
Respect escaped characters, verbatim content, and balanced URL arguments.
Report percent signs in citation, reference, and label keys even when escaped.
Report raw percent and hash signs in inline URLs in BibLaTeX text fields, identifying unsafe URL delimiters separately.
Apply math and alignment rules within their respective environments and command arguments.
Allow alignment separators in `tabular` and `tabular*` while applying text-mode rules to cell contents.
Report later LaTeX syntax errors when another check already covers an earlier error in the field.
Skip JabRef metadata such as owner and group names.

See <https://github.com/JabRef/jabref/issues/8712>.

Needs: impl, utest
