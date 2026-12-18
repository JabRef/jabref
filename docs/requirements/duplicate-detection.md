---
parent: Requirements
---
# Duplicate detection

## Duplicate detection must recognize matching publications across compatible entry types
`req~duplicate-detection.compatible-entry-types~1`

Issue: [#17293](https://github.com/JabRef/jabref/issues/17293)

The compatible types are `InBook`, `InCollection`, `InProceedings`, and its BibTeX alias `Conference`.
For different compatible types, both field definitions must identify the same publication, except for the BibTeX `InBook` case below.
For `InBook`, the `BOOKTITLE` scenario uses BibLaTeX-style entries; typical BibTeX-style entries do not use it the same way.
In BibTeX, an `InBook` entry and a contribution entry may match when their author, book title, and chapter or pages agree and their locators do not conflict.
Parent-title variations are scored with the other metadata instead of being rejected before scoring.
A shared ISBN identifies the parent volume and is not enough to match two contributions.
The existing `Misc` behavior uses the first entry type and can depend on argument order.

Needs: impl, utest

## Duplicate detection must not match entries with different DOIs
`req~duplicate-detection.different-dois~1`

Issue: [#13762](https://github.com/JabRef/jabref/issues/13762)

Two entries whose DOIs differ describe different publications, even if author and title are nearly identical, for example yearly reports.
This also holds when both entries share another identifier, such as an eprint or a PubMed ID.
An arXiv DOI next to a non-arXiv DOI does not count as a difference, because a preprint and its published version describe the same work.

Needs: impl, utest

<!-- markdownlint-disable-file MD022 -->
