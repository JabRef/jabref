---
parent: Requirements
---
# Import

## JabRef must add entries as each dropped file is processed
`req~import.progressive-file-entries~1`

JabRef adds the entries for each completed file to the library while the remaining files are still being processed.

Origin: <https://github.com/JabRef/jabref/issues/17998>

Needs: impl, utest

## JabRef must report warnings when dropped files cannot be imported
`req~import.dropped-file-diagnostics~1`

The warning identifies affected files and directs the user to the event log for import diagnostics.

Origin: <https://github.com/JabRef/jabref/issues/8625>

Needs: impl, utest

## JabRef must import MARC21-XML bibliographic records
`req~import.marc21-xml~1`

JabRef supports importing MARC21 bibliographic records encoded as [MARCXML](https://www.loc.gov/standards/marcxml/) and maps recognised fields according to the [MARC 21 Format for Bibliographic Data](https://www.loc.gov/marc/bibliographic/) and the [DNB MARC21 export format](https://www.dnb.de/DE/Professionell/Metadatendienste/Exportformate/MARC21/marc21.html).

An importer should prefer proper fulltext links (e.g. Volltext) for PDFs over other content links.

Needs: impl, utest

## Import MARCXML files and BIBFRAME descriptions
`req~import.bibliographic.xml-formats~1`

JabRef imports standalone MARCXML records and collections as well as MARCXML in SRU responses. It also imports linked BIBFRAME 2.0 Work and Instance descriptions in RDF/XML, keeping multiple entries separate and rejecting external entities.

Needs: impl, utest

## Importer must normalize imported BibTeX keyword delimiters
`req~import.bibtex.keywords.normalize-delimiters~1`

When importing BibTeX entries, JabRef applies the "Normalize keyword delimiters" cleanup (see `req~save.keywords.normalize-delimiters~1`) to every imported entry, so groups, search, and the keyword editor split the field on the library's separator from the start.
The library's separator is the one declared in the library's metadata; if none is declared, it is the accepted delimiter that the library's keyword fields already use most; if the keyword fields contain no delimiter, it is the globally configured keyword separator.
Keyword fields that already use the library's separator are left untouched, so opening a library does not rewrite them.

Delimiter characters that are part of a keyword remain part of that keyword and are escaped when necessary.

Needs: impl, utest

## BibTeX importer must accept whitespace before citation keys
`req~import.bibtex.key-leading-whitespace~1`

This includes LF, CRLF, and multiple line breaks immediately after the entry's opening brace.

For example, the following entry retains the citation key `somebody2023` and title `Example` without warnings:

```bibtex
@inproceedings{
somebody2023,
  title = {Example}
}
```

Origin: <https://github.com/JabRef/jabref/issues/9622>

Needs: impl, utest

## BibTeX importer must report string declarations whose names start with an ASCII digit
`req~import.bibtex.digit-leading-string-names~1`

Keep the declaration available for correction in JabRef.
Treat a bare non-integer token starting with an ASCII digit as an undefined string and preserve its text.
An integer literal such as `2024` is valid.

Needs: impl, utest

## BibTeX importer must recover entries missing their citation key
`req~import.bibtex.missing-key-recovery~1`

Recovery includes entries where both the key and its comma are omitted before the first field assignment.
Empty entries enclosed in braces or parentheses are retained, including an entry ending at the end of the file.
Fields are retained even with long custom field names or extensive whitespace before `=`.
Recovered assignments produce a warning naming the line of the first field; diagnostics for a missing key refer to the complete entry.

For example, the following entry omits both the citation key and its comma:

```bibtex
@article{
  author = {Ed von Test},
  title = {Test}
}
```

The importer retains both fields, leaves the citation key empty, and reports `Line 2: Found entry without citation key.`.

Context: <https://github.com/JabRef/jabref/pull/17496>

Needs: impl, utest

## BibTeX importer must preserve balanced parentheses in citation keys
`req~import.bibtex.citation-key-parentheses~1`

This applies to entries enclosed in parentheses as well as braces.
For `@article(Smith(2000), title={x})`, the citation key is `Smith(2000)` and the title is `x`.
Context: <https://github.com/JabRef/jabref/pull/17496#discussion_r4308280956>

Needs: impl, utest

## Library must maintain imported entries sorted by internal id
`req~import.entries.sorted-by-id~1`

Entries are kept in the library in the order of their internal ids, regardless of the order in which a batch of imported entries arrives (e.g. after per-entry background duplicate checks). Looking up an entry's position in the library therefore succeeds for every imported entry, so the main table can select and update it.

Needs: impl, utest

## Importer must abort when unresolved merge conflict markers are detected
`req~import.bibtex.merge-conflict-markers~1`

A BibTeX file that still contains version control conflict markers is rejected with an error naming the line of the first marker, instead of importing an arbitrary side of the conflict or storing the markers inside an entry.
A marker is a line starting with at least seven `<` or `>` characters.
The `=======` and `|||||||` lines of a conflict are not looked for on their own: they always follow a `<<<<<<<` line, and such lines also occur as decorative rules in field values.

Needs: impl, utest

## JabRef must report unreadable libraries and close temporary tab
`req~import.library.unreadable-reported~1`

When a library file cannot be read or parsed at all, JabRef names the file and the reason it failed, and leaves no open tab behind. A file that parses with warnings is not affected: it still opens, and its warnings are reported separately.

Rationale: Closing the tab prevents leaving an empty, untitled library that the user could accidentally save over the original file that failed to load.

Needs: impl, utest

## Infer DOIs from other fields
`req~import.doi-from-other-fields~1`

If an entry's `doi` field is empty and another field contains a DOI, JabRef makes a best-effort attempt to identify that DOI and store it in the `doi` field.

Needs: impl, utest

## Libraries of older JabRef versions are converted after confirmation
`req~import.legacy-library-migration~1`

When a library uses a data format of an older JabRef version (group tree of JabRef 3, `__markedentry` field of JabRef 4, special field values stored in `keywords` by JabRef 5.2 and older, search group flags of JabRef 5), JabRef lists the necessary conversions in a dialog after loading the library. The user selects which conversions to perform; a conversion whose old format JabRef no longer writes is always performed. A conversion the library does not need is listed as not applicable. Declined conversions are recorded in the library's metadata and not offered again. Performed conversions and recorded choices mark the library as changed.

Needs: impl, utest

## Libraries without legacy content must skip legacy migration
`req~import.bibtex.legacy-migrations.only-when-needed~1`

After conversion and saving, reopening the library does not offer a conversion or rebuild the entries list again.
Legacy content is identified by group membership keys, entry markings, and special field values in keywords, including in mixed-format libraries.

Needs: impl, utest

## Custom entry types of a library are only offered once
`req~import.entry-types.offered-once~1`

When a library declares entry types that differ from the ones stored in the preferences, JabRef offers to store them. This holds both for entry types JabRef does not know and for customizations of entry types JabRef ships.

The definition the user accepts is the one from the library file, and it replaces the stored one. Entry types the user leaves unchecked when confirming the dialog are remembered as declined. Opening the same library again therefore offers nothing, unless the definition in the library or the stored one has changed since. Cancelling the dialog decides nothing, so the entry types are offered again.

Needs: impl, utest

## User can import cited entries from Zotero-compatible LibreOffice documents
`feat~import.libreoffice.cited-entries~1`

When a LibreOffice document contains native Zotero-compatible reference marks, the user can import their embedded bibliographic entries into the library active when the action starts.
The panel offers this action with a CSL style selected and Zotero compatibility enabled; the collection API is independent of that setting.
Canonical JabRef and legacy marks are ignored; collection is read-only and does not modify the document or trigger citation-format conversion.
Each citation's collection identity is its native item URI, otherwise its explicit citation key, otherwise its numeric Zotero item ID.
Only citations sharing that collection identity are deduplicated, retaining the first collected position and bibliographic data; a later explicit document key is retained when the first citation under that identity was keyless.
Key-only and URI-bearing representations stay separate even when they share a citation key; both reach ordinary bibliographic duplicate handling.
Bibliographic duplicates pass through the ordinary import handler and its duplicate-resolution preferences, subject to the cited-entry key-preservation and batch-ordering requirements below.
Explicit document keys are retained, while entries without one receive generated keys.
Importing without an open library or a connected document reports the missing prerequisite without reading citations.

Origin: <https://github.com/JabRef/jabref/issues/16516>

Needs: impl, utest

## Cited-entry imports must preserve explicit document keys without creating duplicate citation keys
`req~import.libreoffice.unambiguous-keys~1`

If an unrelated entry in the target library already owns an explicit document key, the cited entry is not inserted and the user receives a warning rather than a silent rename or a second owner of that key.
Normal bibliographic duplicate decisions must also preserve the explicit document key without conflicting with another entry; otherwise the import is declined with a warning.
Replacing or merging an earlier accepted entry is also declined with a warning if the outcome would silently drop another explicit document key from the cited batch.
All explicit keys in the collected batch are reserved before generating keys for keyless entries, including keys belonging to later entries.
Generated keys, including suffixed candidates, avoid both existing library keys and those reservations.
When batch reservations are supplied, these collision checks use each candidate's final normalized form.
For example, an earlier keyless entry with base `Smith2024` receives `Smith2024a` when a later entry explicitly uses `Smith2024` and `Smith2024a` is free.

Origin: <https://github.com/JabRef/jabref/pull/17851#issuecomment-6973013062>

Needs: impl, utest

## Cited-entry imports must finish processing each entry before searching for duplicates of the next entry
`req~import.libreoffice.batch-duplicates~1`

Within a cited-entry import batch, duplicate search, the user's decision, key adjustment, and any resulting insertion complete before the next entry's duplicate search begins.
Later searches therefore see earlier accepted entries, including when distinct document item identities describe the same bibliographic entry.
The ordinary import handler and duplicate-resolution preferences remain in use.
Other imports retain their existing concurrent processing and citation-key preference behavior.

Origin: <https://github.com/JabRef/jabref/pull/17851#issuecomment-6973013062>

Needs: impl, utest

## PDF book detection must exclude article pages with abstract and keywords headings
`req~import.pdf.conference-article-exclusion~1`

For the book-import work in [JabRef issue #12874](https://github.com/JabRef/jabref/issues/12874), an abstract heading and a keywords heading on the same page together disqualify that page as a book imprint candidate, because the page presents an article rather than a book's imprint data. An ISBN on such a page can belong to the article's own publication rather than to the book.

Either heading alone is insufficient for exclusion. Headings are recognized in English, Ukrainian, and Russian.

Needs: impl, utest

## The import dialog must remember its download choice
`req~import.dialog.download-linked-files~1`

The import dialog remembers whether to download referenced files, including after restarting JabRef.
Confirming an import saves the choice and applies it to that import; canceling leaves the saved choice unchanged.
The choice is independent of the automatic download setting in Preferences > Web search and is only shown in the import dialog.
Dialogs opened by JabRef's Web search, including identifier searches, use the Web search preference instead and do not change the saved import choice.
On first startup, the existing web search setting initializes the dialog preference once; if no setting exists, downloads are enabled by default.
Later changes to the web search setting must not change the initialized dialog preference, even after restarting.

See [JabRef issue #16332](https://github.com/JabRef/jabref/issues/16332).

Needs: impl, utest

## PDF book imports must extract publication metadata
`req~import.pdf.book-citation-publication~1`

JabRef extracts the publisher and publication year from supported citations on the book's bibliographic page.

See [JabRef issue #12874](https://github.com/JabRef/jabref/issues/12874).

Needs: impl, utest

## PDF book imports must resolve ISBN ambiguity when several ISBNs were found in the text
`req~import.pdf.book-isbn-resolution~1`

Equivalent ISBN-10 and ISBN-13 forms count as one candidate. If the multiple valid ISBNs are found, merged PDF import selects one only when lookup results and extracted book metadata identify a unique match and the other options are ruled out. Otherwise, keep any extracted book metadata, leave the ISBN unset, and show a warning.

Needs: impl, utest

## PDF book imports must let the selected ISBN control the merged lookup results
`req~import.pdf.book-isbn-selection-controls-merge~1`

When the ISBN resolver selects one ISBN among several candidates, lookup results for the rejected ISBNs stay out of the merge, even when another importer such as XMP metadata carries a rejected ISBN. The selected ISBN determines which ISBN lookup result is merged.

See [JabRef issue #12874](https://github.com/JabRef/jabref/issues/12874).

Needs: impl, utest

## BibTeX importer must recover citation keys whose comma is missing
`req~import.bibtex.key-missing-comma~1`

If whitespace separates a citation key from the first field assignment, the text before the whitespace is the citation key and a warning is reported.
For `@article{key title = {x}}`, the citation key is `key` and the title is `x`.

see: [JabRef issue #17549](https://github.com/JabRef/jabref/issues/17549)

Needs: impl, utest

## BibDesk and MSBib imports must disable external XML resources
`req~import.xml-external-entities~1`

BibDesk group imports must preserve standard plist DOCTYPE declarations without loading external DTDs or expanding entities.
This compatibility requirement supersedes the issue's suggestion to reject every BibDesk DOCTYPE declaration.
MSBib imports must reject DOCTYPE declarations, including when format recognition is bypassed.
Rejected MSBib input must produce an invalid import result with a diagnostic; valid empty bibliographies remain valid.
Desktop imports must report rejected files without discarding successful files or opening an empty library when every file is rejected.
MSBib export must build its DOM independently of import settings before opening the destination, preserving existing contents on failure.
Parser configuration failures must prevent parsing with an unhardened factory.
Incomplete BibDesk groups are skipped with a warning while valid groups and entries are retained.

Origin: <https://github.com/JabRef/jabref/issues/17967>

Needs: impl, utest

## XML input parsers must disable external resource resolution
`req~import.xml-input-resources~1`

This applies to CSL metadata, Citavi, EndNote, Medline and MODS imports, PubMed search responses, and Zotero document preferences.
DTD processing and external entity resolution must be disabled before parsing input.
Resolvers must reject unapproved external resources.
MathML transformations may resolve only their bundled stylesheet includes.
Shared XML configuration must keep the declaration-allowing BibDesk policy separate from the DOCTYPE-rejecting MSBib policy.
Unsupported security settings or unavailable transformer providers must disable transformation without preventing class initialization.
Unavailable DOM or StAX providers must yield a checked parsing failure rather than prevent class initialization.
Unsupported StAX settings must fail the affected parse while keeping unrelated import formats available.
Zotero insertion and refresh must reject unreadable preferences before editing citation marks, citation text, or the bibliography.
Concurrent PubMed searches must not hold a shared XML factory lock while reading a response.

Needs: impl, utest

<!-- markdownlint-disable-file MD022 -->
