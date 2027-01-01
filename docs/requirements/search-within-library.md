---
parent: Requirements
---
# Search within a library

This page collects requirements on the search within a library.
Typically, a user uses the search bar to trigger a search in the current library.
They can also open up a popup to search across all libraries.

> Requirements on search regarding a fetcher are not covered here.
> Requirements on the syntax itself are not covered here, oo.
{: .prompt-note}

## Requirements sources

Indirectly, the requirements are listed at <https://docs.jabref.org/finding-sorting-and-cleaning-entries/search>.
This page tries to collect issues from users as requirements to enable better tracing in the code.

## Search syntax must support quick search by first author name
`req~jabgui.search.syntax.author-first-name~1`

Issue: [#10490](https://github.com/JabRef/jabref/issues/10490)

Enable to **quickly** search by first author name.

Example BibTeX entry:

```bibtex
@article{art_1,
  author = {John Demo}
}

@article{art_2,
  author = {John Demoing}
}
```

When searching for "author" "Demo" should match `art_1` only.

It is possible by regular expressions, but the user asked for "quickly".

> Currently, no implementation is linked
{: .prompt-note}

## Search syntax must support quick search by citation key
`req~jabgui.search.syntax.citation-key~1`

Issue: [#10490](https://github.com/JabRef/jabref/issues/10490)

Enable to quickly search for a citation key.

> Currently, no implementation is linked
{: .prompt-note}

## Full-text search must search linked files without Postgres backend
`req~jabgui.search.fulltext.lucene-without-postgres~1`

When linked-file full-text indexing is enabled, users must be able to search the contents of linked files without enabling the experimental Postgres search backend.

Needs: impl, utest

## Disabling linked-file full-text indexing must stop pending and running indexing
`req~search.fulltext.disable-indexing~1`

When automatic linked-file indexing is disabled, queued work must not start, and running work must stop after its current file. Re-enabling indexing must not overlap with the cancelled work. [#17577](https://github.com/JabRef/jabref/issues/17577)

Needs: impl, utest

## Closing a library must save its full-text index without forcing a segment merge
`req~search.fulltext.close-without-forced-merge~1`

Completed indexing work must be available when the library is reopened.
Lucene's normal merge policy manages segment compaction. [#17958](https://github.com/JabRef/jabref/issues/17958)

Needs: impl, utest

## Full-text search results must reflect the active library in the entry editor
`req~jabgui.search.fulltext.entry-editor-results~1`

After a linked-file search completes, the selected entry's matching file text and page links appear in the entry editor for the active library. Switching libraries must not show results from the previous library. [PR #17367](https://github.com/JabRef/jabref/pull/17367)

Needs: impl, utest

## Full-text search must apply case-sensitive operators to linked files
`req~jabgui.search.fulltext.case-sensitive~1`

Issue: [#13048](https://github.com/JabRef/jabref/issues/13048)

The case-sensitive operators of the search syntax (`=!`, `==!`, `=~!`) must also apply to the contents and annotations of linked files.
Searching for `any ==! SEE` must not match a file that only contains `See`.

Needs: impl, utest

## Full-text search must preserve metadata results when Lucene query fails
`req~jabgui.search.fulltext.lenient-query-parsing~1`

Issue: [#9482](https://github.com/JabRef/jabref/issues/9482)

The search bar validates regular expressions with `java.util.regex`, the full-text index parses them with Lucene's own dialect, where characters such as `"` and `<` are syntax instead of literals.
A query that only Lucene rejects must leave the metadata results untouched and skip the linked files, instead of aborting the whole search.

Needs: impl, utest

## Search must normalize full DOI links to plain DOI identifiers
`req~search.doi-link-normalization~1`

Issue: [#17348](https://github.com/JabRef/jabref/issues/17348)

When the entire search expression is a DOI resolver URL, a `doi.org/` link, or a `doi:` identifier, the search must extract the DOI identifier and use it for matching. The search matches entries with decoded DOIs as well as entries storing percent-encoded DOI links. The original URL must be preserved as the visible search expression. Normalization must not apply to regular expression searches (to prevent parsing from altering regex syntax or stripping escape characters) or multi-term queries.

Needs: impl, utest

## Literal search must match equivalent LaTeX and Unicode spellings
`req~search.latex-unicode-equivalence~1`

A literal query for `D{\"{u}}sseldorf` must match an address containing `Düsseldorf`, and the reverse spelling must also match.
This applies to unqualified and field-qualified queries.
The decoded query spelling is used only for fields that support LaTeX.
Regular expression patterns retain their original syntax. [#18140](https://github.com/JabRef/jabref/issues/18140)

Needs: impl, utest

## In-memory contains searches must match text with accents omitted from the query
`req~search.unaccented-contains~1`

A term without accents can match text containing combining diacritics, such as `Kepes` matching `Képes` or `احمد` matching `أحمد`. Literal matches still take precedence. Exact and regular expression comparisons keep their existing behavior.

The matcher tries a literal substring first and skips folding for ASCII field values. It uses canonical decomposition to remove nonspacing marks from the combining-diacritic blocks and the Arabic maddah and hamza marks. Kana voicing marks, Thai and Devanagari vowel signs, and default-ignorable marks such as variation selectors are preserved. For example, `é` folds to `e`, while `が` remains distinct from `か` and Hangul syllables retain their original form.

Needs: impl, utest

## In-memory contains search highlights must include matching accents
`req~search.unaccented-highlighting~1`

The preview and BibTeX source highlight the original characters for a contains match found after folding accents, including any combining marks.

The highlighter maps each folded position to the original grapheme. This allows it to highlight both code points of a decomposed accent and retain correct offsets after supplementary characters such as emoji.

Needs: impl, utest

<!-- markdownlint-disable-file MD022 -->
