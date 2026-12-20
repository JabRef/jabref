# JabRef contributor rules

> [!IMPORTANT]
> This project does not accept fully AI-generated pull requests. AI tools may only be used for assistance. You must understand and take responsibility for every change you submit.
>
> Read and follow:
> • [AGENTS.md](./AGENTS.md)
> • [CONTRIBUTING.md](./CONTRIBUTING.md)

## Requirements tracing (OpenFastTrace)

JabRef uses [OpenFastTrace](https://github.com/itsallcode/openfasttrace) (OFT) to trace requirements to implementation and tests.
Requirements capture what JabRef should do as a structured representation of issues and features, enabling bidirectional traceability.

For a new feature or significant bug fix, add the requirement to the appropriate `docs/requirements/<area>.md` file.

Read and use the [`openfasttrace`](https://github.com/itsallcode/openfasttrace-ai-skills/blob/main/skills/openfasttrace/SKILL.md) skill.

In JabRef we use OFT this way:

- The requirements are put in `docs/requirements/<area>.md`.
- The requirements are grouped by areas: `docs/requirements/ui.md`, `docs/requirements/git.md`, etc.
- Title style:
  - `req~` → **"Subject must verb"** (e.g., `## GitHub personal access token push access must be verifiable before sharing`).
  - `feat~` → **"User can verb"** (e.g., `## User can share library via GitHub`).
  - Avoid nominalizations: Write "must be verified" instead of "verification".
  - One item, one requirement: If a title needs "and", split it into two separate requirements.
  - The title carries the full normative statement: Anyone reading only the heading should understand the complete requirement constraint.
- Use the description only for details that the title cannot carry:
  - Triggering condition.
  - Edge cases and boundary behavior.
  - Brief rationale (if needed).
  - Relevant GitHub issue link or context.

Artifact types used:

- `feat`: User-facing capability or broad feature ("User can verb").
- `req`: Specific constraint, nuance, cross-cutting requirement, or bug fix the system must satisfy ("Subject must verb").
- `impl`: Code implementation.
- `utest`: Unit test.
- `adr`: Architectural Decision Record.

### Traceability chains

In JabRef, we use these traceability chains:

- `feat` --> `impl`/`utest`
- `req` --> `impl`/`utest`
- `feat` --> `req` --> `impl`/`utest`
- `adr` --> `impl`/`utest`

Additional guidelines:

- Link the issue the requirement originates from (if there is).
- Respect INVEST criteria. Prefer high-level requirements over overly detailed ones.
- For ideas or planned requirements not yet implemented, mark them as draft so they are preserved without failing coverage checks: `Status: draft`.

Checking coverage:

```bash
./gradlew traceRequirements   # output: build/reports/tracing.txt
```

See `docs/requirements/` for existing requirements and [docs/code-howtos/requirements.md](docs/code-howtos/requirements.md) for full guidance. Also refer to the `openfasttrace` skill.

---

## Architecture decisions (MADR)

When a significant design or implementation decision is made, create a new MADR in `docs/decisions/`:

1. Copy `docs/decisions/adr-template.md` to `docs/decisions/<NNNN>-<short-title>.md` (next free number).
2. Fill in **Context and Problem Statement**, **Considered Options**, and **Decision Outcome**.
3. Add an entry to `docs/decisions/index.md`.

To link code to a decision, give the ADR an OpenFastTrace identifier directly below its title (no blank line in between)
and declare what has to cover it:

```markdown
# Hardcode `StandardField` names
`adr~hardcode-fieldnames~1`

Needs: impl
```

```java
// [impl->adr~hardcode-fieldnames~1]
```

The identifier's name part must not start with a digit, so drop the file's number prefix.
Add `<!-- markdownlint-disable-file MD022 -->` at the end of the ADR.

See [ADR-0000](docs/decisions/0000-use-markdown-architectural-decision-records.md) for the rationale and [adr-template.md](docs/decisions/adr-template.md) for the full template.

---

## Documentation

- Add a CHANGELOG.md entry only if the change is visible to the user.
- Do not add an entry when fixing something that was itself introduced after the last release (e.g. a bug in a feature that only exists in `## [Unreleased]`) — users of the last release never saw the bug. Instead, update the existing unreleased entry if the fix changes what it should say.
- The CHANGELOG.md entry should be for end users (and not programmers).
- **One sentence, maximum 20 words.** No sub-bullets, no code blocks.
- **Describe what changed for the user, never why or how it was implemented.** No class names, method names, or internals.
- Start the entry with `We added` / `We changed` / `We fixed` / `We removed`, and place it under the matching `### Added` / `### Changed` / `### Fixed` / `### Removed` heading in `## [Unreleased]`.
- Within the section, sort the entry in next to existing entries about the same component or feature (e.g. a jabkit fix goes next to the other jabkit fixes) instead of appending it at the end.
- Do not add extra blank lines in CHANGELOG.md
- Do not reorder or reword existing entries (except the unreleased entry your fix relates to, per the rule above), and do not create a new version heading.
- CHANGELOG.md entries link the issue number when an issue exists; the PR number is used only as a fallback when there is no issue.
- When no issue is known and the PR is not yet created, use `TODO` as the issue/PR reference placeholder — never invent a fake number.
- Before using `TODO`, search <https://github.com/JabRef/jabref/issues> and <https://github.com/JabRef/jabref-koppor/issues> for a matching issue. Link it only on a confident match; otherwise list candidates for human review and keep `TODO`. Never use `closes`/`fixes` keywords for a merely-similar issue.
- User documentation is available in a separate repository <https://github.com/JabRef/user-documentation>.
- No AI-disclosure comments inside source code
- Keyboard shortcuts in Markdown (CHANGELOG.md, `docs/`, PR descriptions, issue and review comments) use one `<kbd>` tag per key, first letter capitalized, keys joined by ` + ` (e.g. `<kbd>Ctrl</kbd> + <kbd>Enter</kbd>`).

### CHANGELOG.md example

Good:

```markdown
- We fixed an issue where the entry editor lost focus after saving a library. [#1234](https://github.com/JabRef/jabref/issues/1234)
```

Bad — explains the implementation, names internals, too long:

```markdown
- We fixed a bug in the entry editor where, due to a race condition in the JavaFX
  focus handling inside `EntryEditor#setFocus`, the focus was lost after the library
  was saved. This was especially annoying for users who ... The fix introduces a
  guard flag that ...
```

### Developer documentation

When changing behaviour or adding features, update the relevant files under `docs/`.
For complex flows or new architecture, consider adding a Mermaid sequence or class diagram to the relevant `docs/` file.

- [devdocs.jabref.org](https://devdocs.jabref.org/) — full developer reference. Resides in `docs/`
- `docs/getting-into-the-code/` — workspace setup, code style, IntelliJ config
- `docs/code-howtos/` — localization, testing, fetchers, tools
- `docs/decisions/` — Architecture Decision Records
- `docs/requirements/` — Requirements (OpenFastTrace)

When adding a package or changing a package's or module's public surface, add or update its `package-info.java` / `module-info.java` Javadoc following [skills/developers/module-documentation/SKILL.md](skills/developers/module-documentation/SKILL.md).

When adding or changing a CHANGELOG.md entry, or when writing or reviewing a release note or blog post, check every claim following [skills/developers/fact-check/SKILL.md](skills/developers/fact-check/SKILL.md).

When adding or editing a `uses:` line in a workflow, follow [skills/developers/github-actions/SKILL.md](skills/developers/github-actions/SKILL.md) — external actions are pinned to a full commit SHA.
