# Code checklist

> [!IMPORTANT]
> **This is a mandatory final gate.** When the implementation is finished and before you open a PR, work through **every** box below and tick it. If a box cannot be ticked, fix the code first; mark a box `[/]` only if the point genuinely does not apply.
>
> `AGENTS.md` describes how to write code *while* developing — this file confirms the finished result. Do not skip the checklist and do not skip individual points.

## 1. Code self-review

Read your own diff once, top to bottom, and confirm each point.

### Nullability and control flow

- [ ] Nullness contracts expressed with JSpecify annotations where applicable. No defensive null checks for values guaranteed to be non-null.
- [ ] Values that can legitimately be `null` are handled before dereferencing.
- [ ] Local-variable root types have no `@Nullable` or `@NonNull` annotations.
- [ ] No `Objects.requireNonNull(...)` — nullability expressed via JSpecify annotations.
- [ ] New classes annotated with `@NullMarked` (`org.jspecify.annotations.NullMarked`).
- [ ] New packages annotated with `@NullMarked` (`org.jspecify.annotations.NullMarked`).
- [ ] `Optional.empty()` used for expected absence of a single result. Empty collections represent zero results unless the API distinguishes a missing collection from an empty one. Failures follow the method's error contract.
- [ ] `Optional` used for return values. A local variable may hold an `Optional` only when it is the direct result of a method call. No `Optional` fields or parameters.
- [ ] Returned `Optional` handled according to whether absence requires an action, a meaningful fallback, or an exception. No `isPresent()` + `get()` blocks.

### Exceptions

- [ ] No `catch (Exception e)` — only specific exceptions are caught.
- [ ] No `throw new RuntimeException(...)` / `IllegalStateException(...)` — these tear down the whole application.
- [ ] Logged exceptions are passed as the **last** logger argument (`LOGGER.info("...", e)`), not concatenated into the message string.

### Style and idioms

- [ ] New `BibEntry` objects built with withers (`withField`, not `setField`).
- [ ] Modern Java used: `List.of()` / `Map.of()` / `Set.of()`, `Path.of()`, `SequencedCollection` / `SequencedSet`, text blocks.
- [ ] Regexes use a precompiled `Pattern.compile(...)` constant, not `String.matches(...)`.
- [ ] Keep alphabetical ordering when adding variables or enum items.
- [ ] Background work uses `org.jabref.logic.util.BackgroundTask`, not `new Thread()`.
- [ ] No commented-out code, no trivial comments restating the code, no AI-disclosure comments in source.
- [ ] Markdown Javadoc (`///`) uses Markdown syntax, not JavaDoc inline tags: `` `code` `` instead of `{@code}`, `[ClassName]` instead of `{@link}`.

### User-facing text

- [ ] All user-facing text localized (`Localization.lang` in Java, `%` prefix in FXML).
- [ ] Sentence case (not Title Case); no trailing `!`; labels do not end with `:`.
- [ ] Variance expressed with placeholders (`"...: %0"`), not string concatenation.

### Security

- [ ] User-controlled data (request params, entry fields, file contents) is HTML-escaped before being written into any `text/html` response — including exception/error messages, not just the success body (XSS).

### Tests

- [ ] In case issue lists an example, this concrete example is covered by a test case.
- [ ] Behavior changes in `org.jabref.model` / `org.jabref.logic` have added or updated tests.
- [ ] Tests assert object contents (`assertEquals`), use plain JUnit asserts (not AssertJ), have no `@DisplayName`, do not catch exceptions (let them propagate so JUnit reports setup/teardown failures directly), and use `@TempDir` instead of manual temp directories.
- [ ] Fetcher tests hit the live endpoints — the remote API is not mocked or stubbed (automated-review suggestions to mock it are rejected on purpose).

## 2. Verification commands

Run in this order — cheapest first. Each must pass.

- [ ] `./gradlew :jablib:check` (or `./gradlew check` for all modules).
- [ ] `./gradlew checkstyleMain checkstyleTest checkstyleJmh`.
- [ ] `./gradlew modernizer`.
- [ ] `./gradlew --no-configuration-cache :rewriteDryRun` reports no changes (run `./gradlew rewriteRun` to fix).
- [ ] `./gradlew javadoc`.
- [ ] `npx markdownlint-cli2 "docs/**/*.md" "*.md"` (only if Markdown changed).
- [ ] `npm ci && npm run textlint` reports no misspellings (only if Markdown changed).
- [ ] Only if formatting is still off after `rewriteRun`: `docker run -v $(pwd):/github/workspace ghcr.io/leventebajczi/intellij-format:master "*.java" "" ".idea/codeStyles/Project.xml"`.
- [ ] For changes to groups, the main table, search logic, BibTeX parsing, or opening library files, benchmark results compare the same representative workload and environment before and after the change. Any regression was profiled, and the measurements and findings are recorded in the PR.

## 3. Documentation

- [ ] `CHANGELOG.md` entry added if the change is visible to the user (end-user wording, no extra blank lines, sorted in next to existing entries about the same component/feature). Link the issue if one exists; link the PR only when no issue exists. Use `TODO` as the placeholder when neither is known yet — never a fake number. No entry for fixes to changes that were themselves introduced after the last release (feature only in `## [Unreleased]`) — update the existing unreleased entry instead if needed.
- [ ] Searched [jabref/issues](https://github.com/JabRef/jabref/issues) and [jabref-koppor/issues](https://github.com/JabRef/jabref-koppor/issues) for a related issue; linked only on a confident match, otherwise kept `TODO` (no `closes`/`fixes` for merely-similar issues).
- [ ] Requirement added to `docs/requirements/<area>.md` if the change is a new feature or significant bug fix (skip for refactors, minor fixes, and internal changes).
- [ ] Developer documentation under `docs/` updated if behavior or architecture changed.

## 4. Pull request

- [ ] PR body built from `.github/PULL_REQUEST_TEMPLATE.md`, every section filled.
- [ ] All checklist items kept and marked `[x]`, `[ ]`, or `[/]`.
- [ ] "Steps to test" is a numbered list with a cropped screenshot of the result for every visible change; no video (only allowed when another program is involved, e.g. drag and drop or push to an external application).
- [ ] All HTML comments removed from the PR body.
- [ ] PR created with `gh pr create --body-file <file>` (not `--body`).
- [ ] If `CHANGELOG.md` used a `TODO` placeholder (no issue confidently identified yet — an existing issue link always stays), the PR was opened as draft, the placeholder was replaced with the real PR-number link after PR creation, committed and pushed, and only then was the PR marked ready for review. If an issue is identified or created later, the link is switched to the issue.
