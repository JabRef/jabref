---
nav_order: 87
parent: Decision Records
status: proposed
---

# Use latex-conv for BST preview formatting
`adr~use-latex-conv-for-bst-previews~1`

Needs: impl, utest

## Context and Problem Statement

BST previews currently combine JabRef-specific preprocessing with separate HTML and Unicode conversion passes.
The shared `latex-conv` library also offers an HTML-fragment API backed by SnuggleTeX.
[latex-conv PR 33](https://github.com/JabRef/latex-conv/pull/33) fixes unknown-command duplication, preserves small caps, and escapes HTML fallback, enabling a consumer experiment without reviving the direct SnuggleTeX wrapper from [jabref-koppor PR 698](https://github.com/JabRef/jabref-koppor/pull/698).

## Considered Options

* Keep the current HTML and Unicode conversion passes.
* Consume `LatexConv.toHtml` while retaining BST-specific preprocessing and final unsupported-command cleanup.
* Replace the whole preview pipeline with direct SnuggleTeX webpage generation.

## Decision Outcome

Proposed option: consume `LatexConv.toHtml` for inline rendering, but do not merge the experiment until compatibility regressions are resolved.
This is not an accepted replacement decision.
The draft preserves entry copying, pre-render math protection, `renderWithoutPreamble`, bibliography-structure removal, newline and quote normalization, and final cleanup.
It does not alter Pandoc-backed Writer rendering or the shared `HTMLChars`/`OOPreFormatter` converter.

### Prerequisite dependency

The draft references the library's existing `0.2.0-SNAPSHOT` development coordinate.
A snapshot with that name can predate PR 33; the coordinate alone does not prove it contains the required fixes.
Before merging, use a published version containing the fixes and pin that version in `versions/build.gradle.kts`.

For local evaluation, check out the prerequisite library revision and run `./gradlew publishToMavenLocal` in that repository.
Then run in JabRef:

```sh
./gradlew :jablib:test --tests org.jabref.logic.bst.BstPreviewLayoutTest --tests org.jabref.logic.layout.format.LatexToUnicodeFormatterTest -PuseMavenLocal
```

The existing `-PuseMavenLocal` option is for this local validation only; no additional repository or dependency override is introduced.

### Compatibility blockers

* Preserve words represented by unsupported commands, including `\TeX`, rather than silently removing them during final cleanup.
* Preserve publisher information in the complete IEEEtran example.
* Investigate round-delimited math before BST case conversion; the added case already fails on the old renderer.
* Distinguish equivalent Unicode/entity serialization and redundant small-caps spans from actual content or formatting changes.
* Resolve or document pre-existing spacing-command leakage in the complete IEEEtran fixture without silently blessing it as desired output.

The regression assertions remain enabled, including failing cases.
A passing library build is not evidence that these end-to-end preview behaviors are compatible.

### Confirmation

Require passing preview and formatter tests with the published dependency, module checks, localization checks, and the repository quality checklist.
Manually compare representative `abbrv.bst` and `IEEEtran.bst` previews, including malformed input, and attach cropped screenshots before requesting review.

<!-- markdownlint-disable-file MD022 -->
