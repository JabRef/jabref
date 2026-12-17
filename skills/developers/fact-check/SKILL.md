---
name: fact-check
category: developers
description: How to check every claim in a CHANGELOG.md entry, release note, or JabRef blog post against the code of the release it describes. Use when adding or reviewing a CHANGELOG.md entry, or when writing, reviewing, or rewording a blog post or release announcement.
license: MIT
---

# Fact-check changelog entries and blog posts

> [!IMPORTANT]
> This project does not accept fully AI-generated pull requests. AI tools may only be used for assistance. You must understand and take responsibility for every change you submit.
>
> Read and follow:
> • [AGENTS.md](https://github.com/JabRef/jabref/blob/main/AGENTS.md)
> • [CONTRIBUTING.md](https://github.com/JabRef/jabref/blob/main/CONTRIBUTING.md)

Users read these texts as a promise about what JabRef does. Check the claims, not the style.

## Procedure

1. Pick the revision the text describes: the release tag (`v6.0`) for a blog post, the pull request's branch for a changelog entry. Do not check a release against `main`.
2. Split the text into single claims, including headings, captions, screenshots, and links. "Import and export" is two claims.
3. Find evidence for each claim, using the sources below.
4. Give each claim a verdict: correct, wrong, or not verified. Never report "not verified" as correct.
5. Report a table with claim, verdict, and evidence (`file:line`, changelog entry, or test result). Propose wording for the wrong claims.

When you only reword a text, check the sentences you touch, too: a smoother sentence can carry over an outdated claim or change its meaning.

## Sources, strongest first

1. **Running it:** the application, `jabkit`, or a small temporary test against the real class. Include a control case that must succeed, and delete the test afterwards.
2. **Code at the revision:** `git show v6.0:<path>`, `git grep <pattern> v6.0 -- <path>`. Follow the code from the menu entry or preference to the logic; a class that exists may be unreachable.
3. **Changelog, requirements (`docs/requirements/`), ADRs (`docs/decisions/`), and [user documentation](https://docs.jabref.org/):** they tell where to look, but can be outdated.

A draft, an older blog post, or an issue's title is not evidence.

## Typical mistakes

| Mistake | Check | Example |
| --- | --- | --- |
| Feature was removed again | Read all changelog sections since the last stable release, including alphas and betas, also under "Removed" | GPT4All was added in 6.0-alpha and removed before 6.0 |
| Feature is off by default or experimental | Look up the default value in the `*Preferences` class | Matching LaTeX-encoded characters needs "Experimental search (Postgres)" in 6.0 |
| "New" is not new | Compare with the last stable release (`git show v5.15:<path>`) | JabRef 5 already had a dark theme and custom CSS themes |
| "All" is a subset | Read the list in the code | The CSV export writes a fixed list of fields |
| Two features are merged into one sentence | Find one changelog entry or class per claim | Importing cited entries and switching styles without reinserting citations |
| Screenshot shows something else | Open the image and compare it with the sentence and the alt text | A dialog without the "Native query" column illustrating native queries |
| Link is dead or off-topic | Open the link and read the target | |

## Corrections

- A correction is a claim, too: check it as strictly as the original. Do not narrow a general statement to the one case you found. Example: passwords *and* fetcher API keys are stored in the keyring, so "shared database passwords" alone is wrong.
- Code shows what JabRef does, not why. If a stated reason looks wrong, ask the maintainers instead of replacing it.
- If the code contradicts what the maintainers expect, do not just adapt the text: it may be a bug. Reproduce it and tell them.

## Changelog entries

In addition to the format rules in [AGENTS.md](https://github.com/JabRef/jabref/blob/main/AGENTS.md#documentation):

- Compare the entry with the diff of the pull request: does the user see this change, and under the condition stated?
- The names of menu entries, preferences, and commands match `JabRef_en.properties` or `jabkit --help`.
- The linked issue is about this change.
- For a "We fixed" entry, the bug exists in the last release. Otherwise, the entry has to go.
- If the change removes or limits a feature announced under `## [Unreleased]`, update that entry.

## Blog posts

The posts live in [JabRef/blog.jabref.org](https://github.com/JabRef/blog.jabref.org). Before publishing a release post, check it once more against the final tag: posts are often drafted during the beta phase.
