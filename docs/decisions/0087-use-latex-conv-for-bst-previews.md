---
nav_order: 87
parent: Decision Records
status: proposed
---

# Use latex-conv for BST preview formatting
`adr~use-latex-conv-for-bst-previews~1`

Needs: impl, utest

## Context and Problem Statement

BST previews previously combined JabRef-specific preprocessing with separate HTML and Unicode conversion passes followed by LaTeX stripping.
The shared `latex-conv` library offers an HTML-fragment API backed by SnuggleTeX.
[latex-conv PR 33](https://github.com/JabRef/latex-conv/pull/33) added small caps and escaped HTML fallback.
[latex-conv PR 34](https://github.com/JabRef/latex-conv/pull/34) supplies the display-oriented unknown-command policy and complete formatting scopes required by the consumer.
These requirements differ from the direct webpage-generation approach in [jabref-koppor PR 698](https://github.com/JabRef/jabref-koppor/pull/698).

## Considered Options

* Keep the previous HTML and Unicode conversion passes.
* Render HTML through `latex-conv` after BST-specific normalization, without post-render LaTeX stripping.
* Replace the whole preview pipeline with direct SnuggleTeX webpage generation.

## Decision Outcome

Chosen option: render an HTML fragment with `LatexConv.toHtml` and the library's `UNWRAP_OR_NAME` policy.
The decision remains proposed until contributor review and dependency publication are complete.
Unknown commands display converted arguments, or their name when there is no argument; the library's default source-preserving policy is not changed.
Known textual logos and accents retain their surrounding formatting.

`BstPreviewLayout` retains entry copying, `renderWithoutPreamble`, bibliography-structure removal, and newline and quote normalization.
Before BST rendering, it discards unmatched grouping braces without removing deliberately escaped braces, and protects dollar- and round-delimited math from case conversion.
It removes complete recognized horizontal-glue directives before HTML rendering, preventing IEEEtran's spacing dimensions from appearing as text or becoming attached to the publisher.
It does not run `RemoveLatexCommandsFormatter` over the generated HTML.
Pandoc-backed Writer rendering and the shared `HTMLChars`/`OOPreFormatter` converter are unchanged.

### Prerequisite dependency

The draft references the library's existing `0.2.0-SNAPSHOT` development coordinate.
A snapshot with that name can predate the required changes; the coordinate alone does not prove it contains the fixes.
Before merging, pin a published version that includes PR 33, `UNWRAP_OR_NAME`, textual logos, and formatting-scope fixes.

For local evaluation, check out the prerequisite library revision and run `./gradlew publishToMavenLocal` in that repository.
Then run in JabRef:

```sh
./gradlew :jablib:test --tests org.jabref.logic.bst.BstPreviewLayoutTest --tests org.jabref.logic.bst.BstFunctionsTest --tests org.jabref.logic.layout.format.LatexToUnicodeFormatterTest -PuseMavenLocal
```

The existing `-PuseMavenLocal` option is for local validation only; no additional repository or dependency override is introduced.

### Compatibility and confirmation

HTML assertions canonicalize equivalent entity/Unicode serialization and redundant nested small-caps spans without discarding text, nonbreaking spaces, or formatting scopes.
Escaped literal braces are intentionally preserved rather than swallowed by the old final cleanup.
The period formatter treats escaped closing braces as literal characters, so adding punctuation cannot create a combining-accent command.
The original IEEEtran fixture uses JabRef's string-marker representation for the month; punctuation follows the BST engine's output rather than an assumed external citation format.

Regression coverage includes publisher preservation, complete glue consumption, unknown commands, accents and logos, both protected math syntaxes, malformed input, original-entry immutability, and escaped HTML.
Require passing tests with the published dependency and the repository quality checklist before merging.
Manually compare representative `abbrv.bst` and `IEEEtran.bst` previews and attach cropped screenshots before requesting review.

<!-- markdownlint-disable-file MD022 -->
