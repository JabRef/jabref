---
parent: Requirements
---

# Export

## Export BIBFRAME 2.0 RDF/XML
`req~export.bibframe.rdfxml~1`

JabRef exports each entry as a linked BIBFRAME 2.0 Work and Instance in striped RDF/XML. Resource identifiers are deterministic for unchanged bibliographic content, unique for duplicate entries within one file, and independent of citation keys.

See [ADR 0076](../decisions/0076-support-bibframe-alongside-marc21.md) for the decision to support BIBFRAME alongside MARC 21.

Needs: impl, utest

## User can export a Markdown publication list
`feat~export.markdown-publications~1`

The "Markdown publications" export format produces a publication list for use on Markdown websites.
Entries include available authors, title, publication venue, year, and links.

See [issue 12729](https://github.com/JabRef/jabref/issues/12729).

Needs: impl, utest

## Markdown publications must appear newest first
`req~export.markdown-publications.date-order~1`

Publication dates determine descending order using year, month, and day where available.
Entries without a usable publication date appear last.
The recent publications section contains at most five entries.

Needs: impl, utest

## Markdown publication sections must reflect Export subgroups
`req~export.markdown-publications.groups~1`

Subgroups beneath the group named "Export" produce sections containing matching exported entries.
A subgroup description supplies its heading, with the group name as the fallback.
Empty sections are omitted unless they contain a nonempty descendant section.

Needs: impl, utest

## Markdown full publication list must group entries by entry type
`req~export.markdown-publications.type-headings~1`

The "All publications" section shows a heading for each entry type, one level below the section heading.
Within a type, entries keep the newest-first order.
The recent publications section and the Export subgroup sections remain flat lists, because the Export subgroups already define the grouping.
The type heading is defined in the layout using grouped output (`\begingroup{entrytype}`), see [issue 12729](https://github.com/JabRef/jabref/issues/12729).

Needs: impl, utest

## Markdown publication links must support portable output
`req~export.markdown-publications.links~1`

Titles use a DOI link when available, otherwise a URL.
PDF links use online locations or local paths relative to the exported Markdown file.
Local attachments that cannot be resolved or represented relatively are omitted.

Needs: impl, utest

## MODS exports must preserve supported contributor names
`req~export.mods.names~1`

MODS exports preserve supported contributor names without incorrectly splitting names containing "and".
Brace-protected organizations are exported as corporate names, personal suffixes as `termsOfAddress`, and the BibTeX `and others` placeholder is omitted.
Exports preserve initial punctuation and attached prefixes. Explicit initials supply the given name when it is unavailable, and an extended name with no standard parts is exported as literal name text.
See the [MODS name guidelines](https://www.loc.gov/standards/mods/userguide/name.html) and the [MODS 3.6 to MARC 21 mapping](https://www.loc.gov/standards/mods/v3/mods2marc-mapping-3-6.html).

Each supported contributor field is exported with its corresponding [MARC relator code](https://www.loc.gov/marc/relators/relaterm.html).
Re-importing the export restores each supported contributor role to its corresponding field.
Composer (`cmp`), illustrator (`ill`), and thesis advisor (`ths`) use custom fields. Generic contributors (`ctb`) and names with only unmapped roles use the `contributor` field.
Patent assignees and patent holders share the `pth` relator and re-import as patent holders.

See [issue 17898](https://github.com/JabRef/jabref/issues/17898).

Needs: impl, utest

## RIS import must preserve secondary authors as editors
`req~ris.secondary-author~1`

Import secondary authors from `A2` and `ED` into the editor field, leaving `A1` and `AU` in the author field.
See the [RIS author tags](https://web.archive.org/web/20110827121250/http://www.refman.com/support/risformat_tags_02.asp).

Needs: impl, utest

## RIS exchanges must preserve ISBNs and ISSNs
`req~ris.serial-numbers~1`

Export both identifiers as `SN` and restore each to its own field when both occur in a record.
When the identifier type is ambiguous, treat `SN` on a book or chapter as ISBN and on other entry types as ISSN.
See the [RIS periodical and publisher tags](https://web.archive.org/web/20100726184637/http://www.refman.com/support/risformat_tags_06.asp) and [PR 17891](https://github.com/JabRef/jabref/pull/17891).

Needs: impl, utest

## RIS import must retain PDF links as attachments
`req~ris.pdf-links~1`

Import repeated `L1` tags and semicolon-separated values as PDF attachments.
See the [RIS link tags](https://web.archive.org/web/20120415162531/http://refman.com/support/risformat_tags_07.asp).

Needs: impl, utest

## RIS import must recognize record terminators only at the beginning of a line
`req~ris.record-terminator~1`

An `ER  -` substring within a field value remains part of that field.
See the [RIS record structure](https://web.archive.org/web/20100726184547/http://www.refman.com/support/risformat_fields_02.asp).

Needs: impl, utest

## RIS export must retain all date separators
`req~ris.publication-date~1`

Write `Y1` using `YYYY/MM/DD/other info` with all three slashes, including when a component is absent.
See the [RIS date tags](https://web.archive.org/web/20100726182353/http://www.refman.com/support/risformat_tags_03.asp).

Needs: impl, utest

## RIS patents must preserve the assignee in `PB`
`req~ris.patent-assignee~1`

For `PAT` records, `PB` identifies the assignee and `A2` identifies the issuing organization.
For compatibility, import these fields even if they precede `TY`, and retain all non-empty values from repeated `A2` tags in order.
See the Patent worksheet in the [2011 Reference Manager RIS documentation](https://web.archive.org/web/20120717122530id_/http://refman.com/support/direct%20export.zip).

Needs: impl, utest

## RIS export must preserve each linked PDF
`req~ris.pdf-link-export~1`

Write one `L1` tag per PDF attachment.
Omit links containing line breaks to keep attachment data within a single RIS field.
JabRef escapes literal semicolons as `\;` and treats unescaped semicolons as link separators on import.
See the [RIS link tags](https://web.archive.org/web/20120415162531/http://refman.com/support/risformat_tags_07.asp).

Needs: impl, utest

## RIS import must retain a publication month when the year is absent
`req~ris.month-only-date~1`

For a date such as `/05//`, retain May if the date with a year supplies no month and has equal or lower priority.
Exclude the secondary date tag `Y2` from the month-only fallback.
Leave the year empty when an eligible month-only date is present and no date supplies a valid year.
See the [RIS date tags](https://web.archive.org/web/20100726182353/http://www.refman.com/support/risformat_tags_03.asp).

Needs: impl, utest

## XMP export must write the URL as rdf:resource of a dc:relation item
`req~export.xmp-url-as-rdf-resource~1`

RDF serializes a URL as a resource (`<rdf:li rdf:resource="https://..."/>`) and not as a literal, see the [RDF/XML syntax for list elements](https://www.w3.org/TR/rdf-syntax-grammar/#section-Syntax-list-elements).
The URL is no longer written as `bibtex/url/...` literal.

Origin: <https://github.com/JabRef/jabref/issues/12270>

Needs: impl, utest

<!-- markdownlint-disable-file MD013 MD033 MD041 -->
<!-- markdownlint-disable-file MD022 -->
